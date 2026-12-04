package app.qayyid.ui

import app.qayyid.data.WriteTrace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one place a write's result is applied to the screen.
 *
 * Every write in this app hops to IO or Default to do the blocking part and then writes what the screen shows: a snapshot, a
 * busy flag, a message, or a callback that pops a form and pushes the next screen. A continuation that comes back on a worker
 * leaves the composition waiting for an event that never comes, so the screen keeps its old state and a form stays up with its
 * button disabled. Wrapping that tail here means it runs on the main thread whatever thread the coroutine resumed on, and it is
 * one shape for every site instead of a rule each site has to remember.
 *
 * The block must hold everything that follows the hop: the state writes, the callback, and the clear of any busy flag, because
 * a state write made after it returns runs on whatever thread the coroutine is on again. Nothing blocking belongs inside it.
 *
 * [dispatcher] is a parameter so a JVM test can hand it a dispatcher that is not main and assert where the block ran.
 * Production code never passes it.
 */
suspend fun <T> onMain(
    label: String,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    block: suspend () -> T,
): T = withContext(dispatcher) {
    WriteTrace.log("onMain[" + label + "] applied")
    block()
}

/**
 * [runCatching], except that an [Error] and a [kotlinx.coroutines.CancellationException] are not caught. A hop that fails with an exception becomes a message, which is what the
 * screens showed before; an OutOfMemoryError or a linkage error keeps going, because the failure paths below assume the store
 * is healthy and turning a dead process into "check failed" is worse than the crash it replaced. Cancellation is an
 * Exception (it extends IllegalStateException), so it is rethrown by name: a cancelled hop must stop the launch, not become
 * a failure message.
 */
inline fun <T> attempt(block: () -> T): Result<T> =
    try { Result.success(block()) } catch (e: Throwable) { if (e is Error || e is kotlinx.coroutines.CancellationException) throw e; Result.failure(e) }
