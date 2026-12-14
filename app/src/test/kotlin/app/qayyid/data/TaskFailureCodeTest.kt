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
    fun anAlarmSlotRefusalHasItsOwnStableCode() {
        val t = WriteFailure.TaskFailed(WriteFailure.TaskFailed.ALARM_SLOTS)
        assertEquals("task:alarm_slots", WriteFailure.codeOf(t))
        assertEquals(WriteFailureKind.OTHER, WriteFailure.kindOf(t))
        assertTrue(WriteFailure.logLine(t, 1_000L).contains("TaskFailed task:alarm_slots"))
    }

    @Test
    fun aBookThatWasNotOpenedHasItsOwnStableCode() {
        val t = WriteFailure.TaskFailed(WriteFailure.TaskFailed.BOOK_NOT_OPENED)
        assertEquals("task:book_not_opened", WriteFailure.codeOf(t))
        assertEquals(WriteFailureKind.OTHER, WriteFailure.kindOf(t))
    }

    @Test
    fun theStartupLineNamesTheTaskAndCarriesNoMessage() {
        val line = WriteFailure.startupLine("reminders", WriteFailure.TaskFailed(WriteFailure.TaskFailed.ALARM_SLOTS), 1_000L)
        assertTrue("the task is named", line.startsWith("reminders OTHER 1000 TaskFailed task:alarm_slots"))
        assertFalse("and no exception message is in it", line.contains("Exception:") || line.contains("slots:"))
    }
}
