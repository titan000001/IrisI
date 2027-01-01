package dev.iris.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.view.SurfaceHolder

class CameraDiscovery(private val manager: CameraManager, private val audioManager: AudioManager) {
    fun discover(): LensCapabilityMap {
        val openable = manager.cameraIdList.toSet()
        val direct = openable.mapNotNull { read(it, openable = true) }
        val hidden = direct.flatMap { it.children }.toSortedSet() - openable
        val children = hidden.mapNotNull { read(it, openable = false) }
        val cameras = direct + children
        cameras.forEach { Log.i(VERIFY, "Characteristics id=${it.id} openable=${it.openable} " +
            "maxDigitalZoom=${it.maxDigitalZoom} zoomRange=${it.zoomRatioRange} ${it.manual}") }
        val map = LensCapabilityMap.group(cameras)
        // A missing or malformed optional codec must never remove a working photo route.
        val video = VideoDiscovery(manager, audioManager)
        return map.copy(lenses = map.lenses.map { lens ->
            val baseline = runCatching { lens.copy(video = video.forLens(lens)) }.getOrElse { error ->
                Log.w(VERIFY, "Video discovery failed key=${lens.key}", error)
                lens
            }
            runCatching { video.creative(baseline) }.getOrElse {
                Log.w(VERIFY, "Creative discovery failed key=" + lens.key, it)
                baseline
            }
        })
    }

    // One inaccessible child (or a disconnected external device) must not drop the other lenses.
    private fun read(id: String, openable: Boolean): CameraInfo? = try {
        val chars = manager.getCameraCharacteristics(id)
        val capabilities = chars[Keys.REQUEST_AVAILABLE_CAPABILITIES]?.toSet().orEmpty()
        val logical = Keys.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in capabilities
        val streams = chars[Keys.SCALER_STREAM_CONFIGURATION_MAP]
        val preview = streams?.getOutputSizes(SurfaceHolder::class.java).orEmpty()
        val raw = Keys.REQUEST_AVAILABLE_CAPABILITIES_RAW in capabilities &&
            !streams?.getOutputSizes(ImageFormat.RAW_SENSOR).isNullOrEmpty()
        val zoom = if (Build.VERSION.SDK_INT >= 30 &&
            CaptureRequest.CONTROL_ZOOM_RATIO in chars.availableCaptureRequestKeys) {
            chars[Keys.CONTROL_ZOOM_RATIO_RANGE]?.let { it.lower..it.upper }
        } else null
        val profiles = if (Build.VERSION.SDK_INT >= 33) {
            chars[Keys.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES]?.supportedProfiles.orEmpty().toSet()
        } else emptySet()
        CameraInfo(
            id = id,
            openable = openable,
            sizes = preview.map { Dimensions(it.width, it.height) },
            logical = logical,
            children = if (logical) chars.physicalCameraIds.toSet() else emptySet(),
            orientation = chars[Keys.SENSOR_ORIENTATION],
            facing = when (chars[Keys.LENS_FACING]) {
                Keys.LENS_FACING_BACK -> Facing.BACK
                Keys.LENS_FACING_FRONT -> Facing.FRONT
                Keys.LENS_FACING_EXTERNAL -> Facing.EXTERNAL
                else -> Facing.UNKNOWN
            },
            focalLengthsMm = chars[Keys.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]
                ?.filter { it.isFinite() && it > 0f }?.distinct().orEmpty(),
            activeArray = chars[Keys.SENSOR_INFO_ACTIVE_ARRAY_SIZE]?.takeUnless { it.isEmpty }
                ?.let { Dimensions(it.width(), it.height()) },
            rawSensorSupported = raw,
            rawPreviewSize = if (raw) runCatching {
                if (RawSensorGeometry.canDecode(chars)) RawSensorGeometry.select(chars) else null
            }.getOrNull() else null,
            jpegSupported = !streams?.getOutputSizes(ImageFormat.JPEG).isNullOrEmpty(),
            flashAvailable = chars[Keys.FLASH_INFO_AVAILABLE] == true,
            dynamicRangeProfiles = profiles,
            sensorSizeMm = chars[Keys.SENSOR_INFO_PHYSICAL_SIZE]?.takeIf { it.width > 0 && it.height > 0 }
                ?.let { SensorSizeMm(it.width, it.height) },
            zoomRatioRange = zoom,
            maxDigitalZoom = chars[Keys.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM]?.takeIf { it.isFinite() && it >= 1f },
            manual = chars.manualCapabilities(capabilities),
            stabilizationModes = chars.discoverStabilizationModes(),
        )
    } catch (error: Exception) {
        Log.w(VERIFY, "Cannot read camera characteristics for id=$id", error)
        null
    }

}

