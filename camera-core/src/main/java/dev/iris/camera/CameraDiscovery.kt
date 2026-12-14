package dev.iris.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics as Keys
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Log
import android.view.SurfaceHolder

class CameraDiscovery(private val manager: CameraManager) {
    fun discover(): LensCapabilityMap {
        val openable = manager.cameraIdList.toSet()
        val direct = openable.mapNotNull { read(it, openable = true) }
        val hidden = direct.flatMap { it.children }.toSortedSet() - openable
        val children = hidden.mapNotNull { read(it, openable = false) }
        return LensCapabilityMap.group(direct + children)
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
            dynamicRangeProfiles = profiles,
            sensorSizeMm = chars[Keys.SENSOR_INFO_PHYSICAL_SIZE]?.takeIf { it.width > 0 && it.height > 0 }
                ?.let { SensorSizeMm(it.width, it.height) },
            zoomRatioRange = zoom,
        )
    } catch (error: Exception) {
        Log.w("CAM_VERIFY", "Cannot read camera characteristics for id=$id", error)
        null
    }

}
