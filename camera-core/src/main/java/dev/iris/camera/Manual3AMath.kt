package dev.iris.camera

import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import kotlin.math.expm1
import kotlin.math.pow
import kotlin.math.roundToInt

internal data class SeededExposure(val iso: Int, val exposureTimeNs: Long)
internal data class MeteringArea(val left: Int, val top: Int, val side: Int)

/** EV is a physical offset. Camera2 represents it as a lens-specific number of steps. */
internal fun ManualControls.rebaseEv(previous: Float?, next: Float?): ManualControls {
    if (evSteps == 0 || previous == next || previous == null || next == null ||
        !previous.isFinite() || previous <= 0f || !next.isFinite() || next <= 0f) return this
    val magnitude = kotlin.math.abs(evSteps.toDouble()) * previous / next
    val steps = magnitude.roundToInt()
    return copy(evSteps = if (evSteps < 0) -steps else steps)
}

internal object Manual3AMath {
    private fun WhiteBalance.bounded(cct: IntRange? = null) = WhiteBalance(
        kelvin.coerceIn(cct ?: WhiteBalance.KELVIN),
        tint.coerceIn(if (cct != null) -50..50 else WhiteBalance.TINT),
    )

    // Keep the requested pair intact for capture. Prefer the last AE frame interval
    // before entering manual mode, so subsequent slow results cannot ratchet it up.
    fun previewTime(requestedNs: Long, frameNs: Long?, range: LongRange): Long {
        val budget = 1_000_000_000L / 30
        return minOf(requestedNs, frameNs?.takeIf { it > 0 } ?: budget, budget).coerceIn(range)
    }

    /** Approximate illuminant correction, independent of any particular sensor's calibration.
     * Sample Planck radiance at representative RGB wavelengths, relative to 5500 K.
     * Compress the inverse ratios to fit Camera2's portable 1..3 gain interval. */
    fun gains(wb: WhiteBalance): RggbGains {
        val (kelvin, tint) = wb.bounded()
        fun correction(wavelengthNm: Double): Double {
            val c2OverLambda = 14_387_769.0 / wavelengthNm // Second radiation constant in nm K
            return (expm1(c2OverLambda / kelvin) / expm1(c2OverLambda / 5500.0)).pow(0.43)
        }
        val red = correction(610.0)
        // Positive tint shifts toward magenta by reducing both green channels equally.
        val green = correction(545.0) * 2.0.pow(-tint / 400.0)
        val blue = correction(460.0)
        val floor = minOf(red, green, blue)
        fun normalized(channel: Double) = (channel / floor).coerceIn(1.0, 3.0).toFloat()
        val g = normalized(green)
        return RggbGains(normalized(red), g, g, normalized(blue))
    }

    /** Project D55 XYZ through the reference and per-unit sensor transforms.
     * Interpolate the responses in reciprocal temperature at the origin of gains(). */
    fun daylight(sensor: Keys): RggbGains? {
        fun ColorSpaceTransform.map(xyz: FloatArray) = FloatArray(3) { row ->
            var sum = 0f
            for (column in 0..2) sum += getElement(column, row).toFloat() * xyz[column]
            sum
        }
        fun response(color: ColorSpaceTransform?, calibration: ColorSpaceTransform?): FloatArray? {
            val reference = color?.map(floatArrayOf(.95682f, 1f, .92149f)) ?: return null
            return (calibration?.map(reference) ?: reference).takeIf { rgb ->
                rgb.all { it.isFinite() && it > 0f } && rgb.max() / rgb.min() <= 8f
            }
        }
        fun temperature(light: Int?) = when (light) {
            Keys.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_A -> 2856f
            Keys.SENSOR_REFERENCE_ILLUMINANT1_D50 -> 5003f
            Keys.SENSOR_REFERENCE_ILLUMINANT1_D55 -> 5503f
            Keys.SENSOR_REFERENCE_ILLUMINANT1_D65 -> 6504f
            Keys.SENSOR_REFERENCE_ILLUMINANT1_D75 -> 7504f
            else -> null
        }
        val a = response(sensor[Keys.SENSOR_COLOR_TRANSFORM1], sensor[Keys.SENSOR_CALIBRATION_TRANSFORM1])
        val b = response(sensor[Keys.SENSOR_COLOR_TRANSFORM2], sensor[Keys.SENSOR_CALIBRATION_TRANSFORM2])
        val t1 = temperature(sensor[Keys.SENSOR_REFERENCE_ILLUMINANT1])
        val t2 = temperature(sensor[Keys.SENSOR_REFERENCE_ILLUMINANT2]?.toInt())
        val rgb = if (a != null && b != null && t1 != null && t2 != null && t1 != t2) {
            val weight = ((1f / 5500 - 1f / t1) / (1f / t2 - 1f / t1)).coerceIn(0f, 1f)
            FloatArray(3) { a[it] + weight * (b[it] - a[it]) }
        } else if (t1 == null && t2 != null && b != null) b else a ?: b ?: return null
        return RggbGains(rgb[1] / rgb[0], 1f, 1f, rgb[1] / rgb[2])
    }

    fun vector(wb: WhiteBalance, reference: RggbGains): RggbChannelVector {
        val delta = gains(wb)
        val r = reference.red * delta.red
        val even = reference.greenEven * delta.greenEven
        val odd = reference.greenOdd * delta.greenOdd
        val b = reference.blue * delta.blue
        val floor = minOf(r, even, odd, b)
        fun channel(value: Float) = (value / floor).coerceIn(1f, 3f)
        return RggbChannelVector(channel(r), channel(even), channel(odd), channel(b))
    }

