package app.qayyid.data

import app.qayyid.database.RestoreFailedException
import app.qayyid.database.RestoreRefusal
import app.qayyid.database.SwapIncompleteException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two different restore refusals must be two different lines in the ring.
 *
 * The closed RestoreRefusal set and the category-based sentences were wired, and the line that reaches the diagnostics collapsed every reader
 * refusal into "other": codeOf did not know RestoreFailedException, so two refusals that the reader tells apart were indistinguishable in the
 * field. These cases read the line the screen actually builds (WriteFailure.logLine, which BackupScreens.kt hands to recordStartupFailure) for
 * exceptions built the way BackupService builds them.
 *
 * The reason text is deliberately given something that looks like real data in each case, and the cases assert it never reaches the line: the
 * ring is stored unencrypted, and a reason can name a table or a currency.
 */
class RestoreRefusalLineTest {
    private val at = 1_767_000_000_000L

    private fun refusal(refusal: RestoreRefusal, reason: String) =
        RestoreFailedException(reason, null, refusal)

    @Test fun twoDifferentRefusalsWriteTwoDifferentLines() {
        val a = WriteFailure.logLine(refusal(RestoreRefusal.ROW_COUNT_DIFFERS, "row count differs for ledger_entry"), at)
        val b = WriteFailure.logLine(refusal(RestoreRefusal.BALANCES_MISMATCH, "balances mismatch for party p1"), at)
        assertNotEquals("two different refusals must not read the same in the field", a, b)
        assertTrue("the first carries its own code", a.contains(RestoreRefusal.ROW_COUNT_DIFFERS.code))
        assertTrue("the second carries its own code", b.contains(RestoreRefusal.BALANCES_MISMATCH.code))
        assertFalse("and neither is the collapsed code", a.contains("other") || b.contains("other"))
    }

    @Test fun theLineCarriesNoReasonText() {
        val reason = "row 42 of table ledger_entry names Salem and 125000"
        val line = WriteFailure.logLine(refusal(RestoreRefusal.AMOUNT_ABOVE_LIMIT, reason), at)
        assertFalse("no reason text reaches the ring", line.contains("Salem"))
        assertFalse("not the amount either", line.contains("125000"))
        assertFalse("not the table name", line.contains("ledger_entry"))
        assertTrue(line.contains(RestoreRefusal.AMOUNT_ABOVE_LIMIT.code))
    }

    @Test fun aRefusalThatCarriesNoCodeSaysSoRatherThanBorrowingOne() {
        val line = WriteFailure.logLine(RestoreFailedException("something went wrong", null, null), at)
        assertTrue(line.contains("restore_refused:unclassified"))
    }

    @Test fun theTwoSwapShapesAreTwoDifferentLines() {
        val finished = WriteFailure.logLine(SwapIncompleteException("marker left", null, restoreFinished = true), at)
        val notFinished = WriteFailure.logLine(SwapIncompleteException("swap failed", null, restoreFinished = false), at)
        assertNotEquals("the two shapes mean different things on the next start", finished, notFinished)
        assertTrue(finished.contains("swap_incomplete:finished"))
        assertTrue(notFinished.contains("swap_incomplete:not_finished"))
    }

    @Test fun theCodeIsStillStableAndFreeOfTime() {
        val a = WriteFailure.codeOf(refusal(RestoreRefusal.AUDIT_CHAIN_BROKEN, "x"))
        val b = WriteFailure.codeOf(refusal(RestoreRefusal.AUDIT_CHAIN_BROKEN, "y"))
        assertEquals("the code depends on the refusal, never on the reason", a, b)
    }
}
