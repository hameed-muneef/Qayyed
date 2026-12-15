package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The cashbook a committed restore hands over, when applying it fails.
 *
 * Source concern, not an observed partial restore: the ledger restore has already committed by the time the cashbook is handed over, so an apply
 * that fails leaves a restored book running without its cash book until a later start retries. The file is never deleted on that path, and the
 * failure used to be a bare false with no cause - which is what these cases pin.
 */
class CashbookHandOverFailureTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun book(): Pair<StagedCashbook, File> {
        val staged = File(tmp.root, "staged.json")
        val pending = File(tmp.root, "pending.json")
        return StagedCashbook(staged = staged, pending = pending, keptGet = { false }, keptSet = { }) to pending
    }

    @Test
    fun anApplyThatThrowsKeepsTheFileAndTheCause() {
        val (cashbook, pending) = book()
        pending.writeText("{\"entries\":[]}")
        val boom = IllegalStateException("apply refused")

        val ok = cashbook.applyPending(read = { "payload" }, apply = { throw boom })

        assertFalse("the hand-over reports that it did not apply", ok)
        assertTrue("the file is kept for the next start", pending.exists())
        assertEquals("the file is untouched", "{\"entries\":[]}", pending.readText())
        assertNotNull("and the reason is kept for the log", cashbook.applyFailure)
        assertEquals(boom, cashbook.applyFailure)
    }

    @Test
    fun theNextStartAppliesItAndClearsThePendingFile() {
        val (cashbook, pending) = book()
        pending.writeText("{\"entries\":[]}")
        cashbook.applyPending(read = { "payload" }, apply = { throw IllegalStateException("first attempt") })

        var applied = 0
        val ok = cashbook.applyPending(read = { "payload" }, apply = { applied++ })

        assertTrue("the retry applies it", ok)
        assertEquals(1, applied)
        assertFalse("and the pending file is gone", pending.exists())
    }

    @Test
    fun aFileThatWasAlreadyAppliedIsNotAppliedTwice() {
        val (cashbook, pending) = book()
        pending.writeText("{}")
        var applied = 0
        cashbook.applyPending(read = { "payload" }, apply = { applied++ })
        cashbook.applyPending(read = { "payload" }, apply = { applied++ })
        assertEquals(1, applied)
    }

    @Test
    fun aReadFailureIsNotAnApplyFailure() {
        // An unreadable file is a different fact: it will not open on a retry either, so it is not reported as an apply that failed.
        val (cashbook, pending) = book()
        pending.writeText("{}")
        val ok = cashbook.applyPending(read = { throw java.io.IOException("cannot open") }, apply = { })
        assertTrue("an unreadable file does not block the cashbook", ok)
        assertNull("and it is not recorded as an apply failure", cashbook.applyFailure)
    }
}
