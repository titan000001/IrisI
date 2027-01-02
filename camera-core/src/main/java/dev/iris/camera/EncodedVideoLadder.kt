package dev.iris.camera

internal object EncodedVideoLadder {
    fun candidates(sizes: List<Dimensions>, sensor: Dimensions?): List<VideoResolution> {
        val streams = sizes.distinct().filter {
            it.width % 2 == 0 && it.height % 2 == 0 &&
                (VideoCrop.native(it, sensor) || VideoCrop.wide(it))
        }.sortedByDescending { it.area }
        // Expose every full-sensor-aspect size as Open Gate (e.g. 2560×1920, 1920×1440, 1440×1080, 960×720).
        return streams.map { VideoResolution(it, VideoCrop.native(it, sensor)) }
    }
}
