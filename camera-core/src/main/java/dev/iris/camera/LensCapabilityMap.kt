package dev.iris.camera

import kotlin.math.abs

internal const val PREVIEW_PIXEL_BUDGET = 2_100_000L

enum class Facing { BACK, FRONT, EXTERNAL, UNKNOWN }

data class Dimensions(val width: Int, val height: Int) {
    internal val area get() = width.toLong() * height
    internal val aspect get() = maxOf(width, height).toDouble() / minOf(width, height)
}

data class SensorSizeMm(val width: Float, val height: Float)

/** Values from one characteristics record. Unknown ranges stay absent, missing keys confer no support. */
data class ManualCapabilities(
    val supportsManualSensor: Boolean = false,
    val isoRange: IntRange? = null,
    val exposureTimeRangeNs: LongRange? = null,
    val minFocusDistance: Float? = null,
    val hyperfocalDistance: Float? = null,
    val aeCompensationRange: IntRange? = null,
    val aeCompensationStep: Float? = null,
    val maxAeRegions: Int = 0,
    val maxAfRegions: Int = 0,
    val supportsManualFocus: Boolean = false,
    val supportsManualWb: Boolean = false,
    val supportsAutoWb: Boolean = false,
    val supportsAeLock: Boolean = false,
    val supportsAfLock: Boolean = false,
    val supportsAwbLock: Boolean = false,
    val supportsContinuousAf: Boolean = false,
    val supportsAutoAf: Boolean = false,
    val colorTemperatureRange: IntRange? = null,
    val physicalIso: Boolean = false,
    val physicalExposure: Boolean = false,
    val physicalFrameDuration: Boolean = false,
    val daylightGains: RggbGains? = null,
)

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
    val manual: ManualCapabilities = ManualCapabilities(),
    val jpegSupported: Boolean = false,
    val flashAvailable: Boolean = false,
    val video: VideoCapabilities = VideoCapabilities(),
    val lightPaintSizes: Map<LensRoute, Dimensions> = emptyMap(),
    val timelapseOptions: List<VideoOption> = emptyList(),
    val rawPreviewSize: Dimensions? = null,
    /** Maximum digital crop relative to this lens, independent of optical routing. */
    val maxDigitalZoom: Float? = null,
    val stabilizationModes: Set<VideoStabilizationMode> = setOf(VideoStabilizationMode.OFF),
) {
    val videoZoomLimit get() = maxDigitalZoom?.takeIf { it.isFinite() && it > 1f }
    val detents by lazy { ManualDetents.from(this) }
    val pipelines get() = video.options.map { it.pipeline }.toSet()
    val rawVideoSizes get() = video.options.filter { it.pipeline == VideoPipelineMode.RAW_ISP }
        .map { it.inputSize }.distinct()
    val supportsManualSensor get() = manual.supportsManualSensor
    val isoRange get() = manual.isoRange
    val exposureTimeRangeNs get() = manual.exposureTimeRangeNs
    val minFocusDistance get() = manual.minFocusDistance
    val hyperfocalDistance get() = manual.hyperfocalDistance
    val aeCompensationRange get() = manual.aeCompensationRange
    val aeCompensationStep get() = manual.aeCompensationStep
    val maxAeRegions get() = manual.maxAeRegions
    val maxAfRegions get() = manual.maxAfRegions
    val supportsManualFocus get() = manual.supportsManualFocus
    val supportsManualWb get() = manual.supportsManualWb
    val supportsAeLock get() = manual.supportsAeLock
    val supportsAfLock get() = manual.supportsAfLock
    val supportsAwbLock get() = manual.supportsAwbLock
    val supportsManualExposure get() = supportsManualSensor && isoRange != null && exposureTimeRangeNs != null
    val supportsEv get() = aeCompensationRange?.let { it.first < it.last } == true &&
        (aeCompensationStep ?: 0f) > 0f
}

data class LensCapabilityMap(
    val lenses: List<LensCapabilities> = emptyList(),
    val activeArrays: Map<String, Dimensions> = emptyMap(),
    val capabilitiesById: Map<String, ManualCapabilities> = emptyMap(),
) {
    // Keep capability discovery lossless. Optical grouping only changes presentation and selection.
    internal val optics by lazy { OpticalLenses(this) }
    internal val primaryByFacing by lazy {
        lenses.filter { it.routes.isNotEmpty() }.groupBy { it.facing }.mapValues { (_, members) ->
            members.maxWith(compareBy<LensCapabilities> { lens ->
                lens.routes.any { it is LensRoute.LogicalZoomRatio && abs(it.ratio - 1f) < 0.01f }
            }.thenBy { lens ->
                lens.logicalId != null && lens.activeArray != null && lens.activeArray == activeArrays[lens.logicalId]
            }.thenBy { it.sensorSizeMm?.let { size -> size.width * size.height } ?: 0f }
                .thenBy { it.activeArray?.area ?: 0L }
                .thenBy { it.rawSensorSupported }.thenBy { it.supportsManualExposure })
        }
    }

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
                    rawPreviewSize = camera.rawPreviewSize?.takeIf { routes.any { it !is LensRoute.LogicalZoomRatio } },
                    jpegSupported = camera.jpegSupported,
                    flashAvailable = camera.flashAvailable,
                    dynamicRangeProfiles = camera.dynamicRangeProfiles,
                    sensorSizeMm = camera.sensorSizeMm,
                    zoomRatioRange = owner?.zoomRatioRange ?: camera.zoomRatioRange,
                    maxDigitalZoom = camera.maxDigitalZoom ?: camera.zoomRatioRange?.endInclusive,
                    manual = camera.manual,
                    stabilizationModes = camera.stabilizationModes,
                )
            }
            // A logical device with inaccessible sub-camera metadata still has its own preview.
            val represented = entries.flatMap { it.routes }
                .filterNot { it is LensRoute.DirectOpen }.map { it.cameraId }.toSet()
            val selectable = entries.filterNot { it.key in represented }.sortedBy { it.facing }
            return LensCapabilityMap(selectable, cameras.mapNotNull { camera ->
                camera.activeArray?.let { camera.id to it }
            }.toMap(), cameras.associate { it.id to it.manual })
        }
    }
}

internal fun LensCapabilityMap.defaultLensKey(): String? =
    Facing.entries.firstNotNullOfOrNull { primaryByFacing[it]?.key }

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
    val manual: ManualCapabilities = ManualCapabilities(),
    val jpegSupported: Boolean = false,
    val flashAvailable: Boolean = false,
    val rawPreviewSize: Dimensions? = null,
    val maxDigitalZoom: Float? = null,
    val stabilizationModes: Set<VideoStabilizationMode> = setOf(VideoStabilizationMode.OFF),
) {
    // A preview budget only. Every candidate must come from the stream configuration map.
    val preview = sizes.filter { it.width > 0 && it.height > 0 }.distinct().sortedWith(
        compareBy<Dimensions> { it.area > PREVIEW_PIXEL_BUDGET }
            .thenBy { size -> activeArray?.let { abs(size.aspect - it.aspect) } ?: 0.0 }
            .thenBy { if (it.area > PREVIEW_PIXEL_BUDGET) it.area else -it.area }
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