    private fun LensCapabilities.canExposeManually() = supportsManualSensor &&
        isoRange?.let { it.first > 0 && !it.isEmpty() } == true &&
        exposureTimeRangeNs?.let { it.first > 0 && !it.isEmpty() } == true

    /** Keep AE running until there is a real measurement for each unspecified parameter. */
    fun seed(controls: ManualControls, latest: CaptureTelemetry?, lens: LensCapabilities): SeededExposure? {
        if (!controls.manualExposure || !lens.canExposeManually()) return null
        val iso = controls.iso ?: latest?.iso?.takeIf { it > 0 } ?: return null
        val time = controls.exposureTimeNs ?: latest?.exposureTimeNs?.takeIf { it > 0 } ?: return null
        return SeededExposure(iso.coerceIn(requireNotNull(lens.isoRange)),
            time.coerceIn(requireNotNull(lens.exposureTimeRangeNs)))
    }

    fun clamp(controls: ManualControls, lens: LensCapabilities): ManualControls {
        val manual = lens.canExposeManually()
        val iso = if (manual) controls.iso?.coerceIn(requireNotNull(lens.isoRange)) else null
        val time = if (manual) controls.exposureTimeNs?.coerceIn(requireNotNull(lens.exposureTimeRangeNs)) else null
        val focus = lens.minFocusDistance?.takeIf { lens.supportsManualFocus && it.isFinite() && it > 0f }
            ?.let { max -> controls.focusDistance?.takeIf { it.isFinite() }?.coerceIn(0f, max) }
        val ev = lens.aeCompensationRange?.takeIf { lens.supportsEv && 0 in it }
        return controls.copy(
            iso = iso,
            exposureTimeNs = time,
            focusDistance = focus,
            whiteBalance = if (lens.supportsManualWb) controls.whiteBalance?.bounded(lens.manual.colorTemperatureRange) else null,
            evSteps = ev?.let { controls.evSteps.coerceIn(it) } ?: 0,
            aeLocked = controls.aeLocked && lens.supportsAeLock && iso == null && time == null,
            afLocked = controls.afLocked && lens.supportsAfLock && focus == null,
            torchEnabled = controls.torchEnabled && lens.flashAvailable,
            meteringPoint = controls.meteringPoint?.takeIf {
                (lens.maxAeRegions > 0 || lens.maxAfRegions > 0) && it.valid()
            },
        )
    }

    private fun Dimensions.valid() = width > 0 && height > 0
    private fun MeteringPoint.valid() = x in 0f..1f && y in 0f..1f && viewSize.valid() &&
        displayRotation in 0..270 && displayRotation % 90 == 0

    /** zoomRatio is the residual center crop. CONTROL_ZOOM_RATIO already uses post-zoom
     * coordinates for AF/AE regions, so pass 1 when the HAL applies that zoom. */
    fun metering(point: MeteringPoint, preview: PreviewSpec, sensor: Dimensions, zoomRatio: Float) =
        area(point, preview, sensor, zoomRatio)?.let {
            MeteringRectangle(it.left, it.top, it.side, it.side, MeteringRectangle.METERING_WEIGHT_MAX)
        }

    fun area(point: MeteringPoint, preview: PreviewSpec, sensor: Dimensions, zoomRatio: Float): MeteringArea? {
        if (!point.valid() || !sensor.valid() || !preview.size.valid() ||
            !zoomRatio.isFinite() || zoomRatio <= 0f) return null
        val orientation = preview.sensorOrientation ?: return null
        val front = preview.facing == Facing.FRONT
        val rotation = (orientation + (if (front) point.displayRotation else -point.displayRotation) + 360) % 360
        val (width, height) = preview.framing
        val swap = rotation == 90 || rotation == 270
        val imageW = if (swap) height else width
        val imageH = if (swap) width else height
        val (viewW, viewH) = point.viewSize
        val fit = minOf(viewW.toDouble() / imageW, viewH.toDouble() / imageH)
        // Reject taps in letterbox bars. Allow half a pixel of layout rounding.
        val dx = (point.x - 0.5) * viewW
        val dy = (point.y - 0.5) * viewH
        if (kotlin.math.abs(dx) > (fit * imageW + 1) / 2 ||
            kotlin.math.abs(dy) > (fit * imageH + 1) / 2) return null
        val x = dx / (fit * imageW) * (if (front) -1 else 1)
        val y = dy / (fit * imageH)
        val (u, v) = when (rotation) {
            0 -> x to y
            90 -> y to -x
            180 -> -x to -y
            270 -> -y to x
            else -> return null
        }
        // Camera previews center-crop the active array to the unrotated stream aspect.
        val scale = minOf(sensor.width.toDouble() / width, sensor.height.toDouble() / height) /
            zoomRatio.coerceAtLeast(1f)
        val cropW = (width * scale).roundToInt().coerceIn(1, sensor.width)
        val cropH = (height * scale).roundToInt().coerceIn(1, sensor.height)
        val side = (minOf(cropW, cropH) / 10).coerceAtLeast(1)
        fun start(axis: Int, crop: Int, offset: Double): Int {
            val edge = (axis - crop) / 2
            return edge + ((offset + 0.5) * crop - side / 2.0).roundToInt().coerceIn(0, crop - side)
        }
        return MeteringArea(start(sensor.width, cropW, u), start(sensor.height, cropH, v), side)
    }
}
