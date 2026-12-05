package app.qayyid.ui

import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * [onMain] is the one place a write's result is applied to the screen, so this pins the property every call site relies on:
 * the block runs on the dispatcher it is given, whatever thread the caller came from. It proves the helper. It does not prove
 * that any given screen uses it; the instrumented screens are what prove that, and this test is deliberately the deterministic
 * half of that pair.
 */
class OnMainTest {

    private class NamedDispatcher(private val name: String) : CoroutineDispatcher() {
        private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }
        override fun dispatch(context: CoroutineContext, block: Runnable) { pool.execute(block) }
    }

    @Test
    fun theBlockRunsOnTheGivenDispatcherAndNotOnTheCallersThread() {
        val d = NamedDispatcher("on-main-test")
        var caller = ""
        var seen = ""
        runBlocking {
            caller = Thread.currentThread().name
            seen = onMain("test", dispatcher = d) { Thread.currentThread().name }
        }
        // kotlinx appends " @coroutine#N" to the thread name while the coroutine runs, so the name is a prefix.
        assertTrue("the block ran on " + seen, seen.startsWith("on-main-test"))
        assertNotEquals(caller, seen)
    }

    @Test
    fun theBlockSeesWhatTheHopProduced() {
        val d = NamedDispatcher("on-main-test-value")
        var got = 0
        runBlocking {
            val v = withContext(d) { 41 }
            got = onMain("test", dispatcher = d) { v + 1 }
        }
        assertEquals(42, got)
    }
}