private fun Keys.manualCapabilities(capabilities: Set<Int>): ManualCapabilities {
    val keys = availableCaptureRequestKeys.toSet()
    val overrides = if (Keys.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in capabilities)
        availablePhysicalCameraRequestKeys.orEmpty() else emptyList()
    val af = get(Keys.CONTROL_AF_AVAILABLE_MODES)?.toSet().orEmpty()
    val ae = get(Keys.CONTROL_AE_AVAILABLE_MODES)?.toSet().orEmpty()
    val awb = get(Keys.CONTROL_AWB_AVAILABLE_MODES)?.toSet().orEmpty()
    val minimum = get(Keys.LENS_INFO_MINIMUM_FOCUS_DISTANCE)?.takeIf { it.isFinite() && it >= 0f }
    val movable = (minimum ?: 0f) > 0f && CaptureRequest.CONTROL_AF_MODE in keys
    val continuous = movable && Keys.CONTROL_AF_MODE_CONTINUOUS_PICTURE in af
    val auto = movable && Keys.CONTROL_AF_MODE_AUTO in af
    val trigger = (auto || continuous) && CaptureRequest.CONTROL_AF_TRIGGER in keys
    fun regions(key: Keys.Key<Int>, request: CaptureRequest.Key<*>) =
        if (request in keys) get(key)?.coerceAtLeast(0) ?: 0 else 0

    val cct = if (Build.VERSION.SDK_INT >= 36 &&
            CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE in keys &&
            CaptureRequest.COLOR_CORRECTION_COLOR_TINT in keys &&
            get(Keys.COLOR_CORRECTION_AVAILABLE_MODES)?.contains(Keys.COLOR_CORRECTION_MODE_CCT) == true
        ) get(Keys.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)?.let { it.lower..it.upper } else null
    // Retain the physical lens calibration when capabilities are intersected with a logical parent.
    val daylight = runCatching { Manual3AMath.daylight(this) }.getOrNull()
    val canMeasureWb = Keys.CONTROL_AWB_MODE_AUTO in awb &&
        CaptureResult.CONTROL_AWB_MODE in availableCaptureResultKeys &&
        CaptureResult.COLOR_CORRECTION_GAINS in availableCaptureResultKeys
    return ManualCapabilities(
        physicalIso = CaptureRequest.SENSOR_SENSITIVITY in overrides,
        physicalExposure = CaptureRequest.SENSOR_EXPOSURE_TIME in overrides,
        physicalFrameDuration = CaptureRequest.SENSOR_FRAME_DURATION in overrides,
        colorTemperatureRange = cct,
        daylightGains = daylight,
        supportsManualSensor = Keys.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capabilities &&
            Keys.CONTROL_AE_MODE_OFF in ae && CaptureRequest.CONTROL_AE_MODE in keys &&
            CaptureRequest.SENSOR_SENSITIVITY in keys && CaptureRequest.SENSOR_EXPOSURE_TIME in keys,
        isoRange = get(Keys.SENSOR_INFO_SENSITIVITY_RANGE)?.takeIf { it.lower > 0 }?.let { it.lower..it.upper },
        exposureTimeRangeNs = get(Keys.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.takeIf { it.lower > 0L }
            ?.let { it.lower..it.upper },
        minFocusDistance = minimum,
        hyperfocalDistance = get(Keys.LENS_INFO_HYPERFOCAL_DISTANCE)?.takeIf { it.isFinite() && it >= 0f },
        aeCompensationRange = get(Keys.CONTROL_AE_COMPENSATION_RANGE)
            ?.takeIf { CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION in keys }?.let { it.lower..it.upper },
        aeCompensationStep = get(Keys.CONTROL_AE_COMPENSATION_STEP)?.toFloat()?.takeIf { it.isFinite() },
        maxAeRegions = regions(Keys.CONTROL_MAX_REGIONS_AE, CaptureRequest.CONTROL_AE_REGIONS),
        maxAfRegions = if (trigger) regions(Keys.CONTROL_MAX_REGIONS_AF, CaptureRequest.CONTROL_AF_REGIONS) else 0,
        supportsManualFocus = movable && Keys.CONTROL_AF_MODE_OFF in af && CaptureRequest.LENS_FOCUS_DISTANCE in keys,
        supportsManualWb = (cct != null || daylight != null || canMeasureWb) &&
            Keys.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in capabilities &&
            Keys.CONTROL_AWB_MODE_OFF in awb && CaptureRequest.CONTROL_AWB_MODE in keys &&
            CaptureRequest.COLOR_CORRECTION_MODE in keys && CaptureRequest.COLOR_CORRECTION_GAINS in keys &&
            CaptureRequest.COLOR_CORRECTION_TRANSFORM in keys,
        supportsAutoWb = Keys.CONTROL_AWB_MODE_AUTO in awb && CaptureRequest.CONTROL_AWB_MODE in keys,
        supportsAeLock = get(Keys.CONTROL_AE_LOCK_AVAILABLE) == true && CaptureRequest.CONTROL_AE_LOCK in keys,
        supportsAfLock = trigger,
        supportsAwbLock = get(Keys.CONTROL_AWB_LOCK_AVAILABLE) == true && CaptureRequest.CONTROL_AWB_LOCK in keys,
        supportsContinuousAf = continuous,
        supportsAutoAf = auto,
    )
}

internal fun android.hardware.camera2.CameraCharacteristics.discoverStabilizationModes(): Set<VideoStabilizationMode> {
    val keys = availableCaptureRequestKeys
    return buildSet {
        add(VideoStabilizationMode.OFF)
        if (CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE in keys &&
            get(Keys.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                ?.contains(Keys.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
        ) {
            add(VideoStabilizationMode.OIS)
        }
        if (CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE in keys &&
            get(Keys.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                ?.contains(Keys.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
        ) {
            add(VideoStabilizationMode.EIS)
        }
    }
}
