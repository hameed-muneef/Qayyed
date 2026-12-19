package app.qayyid.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A budget write refuses when the file cannot be read, and the refusal is proved rather than read in the source.
 *
 * The screen's add and edit go through [budgetWrite]; delete does not, because it answers a toast rather than a dialog and computes the
 * same three outcomes in MainActivity. So this covers the helper, not the call sites and not delete - the device cases in BudgetsWalkTest
 * cover those, and neither case stands in for the other. This is the case that would fail on the code before 19 Dec 2026: that code called
 * the store's save directly, so an unreadable file was replaced by whatever list the screen was holding.
 */
class BudgetWriteGuardTest {
    @Test fun anUnreadableFileIsNotWritten() {
        var saved = false
        val outcome = budgetWrite(readable = { false }, save = { saved = true; true })
        assertTrue("a file that could not be read was not reported as unreadable: " + outcome, outcome == BUDGET_UNREADABLE)
        assertFalse("the write ran over a file that could not be read", saved)
    }

    @Test fun aReadableFileIsWrittenAndTheAnswerIsTheWritesOwn() {
        var saves = 0
        assertTrue("a readable file with a good write was not reported as saved", budgetWrite(readable = { true }, save = { saves++; true }) == BUDGET_SAVED)
        assertTrue("a failed write was not reported as a failed write", budgetWrite(readable = { true }, save = { saves++; false }) == BUDGET_WRITE_FAILED)
        assertTrue("the save did not run once per readable write, it ran " + saves + " times", saves == 2)
    }
}
