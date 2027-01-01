package dev.iris.camera

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import android.util.Size
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Reads only published Iris1 collections. All media I/O runs outside the UI and capture threads. */
class MediaGalleryRepository(
    context: Context,
    private val confirmDelete: suspend (IntentSender) -> Boolean = { false },
) : MediaGallery {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    private data class Row(val item: MediaLibraryItem, val id: Long)
    private data class Thumbnail(val item: MediaLibraryItem, val edge: Int, val bitmap: Bitmap)
    private val decoder = Mutex()
    @Volatile private var thumbnail: Thumbnail? = null
    @Volatile private var current: MediaLibraryItem? = null

    override suspend fun latest(): MediaLibraryItem? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29 && app.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED) {
            current = null
            thumbnail = null
            return@withContext null
        }
        // DATE_ADDED is in whole seconds. Images and videos share MediaStore's row IDs,
        // so two captures in the same second still have deterministic order.
        val newest = listOfNotNull(query(false), query(true)).maxWithOrNull(
            compareBy<Row> { it.item.timestamp }.thenBy { it.id }
        )?.item
        val detailed = newest?.let { item ->
            optional("metadata", item) {
                if (item.isVideo) videoMetadata(item) else imageMetadata(item)
            } ?: item
        }
        if (thumbnail?.item != detailed) thumbnail = null
        current = detailed
        detailed
    }

    @Suppress("DEPRECATION")
    private fun query(video: Boolean): Row? {
        val collection = if (video) videos else images
        val parent = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DCIM
        val fields = arrayOf(MediaColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.MIME_TYPE,
            MediaColumns.DATE_ADDED, MediaColumns.SIZE, MediaColumns.WIDTH, MediaColumns.HEIGHT)
        val selection: String
        val args: Array<String>
        if (Build.VERSION.SDK_INT >= 29) {
            selection = "${MediaColumns.RELATIVE_PATH} IN (?, ?) AND ${MediaColumns.IS_PENDING} = 0"
            args = arrayOf("$parent/Iris1/", "$parent/Iris1")
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(parent), "Iris1")
            selection = "${MediaColumns.DATA} LIKE ? AND ${MediaColumns.DATA} NOT LIKE ?"
            args = arrayOf("$folder/%", "$folder/%/%")
        }
        val sort = "${MediaColumns.DATE_ADDED} DESC, ${MediaColumns._ID} DESC"
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            val options = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sort)
                putInt(ContentResolver.QUERY_ARG_LIMIT, 1)
            }
            try {
                resolver.query(collection, fields, options, null)
            } catch (_: IllegalArgumentException) {
                resolver.query(collection, fields, selection, args, sort)
            }
        } else resolver.query(collection, fields, selection, args, sort)
        return checkNotNull(cursor) { "MediaStore unavailable" }.use {
            if (!it.moveToFirst()) return null
            val id = it.getLong(0)
            val uri = ContentUris.withAppendedId(collection, id)
            val bytes = it.getLong(4).takeIf { size -> size > 0 }
                ?: resolver.openFileDescriptor(uri, "r")?.use { fd -> fd.statSize } ?: 0L
            val item = MediaLibraryItem(uri, it.getString(1) ?: return null, it.getString(2) ?: return null,
                video, it.getLong(3) * 1_000L, bytes.coerceAtLeast(0), GalleryMetadata.size(it.getInt(5), it.getInt(6)))
            Row(item, id)
        }
    }

    private fun imageMetadata(item: MediaLibraryItem): MediaLibraryItem? =
        resolver.openFileDescriptor(item.uri, "r")?.use { fd ->
            val exif = ExifInterface(fd.fileDescriptor)
            val dimensions = GalleryMetadata.size(exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0),
                exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)) ?: item.dimensions
            val raw = if (item.displayName.endsWith(".dng", true)) optional("IFD0", item) {
                resolver.openInputStream(item.uri)?.use { DngMetadata.read(it) }
            } else null
            val iso = raw?.iso ?: exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)
            val exposure = raw?.seconds ?: exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            val aperture = raw?.aperture ?: exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            val focal = raw?.focalMm ?: exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
            val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)
            Log.i(VERIFY, "Gallery EXIF file=${item.displayName} size=$dimensions iso=$iso exposureSeconds=$exposure " +
                "aperture=$aperture focalMm=$focal orientation=$orientation embedded=${exif.hasThumbnail()}")
            item.copy(dimensions = dimensions, rotationDegrees = GalleryMetadata.rotation(orientation),
                summary = GalleryMetadata.photo(item.displayName, iso,
                exposure, aperture, focal, orientation))
        }

    private fun videoMetadata(item: MediaLibraryItem): MediaLibraryItem? =
        resolver.openFileDescriptor(item.uri, "r")?.use { fd ->
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(fd.fileDescriptor)
                val tracks = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                fun track(kind: String) = tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true }
                val video = track("video/") ?: return null
                // The MP4 tags for Log and Rec.709 are identical. Only the recording session
                // knows which curve was applied. Retain the file's standard and transfer verbatim.
                val tags = EncodedVideoInspection.telemetry(video, track("audio/"))
                val actual = if (tags.profile == ColorProfile.REC_709) tags.copy(profile = null) else tags
                val duration = if (video.containsKey(MediaFormat.KEY_DURATION)) video.getLong(MediaFormat.KEY_DURATION) else null
                val rate = if (video.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    try { video.getInteger(MediaFormat.KEY_FRAME_RATE) } catch (_: ClassCastException) {
                        video.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt()
                    }
                } else null
                Log.i(VERIFY, "Gallery MediaFormat file=${item.displayName} durationUs=$duration fps=$rate $actual")
                item.copy(dimensions = actual.size, bitDepth = actual.bitDepth,
                    summary = GalleryMetadata.video(actual, duration, rate))
            } finally {
                extractor.release()
            }
        }

    override suspend fun load(item: MediaLibraryItem, maxEdgePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        // A cancelled burst thumbnail can still be in native code. Queue the next decode
        // so rapid publications and a simultaneous review never compete for two RAW buffers.
        decoder.withLock { loadPreview(item, maxEdgePx) }
    }

    private suspend fun loadPreview(item: MediaLibraryItem, maxEdgePx: Int): Bitmap? {
        if (maxEdgePx <= 0 || item != current) return null
        val edge = maxEdgePx.coerceAtMost(GalleryMetadata.maxEdge(Runtime.getRuntime().maxMemory()))
        thumbnail?.takeIf { it.item == item && it.edge == edge && !it.bitmap.isRecycled }
            ?.let { return it.bitmap }
        val small = edge <= app.resources.displayMetrics.density * 128
        val dng = item.displayName.endsWith(".dng", ignoreCase = true)
        val job = currentCoroutineContext()
        var source: String? = null
        fun attempt(stage: String, block: () -> Bitmap?): Bitmap? {
            job.ensureActive()
            if (item != current) return null
            return optional(stage, item, block)?.also { source = stage }
        }
        fun provider() = if (Build.VERSION.SDK_INT >= 29) attempt("provider") {
            resolver.loadThumbnail(item.uri, Size(edge, edge), null)
        } else null
        fun image() = attempt("image") { decode(ImageDecoder.createSource(resolver, item.uri), edge) }
        fun rawThumbnail() = if (dng) attempt("embedded") { embedded(item, edge) } else null
        // Embedded and provider thumbnails avoid a full DNG conversion for the shutter button.
        // Quick Review prefers the image itself to retain detail while zooming.
        val bitmap = when {
            item.isVideo -> attempt("video") { videoPoster(item, edge) } ?: provider()
            small && dng -> rawThumbnail() ?: provider() ?: image()
            else -> image() ?: provider() ?: rawThumbnail()
        }
        job.ensureActive()
        if (item != current) return null
        val bounded = bitmap?.let { fit(it, edge) }?.let { fitted ->
            // Providers and ImageDecoder differ on whether they rotate DNG previews.
            val degrees = if (dng && source != "embedded") GalleryMetadata.missingRotation(
                item.rotationDegrees, item.dimensions, fitted.width, fitted.height) else 0
            if (degrees == 0) fitted else Bitmap.createBitmap(fitted, 0, 0, fitted.width, fitted.height,
                Matrix().apply { setRotate(degrees.toFloat()) }, true)
        }
        if (small && bounded != null) thumbnail = Thumbnail(item, edge, bounded)
        Log.i(VERIFY, "Gallery preview file=${item.displayName} edge=$edge thumbnail=$small " +
            "decoded=${bounded?.width}x${bounded?.height} source=$source")
        return bounded
    }

    private fun videoPoster(item: MediaLibraryItem, edge: Int): Bitmap? =
        resolver.openFileDescriptor(item.uri, "r")?.use { fd ->
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(fd.fileDescriptor)
                reader.getScaledFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, edge, edge)
            } finally {
                reader.release()
            }
        }

    private fun decode(source: ImageDecoder.Source, edge: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val target = GalleryMetadata.fit(info.size.width, info.size.height, edge)
            decoder.setTargetSize(target.width, target.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun embedded(item: MediaLibraryItem, edge: Int): Bitmap? =
        resolver.openFileDescriptor(item.uri, "r")?.use { fd ->
            val exif = ExifInterface(fd.fileDescriptor)
            if (!exif.hasThumbnail() || (exif.thumbnailRange?.getOrNull(1) ?: 0L) !in 1L..4_194_304L) return null
            val image = if (exif.isThumbnailCompressed) {
                val bytes = exif.thumbnail ?: return null
                decode(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)), edge)
            } else exif.thumbnailBitmap ?: return null
            val degrees = GalleryMetadata.rotation(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
            if (degrees == null || degrees == 0) image else Bitmap.createBitmap(image, 0, 0, image.width, image.height,
                Matrix().apply { setRotate(degrees.toFloat()) }, true)
        }

    private fun fit(bitmap: Bitmap, edge: Int): Bitmap {
        val size = GalleryMetadata.fit(bitmap.width, bitmap.height, edge)
        return if (size.width == bitmap.width && size.height == bitmap.height) bitmap
        else Bitmap.createScaledBitmap(bitmap, size.width, size.height, true)
    }

    private inline fun <T> optional(stage: String, item: MediaLibraryItem, block: () -> T?): T? = try {
        block()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        Log.w(VERIFY, "Gallery $stage unavailable file=${item.displayName} $failure")
        null
    }

    override suspend fun delete(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val item = current?.takeIf { it.uri == uri } ?: return@withContext false
        // A stale review or a row moved out of Iris1 must never authorize a different deletion.
        fun selected() = query(item.isVideo)?.item?.let {
            it.uri == uri && it.displayName == item.displayName && it.timestamp == item.timestamp
        } == true
        if (!selected()) return@withContext false
        val deleted = try {
            resolver.delete(uri, null, null) == 1
        } catch (denied: SecurityException) {
            when {
                Build.VERSION.SDK_INT >= 30 -> {
                    val sender = MediaStore.createDeleteRequest(resolver, listOf(uri)).intentSender
                    // API 30+ completes the deletion before delivering RESULT_OK.
                    confirmDelete(sender)
                }
                Build.VERSION.SDK_INT == 29 && denied is RecoverableSecurityException -> {
                    confirmDelete(denied.userAction.actionIntent.intentSender) && selected() &&
                        resolver.delete(uri, null, null) == 1
                }
                else -> false
            }
        }
        if (deleted) {
            current = null
            thumbnail = null
        }
        deleted
    }

    fun externalIntent(item: MediaLibraryItem, share: Boolean): Intent? {
        if (current != item) return null
        val intent = Intent(if (share) Intent.ACTION_SEND else Intent.ACTION_VIEW).apply {
            if (share) {
                type = item.mimeType
                putExtra(Intent.EXTRA_STREAM, item.uri)
            } else setDataAndType(item.uri, item.mimeType)
            clipData = ClipData.newRawUri(item.displayName, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return if (share) Intent.createChooser(intent, null) else intent
    }
}

/** Metadata is only displayed when reported by the file. SDR tags alone cannot identify a Log grade. */
internal object GalleryMetadata {
    fun size(width: Int, height: Int) = if (width > 0 && height > 0) Dimensions(width, height) else null

    // Budget for an ARGB review image and leave memory for the live camera and GPU.
    fun maxEdge(heapBytes: Long): Int = kotlin.math.sqrt((heapBytes / 12).coerceIn(1, 24L shl 20) / 4.0)
        .toInt().coerceAtLeast(1)

    fun fit(width: Int, height: Int, edge: Int): Dimensions {
        require(width > 0 && height > 0 && edge > 0)
        val scale = minOf(1.0, edge.toDouble() / maxOf(width, height))
        return Dimensions((width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1))
    }

    fun rotation(orientation: Int) = when (orientation) {
        ExifInterface.ORIENTATION_NORMAL -> 0
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> null
    }

    fun missingRotation(degrees: Int?, encoded: Dimensions?, width: Int, height: Int): Int {
        if (encoded == null || degrees != 90 && degrees != 270) return 0
        if (encoded.width == encoded.height || width == height) return 0
        return if ((encoded.width > encoded.height) == (width > height)) degrees else 0
    }

    private fun decimal(value: Double) = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')

    fun photo(filename: String, iso: Int, seconds: Double, aperture: Double, focal: Double, orientation: Int): String =
        buildList {
            val suffix = filename.substringAfterLast('.', "").uppercase(Locale.ROOT)
            if (suffix.isNotBlank()) add(if (suffix == "JPG") "JPEG" else suffix)
            if (iso > 0) add("ISO $iso")
            if (seconds.isFinite() && seconds > 0) add(if (seconds < 0.5) "1/${(1.0 / seconds).roundToInt()} s"
                else "${decimal(seconds)} s")
            if (aperture.isFinite() && aperture > 0) add("ƒ/${decimal(aperture)}")
            if (focal.isFinite() && focal > 0) add("${decimal(focal)} mm")
            rotation(orientation)?.let { add("$it°") }
        }.joinToString(" · ")

    fun video(actual: EncoderTelemetry, durationUs: Long?, fps: Int?): String = buildList {
        add(actual.mime.substringAfter('/').uppercase(Locale.ROOT))
        actual.bitDepth?.let { add("$it-bit") }
        if (actual.profile == ColorProfile.HLG_10BIT) add("BT.2020 HLG")
        fps?.takeIf { it > 0 }?.let { add("$it fps") }
        durationUs?.takeIf { it > 0 }?.let { add("${decimal(it / 1_000_000.0)} s") }
        actual.audioMime?.let {
            val codec = if (it == MediaFormat.MIMETYPE_AUDIO_AAC) "AAC" else it.substringAfter('/').uppercase(Locale.ROOT)
            add(when (actual.channels) {
                1 -> "$codec mono"
                2 -> "$codec stereo"
                else -> codec
            })
        }
    }.joinToString(" · ")
}
