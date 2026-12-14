package dev.iris.camera

internal object EncodedVideoLadder {
    fun candidates(sizes: List<Dimensions>, sensor: Dimensions?): List<VideoResolution> {
        val streams = sizes.distinct().filter {
            it.width % 2 == 0 && it.height % 2 == 0 &&
                (VideoCrop.native(it, sensor) || VideoCrop.wide(it))
        }.sortedByDescending { it.area }
        val gate = streams.firstOrNull { VideoCrop.native(it, sensor) }
        return streams.map { VideoResolution(it, it == gate) }
    }
}
