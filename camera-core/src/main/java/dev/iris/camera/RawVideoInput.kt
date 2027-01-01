package dev.iris.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.CaptureResult as Result
import android.media.Image
import android.media.ImageReader
import android.os.SystemClock
import android.util.Log

/** The camera worker polls both queues. Only paired image leases cross to the GL thread. */
internal class RawVideoInput(
    size: Dimensions, sensor: Keys, offsetNs: Long,
    private val render: RenderSession,
) : AutoCloseable {
    private val decoder = BayerDecoder(size, sensor, offsetNs)
    // Two unmatched images, two GL leases and one slot for the next acquisition.
    private val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.RAW_SENSOR, 5)
    val surface get() = reader.surface
    private var lastPairNs = System.nanoTime()
    var dropped = 0L
        private set
    // Metadata can arrive a whole callback queue ahead of the image reader. Holding
    // extra results is cheap and does not consume another camera buffer lease.
    private val pairing = FramePairing<Image, Result>(2, 500, ::pair, { reason ->
        if (++dropped % 30 == 1L) Log.w(VERIFY, "RAW pairing dropped=$dropped reason=$reason")
    }, resultCapacity = 8)

    fun result(metadata: Result) {
        val stamp = requireNotNull(metadata[Result.SENSOR_TIMESTAMP]) { "Missing RAW sensor timestamp" }
        pairing.result(stamp, metadata, SystemClock.uptimeMillis())
    }

    fun poll() {
        for (slot in 0 until reader.maxImages) {
            val image = reader.acquireNextImage() ?: break
            pairing.image(image.timestamp, image, SystemClock.uptimeMillis())
        }
        pairing.expire(SystemClock.uptimeMillis())
        check(System.nanoTime() - lastPairNs < 4_000_000_000L) { "No paired RAW frames" }
    }

    private fun pair(image: Image, result: Result) {
        val frame = decoder.frame(image, result, image::close)
        lastPairNs = System.nanoTime()
        render.submitRaw(frame)
    }

    /** Called after the renderer has released every in-flight plane. */
    override fun close() {
        pairing.clear()
        reader.close()
    }
}

/** Decode calibration from the sensor that supplied this plane. The caller owns the lease. */
internal class BayerDecoder(private val size: Dimensions, sensor: Keys, private val offsetNs: Long = 0) {
    private var logged = false
    private val cfa = when (sensor[Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT]) {
        Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB -> BayerPattern.RGGB
        Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG -> BayerPattern.GRBG
        Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG -> BayerPattern.GBRG
        Keys.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR -> BayerPattern.BGGR
        else -> error("Unsupported RAW mosaic")
    }
    private val black = sensor[Keys.SENSOR_BLACK_LEVEL_PATTERN]?.let { pattern ->
        FloatArray(4) { pattern.getOffsetForIndex(it % 2, it / 2).toFloat() }
    }
    private val white = sensor[Keys.SENSOR_INFO_WHITE_LEVEL]

    fun frame(image: Image, result: Result, release: () -> Unit): BayerFrame {
        return try {
            require(image.width == size.width && image.height == size.height && image.format == ImageFormat.RAW_SENSOR)
            val plane = image.planes.single()
            require(plane.pixelStride == 2 && plane.rowStride >= size.width * 2)
            val peak = requireNotNull(result[Result.SENSOR_DYNAMIC_WHITE_LEVEL] ?: white).toFloat()
            val dynamic = result[Result.SENSOR_DYNAMIC_BLACK_LEVEL]?.takeIf { values ->
                values.size == 4 && values.all { it >= 0f && it < peak }
            }
            val floor = requireNotNull(dynamic ?: black) { "No RAW black calibration" }
            require(floor.all { it >= 0f && it < peak })
            val wb = requireNotNull(result[Result.COLOR_CORRECTION_GAINS]) { "Missing RAW WB gains" }
            val gains = floatArrayOf(wb.red, wb.greenEven, wb.greenOdd, wb.blue)
            val transform = requireNotNull(result[Result.COLOR_CORRECTION_TRANSFORM]) { "Missing RAW color transform" }
            val matrix = FloatArray(9) { transform.getElement(it % 3, it / 3).toFloat() }
            require(gains.all { it.isFinite() && it > 0f } && matrix.all { it.isFinite() })
            // Sensor planes exclude the HAL's post-RAW gain. Preserve the measured value
            // for SDR development, without changing the plane or DNG metadata.
            val boost = result[Result.CONTROL_POST_RAW_SENSITIVITY_BOOST]?.takeIf { it > 0 } ?: 100
            val shading = result[Result.STATISTICS_LENS_SHADING_CORRECTION_MAP]
            val correction = shading?.let { map -> FloatArray(map.gainFactorCount).also { map.copyGainFactors(it, 0) } }
            val grid = shading?.let { Dimensions(it.columnCount, it.rowCount) }
            if (!logged) {
                Log.i(VERIFY, "RAW_SENSOR paired timestamp=${image.timestamp} offsetNs=$offsetNs size=$size " +
                    "stride=${plane.rowStride} cfa=$cfa dynamic=${dynamic != null} black=${floor.contentToString()} " +
                    "white=$peak postRawBoost=$boost gains=${gains.contentToString()} matrix=${matrix.contentToString()} shading=$grid")
                logged = true
            }
            BayerFrame(plane.buffer, plane.rowStride, image.timestamp + offsetNs, cfa, floor, peak,
                gains, matrix, correction, grid, boost / 100f, release)
        } catch (failure: Throwable) {
            release()
            throw failure
        }
    }
}
