package dev.iris.camera

/** Confined to the reader handler. Only exact sensor timestamps transfer image ownership.
 * Timeouts use arrival time, since different cameras may have different timestamp origins. */
internal class FramePairing<I : AutoCloseable, R : Any>(
    private val capacity: Int,
    private val timeoutMs: Long,
    private val onPair: (I, R) -> Unit,
    private val onDrop: (String) -> Unit,
    private val resultCapacity: Int = capacity,
    private val dropResult: (R, String) -> Unit = { _, reason -> onDrop(reason) },
    private val disposable: (R) -> Boolean = { false },
) {
    private data class Pending<T>(val value: T, val deadline: Long)
    private val images = linkedMapOf<Long, Pending<I>>()
    private val results = linkedMapOf<Long, Pending<R>>()

    init {
        require(capacity > 0 && resultCapacity > 0 && timeoutMs > 0)
    }

    val deadline: Long?
        get() = listOfNotNull(images.values.minOfOrNull { it.deadline }, results.values.minOfOrNull { it.deadline }).minOrNull()

    fun image(timestamp: Long, image: I, now: Long, waitMs: Long = timeoutMs) {
        expire(now)
        val result = results.remove(timestamp)
        if (result != null) return onPair(image, result.value)
        images.remove(timestamp)?.value?.close()
        if (images.size >= capacity) relievePressure()
        images[timestamp] = Pending(image, now + waitMs)
    }

    fun result(timestamp: Long, result: R, now: Long, waitMs: Long = timeoutMs) {
        expire(now)
        val image = images.remove(timestamp)
        if (image != null) return onPair(image.value, result)
        if (timestamp in results) return dropResult(result, "Duplicate capture result at $timestamp")
        if (results.size >= resultCapacity) {
            val victim = results.entries.firstOrNull { disposable(it.value.value) }?.key
            if (victim == null && disposable(result)) return
            val removed = results.remove(victim ?: results.keys.first())!!
            dropResult(removed.value, "Too many unmatched results")
        }
        results[timestamp] = Pending(result, now + waitMs)
    }

    /** Evict by arrival order. A previously paired image belongs to the writer. */
    fun relievePressure(): Boolean {
        val key = images.keys.firstOrNull() ?: return false
        images.remove(key)?.value?.close()
        return true
    }

    fun expire(now: Long) {
        // Different shutter durations can reverse expiration order.
        images.entries.removeAll { (_, pending) ->
            if (pending.deadline > now) return@removeAll false
            pending.value.close()
            true
        }
        results.entries.removeAll { (key, pending) ->
            if (pending.deadline > now) return@removeAll false
            dropResult(pending.value, "Missing capture image at $key")
            true
        }
    }

    fun clear() {
        images.values.forEach { it.value.close() }
        images.clear()
        results.values.forEach { dropResult(it.value, "Capture closed before image arrived") }
        results.clear()
    }
}
