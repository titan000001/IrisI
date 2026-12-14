package dev.iris.camera

import kotlin.math.abs

enum class Facing { BACK, FRONT, EXTERNAL, UNKNOWN }

data class Dimensions(val width: Int, val height: Int) {
    internal val area get() = width.toLong() * height
    internal val aspect get() = maxOf(width, height).toDouble() / minOf(width, height)
}

data class SensorSizeMm(val width: Float, val height: Float)

/** cameraId is always an openable ID. Only the physical route binds an output to a child. */
sealed interface LensRoute {
    val cameraId: String
    val sizes: List<Dimensions>
    val sensorOrientation: Int?

    data class DirectOpen(
        override val cameraId: String,
        override val sizes: List<Dimensions>,
        override val sensorOrientation: Int?,
    ) : LensRoute

    data class LogicalPhysicalSurface(
        override val cameraId: String,
        override val sizes: List<Dimensions>,
        override val sensorOrientation: Int?,
        val physicalId: String,
    ) : LensRoute

    data class LogicalZoomRatio(
        override val cameraId: String,
        override val sizes: List<Dimensions>,
        override val sensorOrientation: Int?,
        val ratio: Float,
    ) : LensRoute
}

data class LensCapabilities(
    val key: String,
    val logicalId: String?,
    val physicalId: String?,
    val facing: Facing,
    val focalLengthsMm: List<Float>,
    val activeArray: Dimensions?,
    val routes: List<LensRoute>,
    val rawSensorSupported: Boolean,
    val dynamicRangeProfiles: Set<Long>,
    val sensorSizeMm: SensorSizeMm?,
    val zoomRatioRange: ClosedFloatingPointRange<Float>?,
)

data class LensCapabilityMap(
    val lenses: List<LensCapabilities> = emptyList(),
    val activeArrays: Map<String, Dimensions> = emptyMap(),
) {
    companion object {
        /** Deduplicate by camera identity, never by label, focal length or camera list order. */
        internal fun group(cameras: List<CameraInfo>): LensCapabilityMap {
            val parents = cameras.filter { it.openable && it.logical }
            val entries = cameras.mapNotNull { camera ->
                val owners = parents.filter { camera.id in it.children && camera.id != it.id }
                val routes = buildList {
                    if (camera.openable && camera.preview.isNotEmpty()) {
                        add(LensRoute.DirectOpen(camera.id, camera.preview, camera.orientation))
                    }
                    for (parent in owners) {
                        val common = camera.preview.filter { it in parent.preview }
                        if (common.isNotEmpty()) {
                            add(LensRoute.LogicalPhysicalSurface(parent.id, common,
                                camera.orientation ?: parent.orientation, camera.id))
                        }
                    }
                    for (parent in owners) {
                        if (parent.preview.isEmpty()) continue
                        val ratio = camera.zoomFrom(parent, cameras) ?: continue
                        add(LensRoute.LogicalZoomRatio(parent.id, parent.preview, parent.orientation, ratio))
                    }
                }
                if (routes.isEmpty()) return@mapNotNull null
                val owner = owners.firstOrNull { parent -> routes.any { it.cameraId == parent.id } }
                    ?: owners.firstOrNull()
                LensCapabilities(
                    key = camera.id,
                    logicalId = owner?.id ?: camera.id.takeIf { camera.logical },
                    physicalId = camera.id.takeIf { owner != null },
                    facing = camera.facing,
                    focalLengthsMm = camera.focalLengthsMm,
                    activeArray = camera.activeArray,
                    routes = routes,
                    rawSensorSupported = camera.rawSensorSupported,
                    dynamicRangeProfiles = camera.dynamicRangeProfiles,
                    sensorSizeMm = camera.sensorSizeMm,
                    zoomRatioRange = owner?.zoomRatioRange ?: camera.zoomRatioRange,
                )
            }
            // A logical device with inaccessible sub-camera metadata still has its own preview.
            val represented = entries.flatMap { it.routes }
                .filterNot { it is LensRoute.DirectOpen }.map { it.cameraId }.toSet()
            val selectable = entries.filterNot { it.key in represented }.sortedBy { it.facing }
            return LensCapabilityMap(selectable, cameras.mapNotNull { camera ->
                camera.activeArray?.let { camera.id to it }
            }.toMap())
        }
    }
}

/** Platform-independent snapshot of one CameraCharacteristics record. */
internal data class CameraInfo(
    val id: String,
    val openable: Boolean,
    val sizes: List<Dimensions>,
    val logical: Boolean = false,
    val children: Set<String> = emptySet(),
    val orientation: Int? = null,
    val facing: Facing = Facing.UNKNOWN,
    val focalLengthsMm: List<Float> = emptyList(),
    val activeArray: Dimensions? = null,
    val rawSensorSupported: Boolean = false,
    val dynamicRangeProfiles: Set<Long> = emptySet(),
    val sensorSizeMm: SensorSizeMm? = null,
    val zoomRatioRange: ClosedFloatingPointRange<Float>? = null,
) {
    // A preview budget only. Every candidate must come from the stream configuration map.
    val preview = sizes.filter { it.width > 0 && it.height > 0 }.distinct().sortedWith(
        compareBy<Dimensions> { it.area > 1920L * 1080 }
            .thenBy { size -> activeArray?.let { abs(size.aspect - it.aspect) } ?: 0.0 }
            .thenBy { if (it.area > 1920L * 1080) it.area else -it.area }
    )

    // Approximate the field-of-view match, accounting for differing sensor widths.
    // Only capture results can identify the lens actually selected by the OEM.
    fun zoomFrom(parent: CameraInfo, cameras: List<CameraInfo>): Float? {
        val allowed = parent.zoomRatioRange ?: return null
        val width = sensorSizeMm?.width ?: return null
        val parentWidth = parent.sensorSizeMm?.width ?: return null
        val focal = focalLengthsMm.singleOrNull() ?: return null
        // The focal-length array is sorted. Its first entry need not be the default.
        val reference = parent.focalLengthsMm.singleOrNull() ?: cameras.singleOrNull {
            it.id in parent.children && it.sensorSizeMm == parent.sensorSizeMm &&
                it.activeArray != null && it.activeArray == parent.activeArray
        }?.focalLengthsMm?.singleOrNull()?.takeIf { it in parent.focalLengthsMm } ?: return null
        return ((focal / width) / (reference / parentWidth)).takeIf {
            it.isFinite() && it > 0f && it in allowed
        }
    }
}
