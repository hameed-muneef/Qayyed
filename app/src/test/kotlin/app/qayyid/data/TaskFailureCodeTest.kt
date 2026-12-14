package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two failures the app states itself, and the rule they live under: a line that goes into the unencrypted buffer carries a kind, a class
 * and a code, never a message. Both of these used to be written as a sentence with the failing detail pasted in.
 */
class TaskFailureCodeTest {
    @Test
    fun anArmingCallThatThrewHasItsOwnStableCode() {
        val t = WriteFailure.TaskFailed(WriteFailure.TaskFailed.SCHEDULE_THREW)
        assertEquals("task:schedule_threw", WriteFailure.codeOf(t))
        assertEquals(WriteFailureKind.OTHER, WriteFailure.kindOf(t))
        assertTrue(WriteFailure.logLine(t, 1_000L).contains("TaskFailed task:schedule_threw"))
    }

    @Test
    fun thereIsNoCodeForABookThatWasNotOpened() {
        // Deliberately absent: that line keeps the real exception and its class, which say more than a composed code would. A code nothing
        // emits is dead vocabulary, and this one was deleted rather than wired at the cost of the exception.
        val codes = WriteFailure.TaskFailed::class.java.declaredFields.map { it.name }
        assertFalse("no book-not-opened code survives", codes.any { it.contains("BOOK_NOT_OPENED") })
    }

    @Test
    fun theStartupLineNamesTheTaskAndCarriesNoMessage() {
        val line = WriteFailure.startupLine("reminders", WriteFailure.TaskFailed(WriteFailure.TaskFailed.SCHEDULE_THREW), 1_000L)
        assertTrue("the task is named", line.startsWith("reminders OTHER 1000 TaskFailed task:schedule_threw"))
        assertFalse("and no exception message is in it", line.contains("Exception:") || line.contains("alarm"))
    }
}
