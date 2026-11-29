package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PinLockoutTest {
    private class Mem : LockoutStore {
        override var fails = 0; override var waitMs = 0L; override var startedAt = 0L; override var bootId = 0L
    }
    private var elapsed = 1_000_000L
    private var boot = 7L
    private var store = Mem()
    private fun lock() = PinLockout(store, { elapsed }, { boot })
    private fun failTimes(lo: PinLockout, n: Int): PinLockout.Outcome { var o: PinLockout.Outcome = PinLockout.Outcome.Wrong(0); repeat(n) { o = lo.recordWrong() }; return o }

    @Test fun firstFourWrongTriesOnlyCountDown() {
        val lo = lock()
        assertEquals(PinLockout.Outcome.Wrong(4), lo.recordWrong())
        assertEquals(PinLockout.Outcome.Wrong(3), lo.recordWrong())
        assertEquals(PinLockout.Outcome.Wrong(2), lo.recordWrong())
        assertEquals(PinLockout.Outcome.Wrong(1), lo.recordWrong())
        assertEquals(0L, lo.remainingMs())
    }

    @Test fun fifthWrongTryLocksFor30Seconds() {
        val lo = lock()
        assertEquals(PinLockout.Outcome.Locked(30_000L), failTimes(lo, 5))
        assertEquals(30_000L, lo.remainingMs())
    }

    @Test fun waitCountsDownOnTheMonotonicClockAndEnds() {
        val lo = lock(); failTimes(lo, 5)
        elapsed += 10_000; assertEquals(20_000L, lo.remainingMs())
        elapsed += 19_999; assertEquals(1L, lo.remainingMs())
        elapsed += 1; assertEquals(0L, lo.remainingMs())
        assertEquals(0L, store.waitMs)
    }

    @Test fun waitDoublesWithEveryFurtherWrongTryUpToFifteenMinutes() {
        val lo = lock(); failTimes(lo, 5)
        val seen = mutableListOf<Long>()
        repeat(7) { elapsed += 2_000_000; seen += (lo.recordWrong() as PinLockout.Outcome.Locked).remainingMs }
        assertEquals(listOf(60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 900_000L, 900_000L), seen)
    }

    @Test fun aFurtherWrongTryAfterTheWaitStillCountsFromTheOldFailCount() {
        val lo = lock(); failTimes(lo, 5)
        elapsed += 30_000; assertEquals(0L, lo.remainingMs())
        assertEquals(PinLockout.Outcome.Locked(60_000L), lo.recordWrong())
    }

    @Test fun theRightPinResetsEverything() {
        val lo = lock(); failTimes(lo, 6)
        lo.reset()
        assertEquals(0L, lo.remainingMs()); assertEquals(0, store.fails)
        assertEquals(PinLockout.Outcome.Wrong(4), lo.recordWrong())
    }

    @Test fun thereIsNoWallClockInputSoChangingTheDateCannotShortenTheWait() {
        // The class has no wall-clock parameter at all. This pins the behaviour: only the monotonic reading moves the wait.
        val lo = lock(); failTimes(lo, 5)
        assertEquals(30_000L, lo.remainingMs())
        assertEquals(30_000L, lo.remainingMs()) // asking again, with nothing elapsed, changes nothing
    }

    @Test fun rebootRestartsTheFullWaitInsteadOfShorteningIt() {
        var lo = lock(); failTimes(lo, 7) // 2 min wait (5th: 30s, 6th: 60s, 7th: 120s)
        assertEquals(120_000L, lo.remainingMs())
        elapsed += 100_000
        assertEquals(20_000L, lo.remainingMs())
        boot = 8L; elapsed = 5_000L // reboot: the clock restarts at a small number
        lo = lock()
        assertEquals(120_000L, lo.remainingMs()) // full wait again, not 20 s, not 0
        elapsed += 50_000; assertEquals(70_000L, lo.remainingMs())
    }

    @Test fun rebootIsCaughtEvenIfTheNewReadingIsAlreadyPastTheOldOne() {
        val lo = lock(); failTimes(lo, 5) // started at 1_000_000 on boot 7
        boot = 8L; elapsed = 3_000_000L // a new boot, up for longer than the old reading
        assertEquals(30_000L, lo.remainingMs()) // not "expired"
    }

    @Test fun clockReadingGoingBackwardsWithoutABootIdAlsoRestartsTheWait() {
        boot = -1L
        val lo = lock(); failTimes(lo, 5)
        elapsed = 100L // reboot, and the boot id is not available
        assertEquals(30_000L, lo.remainingMs())
        elapsed += 10_000; assertEquals(20_000L, lo.remainingMs())
    }

    @Test fun remainingIsNeverLongerThanTheWaitThatWasSet() {
        val lo = lock(); failTimes(lo, 5)
        store.startedAt = elapsed + 500_000 // a tampered or damaged start time in the future
        boot = store.bootId
        assertTrue(lo.remainingMs() <= 30_000L)
    }

    @Test fun stateSurvivesANewInstanceOverTheSameStore() {
        failTimes(lock(), 5)
        elapsed += 5_000
        assertEquals(25_000L, lock().remainingMs())
        assertEquals(PinLockout.Outcome.Locked(60_000L), run { elapsed += 25_000; lock().recordWrong() })
    }

    @Test fun legacyWallClockWaitIsCarriedOverOnceAndCappedAtTheLongestWait() {
        val lo = lock()
        lo.migrateLegacy(legacyUntilWallMs = 1_000_000L + 40_000L, nowWallMs = 1_000_000L)
        assertEquals(40_000L, lo.remainingMs())
        // already migrated: a second call does not restart it
        elapsed += 10_000; lo.migrateLegacy(9_999_999_999L, 1L); assertEquals(30_000L, lo.remainingMs())
        // a field set far in the future (date was moved) is capped at 15 minutes
        store = Mem(); val lo2 = lock()
        lo2.migrateLegacy(9_999_999_999L, 1_000L); assertEquals(900_000L, lo2.remainingMs())
        // an old wait that has already ended gives nothing
        store = Mem(); val lo3 = lock()
        lo3.migrateLegacy(500L, 1_000L); assertEquals(0L, lo3.remainingMs())
    }
}
