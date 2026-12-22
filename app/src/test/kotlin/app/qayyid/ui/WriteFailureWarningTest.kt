package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A refused write is said on Home after the fact, and an unreadable file is not.
 *
 * [app.qayyid.data.Prefs.writeFailures] was written from every refusal path and read by nothing: the merchant saw the refusal once
 * at the moment and never again, so a book that had stopped saving looked exactly like one that had not (main's instruction,
 * 22 Dec 2026). The rule is held here, in the build job, two minutes after a push.
 */
class WriteFailureWarningTest {

    @Test fun aRefusedWriteIsSaidAndNamesTheOperation() {
        val line = "cashbook.add 1766400000000 IOException ENOSPC"
        assertEquals(S.homeWriteRefused("cashbook.add"), writeFailureWarning(listOf(line)))
    }

    @Test fun nothingRefusedSaysNothing() {
        assertNull(writeFailureWarning(emptyList()))
        assertNull(writeFailureWarning(listOf("", "   ")))
    }

    @Test fun theNewestRefusalIsTheOneSaid() {
        val newest = "budget.save 1766400200000 IOException ENOSPC"
        val older = "cashbook.add 1766400000000 IOException ENOSPC"
        assertEquals(S.homeWriteRefused("budget.save"), writeFailureWarning(listOf(newest, older)))
    }

    /** The read notice and the write notice are different sentences: one says a file could not be read, the other that a write was refused. */
    @Test fun theWriteNoticeIsNotTheReadNotice() {
        val said = writeFailureWarning(listOf("budget.save 1766400200000 IOException ENOSPC"))
        assertEquals(false, said == S.homeStartupReadBudgets)
    }
}
