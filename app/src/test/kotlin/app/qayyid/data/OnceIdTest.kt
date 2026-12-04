package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * A box device id is made once. Two readers racing at first use must get the same one, or the box knows this phone by an
 * id it will never send again.
 */
class OnceIdTest {
    @Test fun oneIdIsMadeForEveryoneRacing() {
        val stored = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val made = AtomicInteger(0)
        val threads = 8
        val start = CountDownLatch(1)
        val results = java.util.Collections.synchronizedList(mutableListOf<String>())
        val workers = (1..threads).map {
            Thread {
                start.await()
                results += OnceId.get(
                    read = { stored.get() },
                    save = { v -> stored.compareAndSet(null, v) },
                    generate = { "id-" + made.incrementAndGet() },
                )
            }
        }
        workers.forEach { it.start() }
        start.countDown()
        workers.forEach { it.join() }
        assertEquals("everyone got the same id", 1, results.toSet().size)
        assertEquals("and it was made once", 1, made.get())
        assertEquals(stored.get(), results.first())
    }

    @Test fun anIdAlreadyStoredIsReadAndNeverRegenerated() {
        val made = AtomicInteger(0)
        val id = OnceId.get(read = { "kept" }, save = { error("must not save") }, generate = { "id-" + made.incrementAndGet() })
        assertEquals("kept", id)
        assertEquals(0, made.get())
    }

    @Test fun aBlankStoredValueIsNoId() {
        val made = AtomicInteger(0)
        val id = OnceId.get(read = { "   " }, save = { }, generate = { "id-" + made.incrementAndGet() })
        assertEquals("id-1", id)
        assertTrue(made.get() == 1)
    }
}
