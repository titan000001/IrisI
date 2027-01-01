package dev.iris.camera

import java.util.concurrent.ArrayBlockingQueue
import kotlin.math.abs

/** Single microphone producer, single encoder consumer. Never reuse an unconsumed block. */
internal class PcmBuffer(channels: Int, capacity: Int = 256) {
    class Block(channels: Int) {
        val samples = ShortArray(FRAMES * channels)
        var count = 0
        var readNs = 0L
        var position = 0L
    }

    private val spare = ArrayBlockingQueue<Block>(capacity).apply {
        repeat(capacity) { add(Block(channels)) }
    }
    private val ready = ArrayBlockingQueue<Block>(capacity)
    val queued get() = ready.size

    fun acquire(): Block = spare.take()
    fun publish(block: Block) { ready.add(block) }
    fun peek(): Block? = ready.peek()
    fun release(block: Block) {
        check(ready.remove() === block)
        spare.add(block)
    }

    companion object { const val FRAMES = 1024 }
}

/** Anchor to the time of the actual microphone read, even when the encoder is backlogged. */
internal class PcmClock(private val rate: Int) {
    var firstUs: Long? = null
        private set
    var frames = 0L
        private set
    val nextUs get() = (firstUs ?: 0L) + frames * 1_000_000L / rate

    fun start(readNs: Long, count: Int, hardwareNs: Long?) {
        check(firstUs == null)
        val estimate = readNs - count * 1_000_000_000L / rate
        // Some HALs report positions in the wrong timebase or prior to a counter reset.
        firstUs = (hardwareNs?.takeIf { it > 0 && abs(it - estimate) < 500_000_000L } ?: estimate) / 1000L
    }

    fun advance(count: Int) {
        check(firstUs != null && count > 0)
        frames += count
    }
}
