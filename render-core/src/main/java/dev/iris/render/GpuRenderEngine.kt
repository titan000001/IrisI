package dev.iris.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import dev.iris.camera.*
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID

internal const val VERIFY = "CAM_VERIFY"

class GpuRenderEngine(context: Context) : RenderEngine {
    private val app = context.applicationContext
    private val imports = File(app.filesDir, "luts")
    private val bundled = listOf("Classic Film", "Slide Chrome", "2012 Digital").map {
        LutAsset("asset:$it", it, "luts/$it.cube")
    } + BuiltInCinemaLuts.assets
    private var cached: Pair<LutAsset, CubeLut>? = null

    override fun open(plan: RenderPlan): RenderSession = GpuSession(plan, app.assets, ::load)

    private fun asset(file: File) = LutAsset(file.name, file.nameWithoutExtension.substringAfter('_'), file.name)

    override fun catalog() = bundled + imports.listFiles().orEmpty().filter {
        it.isFile && it.extension == "cube"
    }.sortedByDescending { it.lastModified() }.map(::asset)

    @Synchronized override fun removeLut(asset: LutAsset) {
        require(asset !in bundled && asset in catalog()) { "Only imported looks can be removed" }
        val file = File(imports, asset.path)
        check(file.canonicalFile.parentFile == imports.canonicalFile && file.delete()) { "Could not remove LUT" }
        if (cached?.first == asset) cached = null
    }

    private fun displayName(uri: Uri): String {
        val resolver = app.contentResolver
        return resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()
    }

    override fun importLuts(uris: List<Uri>): LutBatchImportResult {
        val imported = mutableListOf<LutAsset>()
        val failures = mutableListOf<String>()
        for (uri in uris.distinct()) {
            try {
                imported += importLut(uri)
            } catch (error: Exception) {
                val label = runCatching { displayName(uri).substringAfterLast('/') }.getOrDefault("")
                val reason = error.message ?: "Invalid cube"
                failures += if (label.isNotBlank()) "$label: $reason" else reason
                Log.w(VERIFY, "Batch LUT import skipped name=$label reason=$reason")
            }
        }
        return LutBatchImportResult(imported.distinctBy { it.id }, failures)
    }

    override fun importLut(uri: Uri): LutAsset {
        val resolver = app.contentResolver
        val name = displayName(uri)
        require(name.endsWith(".cube", true)) { "Choose a .cube file" }
        val label = name.dropLast(5).replace(Regex("[^a-zA-Z0-9 ._-]"), "_").take(80).ifBlank { "Imported" }
        imports.mkdirs()
        val file = File(imports, UUID.randomUUID().toString() + "_" + label + ".cube")
        val staging = File.createTempFile("lut", ".tmp", imports)
        try {
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                staging.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 32 * 1024 * 1024) { "LUT exceeds 32 MiB" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            val cube = staging.reader().use(CubeLutParser::parse)
            val result = synchronized(this) {
                // Serialize compare and publish across overlapping picker results. Keep the ID
                // already referenced by saved presets, even if the import has a different name.
                val duplicate = imports.listFiles().orEmpty().firstOrNull {
                    it.isFile && it.extension == "cube" && it.length() == staging.length() && identical(it, staging)
                }
                if (duplicate != null) {
                    Log.i(VERIFY, "Reused existing LUT name=$label")
                    return asset(duplicate)
                }
                check(staging.renameTo(file)) { "Could not save LUT" }
                asset(file).also { cached = it to cube }
            }
            Log.i(VERIFY, "Imported LUT name=$label size=" + cube.size)
            return result
        } finally {
            staging.delete()
        }
    }

    private fun identical(a: File, b: File): Boolean {
        val left = ByteArray(65536)
        val right = ByteArray(left.size)
        a.inputStream().use { first ->
            java.io.DataInputStream(b.inputStream()).use { second ->
                while (true) {
                    val count = first.read(left)
                    if (count < 0) return second.read() == -1
                    second.readFully(right, 0, count)
                    if (!left.contentEquals(right)) return false
                }
            }
        }
    }

    @Synchronized private fun load(lut: LutAsset): CubeLut {
        cached?.let { if (it.first == lut) return it.second }
        BuiltInCinemaLuts.load(lut.path)?.let {
            cached = lut to it
            return it
        }
        val stream = if (lut in bundled) app.assets.open(lut.path) else {
            require(lut in catalog())
            File(imports, lut.path).inputStream()
        }
        return stream.reader().use(CubeLutParser::parse).also { cached = lut to it }
    }

    override fun gradeJpeg(bytes: ByteArray, looks: LookSettings, quality: Int): ByteArray {
        if (!looks.bakeFor(ColorProfile.REC_709)) return bytes
        val cube = load(requireNotNull(looks.activeLut))
        // Bitmap.compress removes camera metadata. Keep the original exposure and optical
        // information, but never transplant an ungraded thumbnail or stale image offsets.
        val original = ExifInterface(ByteArrayInputStream(bytes))
        val tags = listOf(ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_ISO_SPEED_RATINGS,
            ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL)
        val attributes = tags.mapNotNull { tag -> original.getAttribute(tag)?.let { tag to it } }
        val orientation = original.getAttribute(ExifInterface.TAG_ORIENTATION)
        val options = BitmapFactory.Options().apply { inMutable = true }
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
        val temp = File.createTempFile("graded", ".jpg", app.cacheDir)
        try {
            val pixels = IntArray(bitmap.width)
            var changed = 0L
            for (row in 0 until bitmap.height) {
                bitmap.getPixels(pixels, 0, pixels.size, 0, row, pixels.size, 1)
                for (i in pixels.indices) {
                    val value = cube.apply(pixels[i])
                    if (pixels[i] != value) changed++
                    pixels[i] = value
                }
                bitmap.setPixels(pixels, 0, pixels.size, 0, row, pixels.size, 1)
            }
            temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) }
            if (attributes.isNotEmpty()) ExifInterface(temp.absolutePath).apply {
                for ((tag, value) in attributes) setAttribute(tag, value)
                saveAttributes()
            }
            Log.i(VERIFY, "JPEG LUT bake changedPixels=$changed orientation=$orientation quality=$quality")
            return temp.readBytes()
        } finally {
            bitmap.recycle()
            temp.delete()
        }
    }
}
