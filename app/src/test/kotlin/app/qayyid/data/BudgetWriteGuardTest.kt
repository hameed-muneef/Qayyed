package app.qayyid.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A budget write refuses when the file cannot be read, and the refusal is proved rather than read in the source.
 *
 * The screen's add, edit and delete all go through [budgetWrite], so this is the case that would fail on the code before 19 Dec 2026: that
 * code called the store's save directly, so an unreadable file was replaced by whatever list the screen was holding.
 */
class BudgetWriteGuardTest {
    @Test fun anUnreadableFileIsNotWritten() {
        var saved = false
        val ok = budgetWrite(readable = { false }, save = { saved = true; true })
        assertFalse("the write reported success over a file that could not be read", ok)
        assertFalse("the write ran over a file that could not be read", saved)
    }

    @Test fun aReadableFileIsWrittenAndTheAnswerIsTheWritesOwn() {
        var saves = 0
        assertTrue("a readable file with a good write was reported as a failure", budgetWrite(readable = { true }, save = { saves++; true }))
        assertFalse("a failed write was reported as a success", budgetWrite(readable = { true }, save = { saves++; false }))
        assertTrue("the save did not run once per readable write, it ran " + saves + " times", saves == 2)
    }
}
