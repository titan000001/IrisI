package dev.iris.camera

/** Keep the output fixed. Only the new sensor's stream and request range may change. */
internal fun LensCapabilities.producers(locked: VideoOption): List<VideoOption> = video.options.filter {
    it.pipeline == locked.pipeline && it.fps == locked.fps && it.profile == locked.profile &&
        it.main10 == locked.main10 && it.hlgInput == locked.hlgInput && it.route.sensorOrientation != null
}.sortedWith(compareBy<VideoOption> { !locked.canZoomTo(it) }
    .thenBy { it.inputSize != locked.inputSize }
    .thenBy { kotlin.math.abs(it.inputSize.aspect - locked.size.aspect) }
    .thenByDescending { it.inputSize.area }).distinctBy { it.route }

internal fun VideoOption.canZoomTo(next: VideoOption) = pipeline == VideoPipelineMode.CLEAN_GPU &&
    route is LensRoute.LogicalZoomRatio && next.route is LensRoute.LogicalZoomRatio &&
    route.cameraId == next.route.cameraId && inputSize == next.inputSize &&
    route.sensorOrientation == next.route.sensorOrientation

internal fun CameraTelemetry.confirms(lens: LensCapabilities, route: LensRoute) = when (route) {
    is LensRoute.DirectOpen -> openedId == route.cameraId
    is LensRoute.LogicalPhysicalSurface -> outputPhysicalId == route.physicalId || activePhysicalId == route.physicalId
    is LensRoute.LogicalZoomRatio -> activePhysicalId != null && activePhysicalId == lens.physicalId
}

internal fun LensCapabilities.forVideo(option: VideoOption, map: LensCapabilityMap): LensCapabilities {
    val routed = forRoute(option.route, map)
    return routed.copy(manual = routed.manual.copy(exposureTimeRangeNs = routed.exposureTimeRangeNs?.let {
        (it.first..minOf(it.last, 1_000_000_000L / option.fps)).takeUnless { range -> range.isEmpty() }
    }))
}
