package dev.iris.render

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CompletionException

class FrameCopyTest {
    @Test fun serializesDeliveryAndReleasesOnOwnerAfterRead() {
        val owner = Thread.currentThread()
        val events = mutableListOf<String>()
        FrameCopy().use { copy ->
            for (i in 1..2) {
                copy.start(i, i * 100L) {
                    assertNotSame(owner, Thread.currentThread())
                    events.add("read$i")
                    i == 1
                }
                assertThrows(IllegalStateException::class.java) { copy.start(3, 1) { true } }
                copy.finish({ assertSame(owner, Thread.currentThread()); events.add("free$it") },
                    { pts, ok -> events.add("$pts:$ok") })
            }
            copy.finish({ fail() }, { _, _ -> fail() })
        }
        assertEquals(listOf("read1", "free1", "100:true", "read2", "free2", "200:false"), events)
    }

    @Test fun failedCopyReleasesExactlyOnceWithoutDelivery() {
        FrameCopy().use { copy ->
            var released = 0
            copy.start(7, 100) { error("sink failed") }
            assertThrows(CompletionException::class.java) {
                copy.finish({ released = it }, { _, _ -> fail() })
            }
            assertEquals(7, released)
            copy.finish({ fail() }, { _, _ -> fail() })
        }
    }
}
