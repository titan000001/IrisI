package dev.iris.camera

/** Confined to the reader handler. A queued write holds an acquired image as well. */
internal class RawCaptureLifecycle(private val capacity: Int) {
    companion object {
        /** Round up to leave five full seconds of headroom. */
        fun timeoutMs(exposureTimeNs: Long): Long {
            val ns = exposureTimeNs.coerceAtLeast(0L)
            return 5_000L + ns / 1_000_000L + if (ns % 1_000_000L == 0L) 0L else 1L
        }
    }

    private var writes = 0
    var stopping = false
        private set
    val drained get() = stopping && writes == 0

    fun beginWrite(imageTime: Long, resultTime: Long?): Boolean {
        if (stopping || imageTime != resultTime || writes >= capacity) return false
        writes++
        return true
    }

    fun finishWrite() {
        check(writes > 0)
        writes--
    }

    fun stop() { stopping = true }
}
