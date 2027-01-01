package dev.iris.camera

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.media.ExifInterface
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import java.io.FileOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal data class SavedCapture(
    val path: String, val bytes: Long, val dimensions: Dimensions,
    val iso: Int?, val exposureTimeNs: Long?, val activePhysicalId: String?,
)

/** Freeze both the grade and output quality with the shutter, before the async disk write. */
internal data class JpegSettings(val looks: LookSettings, val quality: Int)

/** One owner per reader. Each submitted result gets one terminal callback, including on close. */
internal class DngCaptureWriter(
    context: Context,
    private val reader: ImageReader,
    private val characteristics: CameraCharacteristics,
    private val captures: CaptureBridge,
    private val onSaved: (SavedCapture) -> Unit,
    private val onDropped: (String) -> Unit,
    private val onMissingDngMetadata: (String) -> Unit,
    private val rawView: RawPhotoPreview? = null,
) : AutoCloseable {
    private data class Shot(val result: CaptureResult, val rotation: Int, val physicalId: String?, val jpeg: JpegSettings?,
                            val preview: Boolean = false)

    private val storage = CaptureStorage(context.applicationContext)
    // Reserve a slot for acquisition so the next callback can always drain the producer.
    private val capacity = (reader.maxImages - 1).coerceIn(1, 3)
    private val lifecycle = RawCaptureLifecycle(capacity)
    // Repeating requests and stills share one RAW surface. Only the still callback may
    // enqueue a disk write. Reserve three writes and at most one in-flight preview lease.
    private var previewBusy = false
    private val pairing = FramePairing<Image, Shot>(capacity, RawCaptureLifecycle.timeoutMs(0), ::queue, onDropped,
        resultCapacity = if (rawView == null) capacity else 12,
        dropResult = { shot, reason -> if (!shot.preview) onDropped(reason) },
        disposable = { it.preview })
    // Until metadata arrives an image has no request ID. Long exposures run singly.
    @Volatile var imageWaitMs = RawCaptureLifecycle.timeoutMs(0)
    private val thread = HandlerThread("Iris-image-pairing").apply { start() }
    private val handler = Handler(thread.looper)
    private var closed = false
    private val expiry = Runnable {
        pairing.expire(SystemClock.uptimeMillis())
        scheduleExpiry()
    }

    init {
        try {
            reader.setOnImageAvailableListener({ acquire() }, handler)
        } catch (e: Exception) {
            thread.quitSafely()
            throw e
        }
    }

    private fun scheduleExpiry() {
        handler.removeCallbacks(expiry)
        pairing.deadline?.let { handler.postAtTime(expiry, it) }
    }

    private fun acquire() {
        if (lifecycle.stopping) return
        val image = try {
            try {
                reader.acquireNextImage()
            } catch (e: IllegalStateException) {
                if (!pairing.relievePressure()) throw e
                reader.acquireNextImage()
            }
        } catch (e: RuntimeException) {
            // A missing image is counted exactly once, when its associated result expires.
            Log.w(VERIFY, "Image acquisition failed", e)
            null
        } ?: return
        pairing.image(image.timestamp, image, SystemClock.uptimeMillis(), imageWaitMs)
        scheduleExpiry()
    }

    @Synchronized
    fun result(metadata: CaptureResult, rotationDegrees: Int, activePhysicalId: String?, waitMs: Long, jpeg: JpegSettings?) {
        if (closed) return onDropped("Reader closed")
        val timestamp = metadata[CaptureResult.SENSOR_TIMESTAMP] ?: return onDropped("Missing sensor timestamp")
        handler.post {
            pairing.result(timestamp, Shot(metadata, rotationDegrees, activePhysicalId, jpeg), SystemClock.uptimeMillis(), waitMs)
            scheduleExpiry()
        }
    }

    @Synchronized
    fun preview(metadata: CaptureResult) {
        if (closed || rawView == null) return
        val stamp = metadata[CaptureResult.SENSOR_TIMESTAMP] ?: return
        handler.post {
            pairing.result(stamp, Shot(metadata, 0, null, null, preview = true), SystemClock.uptimeMillis(), 500)
            scheduleExpiry()
        }
    }

    private fun queue(image: Image, shot: Shot) {
        if (shot.preview) {
            if (previewBusy || rawView == null) return image.close()
            previewBusy = true
            rawView.submit(image, shot.result) {
                image.close()
                handler.post {
                    previewBusy = false
                    releaseIfDrained()
                }
            }
            return
        }
        if (!lifecycle.beginWrite(image.timestamp, shot.result[CaptureResult.SENSOR_TIMESTAMP])) {
            image.close()
            return onDropped("Reader busy or timestamp mismatch")
        }
        try {
            disk.execute {
                // Some vendor DngCreator implementations throw AssertionError on bad metadata.
                val outcome = runCatching { image.use { save(it, shot) } }
                handler.post {
                    lifecycle.finishWrite()
                    releaseIfDrained()
                    outcome.fold(onSaved) { error ->
                        Log.e(VERIFY, "Capture save failed", error)
                        val reason = error.message ?: "Capture save failed"
                        if (shot.jpeg == null && (error is IllegalArgumentException || error is IllegalStateException) &&
                            reason.contains("Missing metadata fields for tag", ignoreCase = true)) {
                            onMissingDngMetadata(reason)
                        } else onDropped(reason)
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            image.close()
            lifecycle.finishWrite()
            onDropped("Writer queue full")
        }
    }

    private fun save(image: Image, shot: Shot): SavedCapture {
        val raw = image.format == ImageFormat.RAW_SENSOR
        val result = shot.result
        val file = storage.publish(raw) { stream ->
            if (raw) {
                DngCreator(characteristics, result).use { creator ->
                    creator.setOrientation(exifRotation(shot.rotation))
                    creator.writeImage(stream, image)
                }
                Dimensions(image.width, image.height)
            } else {
                check(image.format == ImageFormat.JPEG)
                writeJpeg(stream, image, requireNotNull(shot.jpeg))
            }
        }
        val saved = SavedCapture(file.path, file.bytes, file.dimensions, result[CaptureResult.SENSOR_SENSITIVITY],
            result[CaptureResult.SENSOR_EXPOSURE_TIME], shot.physicalId)
        Log.i(VERIFY, "Saved file=${saved.path} bytes=${saved.bytes} dimensions=${saved.dimensions.width}x${saved.dimensions.height} " +
            "iso=${saved.iso} exposureTimeNs=${saved.exposureTimeNs} activePhysicalId=${saved.activePhysicalId} " +
            "dngDirect=$raw timestampNs=${image.timestamp} frameDurationNs=${result[CaptureResult.SENSOR_FRAME_DURATION]} rotation=${shot.rotation}")
        return saved
    }

    private fun writeJpeg(stream: FileOutputStream, image: Image, settings: JpegSettings): Dimensions {
        val source = image.planes.single().buffer.duplicate()
        val look = settings.looks
        val data = if (look.bakeFor(ColorProfile.REC_709)) {
            val bytes = ByteArray(source.remaining()).also { source.get(it) }
            java.nio.ByteBuffer.wrap(requireNotNull(captures.renderer).gradeJpeg(bytes, look, settings.quality))
        } else source
        while (data.hasRemaining()) check(stream.channel.write(data) > 0) { "Incomplete JPEG" }
        // JPEG_ORIENTATION can rotate encoded pixels without changing Image.width/height.
        stream.channel.position(0)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFileDescriptor(stream.fd, null, options)
        check(options.outWidth > 0 && options.outHeight > 0) { "Invalid JPEG dimensions" }
        return Dimensions(options.outWidth, options.outHeight)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        handler.post {
            lifecycle.stop()
            reader.setOnImageAvailableListener(null, null)
            handler.removeCallbacks(expiry)
            pairing.clear()
            releaseIfDrained()
        }
    }

    private fun releaseIfDrained() {
        if (!lifecycle.drained || previewBusy) return
        reader.close()
        thread.quitSafely()
    }

    private companion object {
        // Bound total gralloc ownership across session changes too. Never run writes on the caller.
        val disk = ThreadPoolExecutor(1, 1, 15L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(2))
            .apply { allowCoreThreadTimeOut(true) }
    }
}

internal fun exifRotation(degrees: Int): Int = when (Math.floorMod(degrees, 360)) {
    0 -> ExifInterface.ORIENTATION_NORMAL
    90 -> ExifInterface.ORIENTATION_ROTATE_90
    180 -> ExifInterface.ORIENTATION_ROTATE_180
    270 -> ExifInterface.ORIENTATION_ROTATE_270
    else -> error("Invalid capture rotation")
}
