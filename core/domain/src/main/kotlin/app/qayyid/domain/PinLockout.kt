package app.qayyid.domain

/** Where [PinLockout] keeps its state between app starts (the app backs it with SharedPreferences). */
interface LockoutStore {
    var fails: Int
    /** Length of the current wait in ms, 0 when there is none. */
    var waitMs: Long
    /** [PinLockout]'s elapsed-time reading when the wait started, or when it was last re-based after a reboot. */
    var startedAt: Long
    /** The boot the reading above belongs to. */
    var bootId: Long
}

/**
 * PIN wrong-try throttling on a monotonic clock (security review finding 2).
 *
 * The old code stored a wall-clock "locked until" time, so moving the phone's date forward ended the wait at once.
 * Here the wait is counted on [elapsed] (SystemClock.elapsedRealtime in the app), which the user cannot change.
 * elapsedRealtime restarts at every reboot, so the reading is paired with a boot id (the app passes Settings.Global.BOOT_COUNT).
 * When the boot id differs, or the reading went backwards (boot id unavailable), the time before the reboot cannot be known:
 * the wait starts again from its full length. That is the safe side. Rebooting never shortens a wait, and the wall clock is never read.
 *
 * Schedule (unchanged): 5 wrong tries, then a wait of 30 s that doubles with every further wrong try, up to 15 minutes.
 * The wrong-try count is not reset when a wait ends, so the next wrong try waits longer. Only a right PIN resets it.
 */
class PinLockout(
    private val store: LockoutStore,
    private val elapsed: () -> Long,
    private val bootId: () -> Long = { -1L },
) {
    sealed interface Outcome {
        data class Wrong(val triesLeft: Int) : Outcome
        data class Locked(val remainingMs: Long) : Outcome
    }

    /** Milliseconds left to wait, 0 when a try is allowed. */
    fun remainingMs(): Long {
        val wait = store.waitMs
        if (wait <= 0L) return 0L
        val now = elapsed(); val boot = bootId()
        if (boot != store.bootId || now < store.startedAt) { store.startedAt = now; store.bootId = boot } // rebooted: full wait again
        val left = wait - (now - store.startedAt)
        if (left <= 0L) { store.waitMs = 0L; return 0L }
        return minOf(left, wait) // never longer than the wait that was set
    }

    /** Call after a wrong PIN. */
    fun recordWrong(): Outcome {
        val fails = store.fails + 1
        store.fails = fails
        if (fails < FREE_TRIES) return Outcome.Wrong(FREE_TRIES - fails)
        val wait = minOf(BASE_WAIT_MS shl (fails - FREE_TRIES).coerceAtMost(5), MAX_WAIT_MS)
        store.waitMs = wait; store.startedAt = elapsed(); store.bootId = bootId()
        return Outcome.Locked(wait)
    }

    /** Call after the right PIN, or when the PIN is set or removed. */
    fun reset() { store.fails = 0; store.waitMs = 0L; store.startedAt = 0L; store.bootId = 0L }

    /**
     * One-time carry-over from the old wall-clock field, so an update does not end a running wait. Only the remaining
     * time is used (capped at the longest wait), so a wrong date in the old field cannot create a longer wait than the schedule allows.
     */
    fun migrateLegacy(legacyUntilWallMs: Long, nowWallMs: Long) {
        if (legacyUntilWallMs <= 0L || store.waitMs > 0L) return
        val left = (legacyUntilWallMs - nowWallMs).coerceIn(0L, MAX_WAIT_MS)
        if (left > 0L) { store.waitMs = left; store.startedAt = elapsed(); store.bootId = bootId() }
    }

    companion object {
        const val FREE_TRIES = 5
        const val BASE_WAIT_MS = 30_000L
        const val MAX_WAIT_MS = 900_000L
    }
}
