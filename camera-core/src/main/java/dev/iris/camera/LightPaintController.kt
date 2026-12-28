package dev.iris.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.util.Log
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class LightPaintController(
    private val context: Context, private val session: CreativeSession, private val jpegQuality: Int,
) {
    suspend fun capture(render: LightPaintSession, size: Dimensions, orientation: Int, poll: suspend () -> Unit): String? {
        val blend = session.settings.lightPaintBlendMode
        render.startLightPaint(blend)
        var start = System.nanoTime()
        var elapsed = 0L
        var paused = false
        var tick = start
        session.update { it.copy(phase = CreativePhase.ACTIVE) }
        while (true) {
            poll()
            val now = System.nanoTime()
            if (!paused && now - tick >= 100_000_000L) {
                session.update { it.copy(elapsedMs = (elapsed + now - start) / 1_000_000L) }
                tick = now
            }
            when (session.commands.tryReceive().getOrNull()) {
                CameraIntent.PauseLightPaint -> if (!paused) {
                    render.pauseLightPaint()
                    paused = true
                    elapsed += now - start
                    session.update { it.copy(phase = CreativePhase.PAUSED, elapsedMs = elapsed / 1_000_000L) }
                }
                CameraIntent.StartLightPaint -> if (paused) {
                    render.startLightPaint(blend)
                    paused = false
                    start = now
                    session.update { it.copy(phase = CreativePhase.ACTIVE) }
                }
                CameraIntent.ResetLightPaint -> {
                    render.resetLightPaint()
                    session.update { it.copy(frames = 0, elapsedMs = 0) }
                    return null
                }
                CameraIntent.StopAndSaveLightPaint -> {
                    if (!paused) {
                        render.pauseLightPaint()
                        elapsed += now - start
                    }
                    session.update { it.copy(phase = CreativePhase.SAVING, elapsedMs = elapsed / 1_000_000L) }
                    val output = save(render.readLightPaint(), size, orientation)
                    Log.i(VERIFY, "LightPaint saved blend=$blend elapsedMs=${elapsed/1_000_000L} $output")
                    return output.path
                }
                else -> Unit
            }
        }
    }

    private suspend fun save(bitmap: Bitmap, size: Dimensions, degrees: Int): CaptureStorage.Output {
        val file = File.createTempFile("paint-", ".jpg", context.cacheDir)
        try {
            try {
                check(bitmap.width == size.width && bitmap.height == size.height)
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, it)) }
            } finally {
                bitmap.recycle()
            }
            val orientation = exifRotation(degrees)
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
            val exif = ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)
            check(exif == orientation) { "JPEG orientation unconfirmed" }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            check(options.outWidth == size.width && options.outHeight == size.height)
            options.inJustDecodeBounds = false
            options.inSampleSize = 8
            val frame = checkNotNull(BitmapFactory.decodeFile(file.path, options))
            try {
                val pixels = IntArray(frame.width)
                var sum = 0.0
                var peak = 0.0
                for (row in 0 until frame.height) {
                    frame.getPixels(pixels, 0, frame.width, 0, row, frame.width, 1)
                    for (p in pixels) {
                        val y = .2126 * (p ushr 16 and 255) + .7152 * (p ushr 8 and 255) + .0722 * (p and 255)
                        sum += y
                        peak = maxOf(peak, y)
                    }
                }
                val mean = sum / frame.width / frame.height
                Log.i(VERIFY, "LightPaint JPEG size=$size exif=$exif rotation-degrees=$degrees quality=$jpegQuality " +
                    "meanLuma=$mean maxLuma=$peak nonBlack=${peak > 3}")
                check(peak > 3) { "Black light painting" }
            } finally {
                frame.recycle()
            }
            currentCoroutineContext().ensureActive()
            return CaptureStorage(context).publish(false) { output ->
                file.inputStream().use { it.copyTo(output) }
                size
            }
        } finally {
            file.delete()
        }
    }
}
