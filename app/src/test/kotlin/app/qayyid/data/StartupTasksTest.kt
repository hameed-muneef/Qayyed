package app.qayyid.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A startup task that throws is recorded and does not stop the app from opening; a task that finishes records nothing.
 * The three that used to be wrapped in an empty catch are the licence refresh, the reminder schedule and the nightly
 * backup schedule.
 */
class StartupTasksTest {
    @Test fun aTaskThatFinishesRecordsNothing() = runBlocking {
        val recorded = mutableListOf<String>()
        var ran = false
        val ok = StartupTasks.attempt("reminders", { recorded += it }) { ran = true }
        assertTrue(ok)
        assertTrue(ran)
        assertTrue("a success is not a failure", recorded.isEmpty())
    }

    @Test fun aTaskThatThrowsIsRecordedAndDoesNotEscape() = runBlocking {
        val recorded = mutableListOf<String>()
        val ok = StartupTasks.attempt("reminders", { recorded += it }) { throw IllegalStateException("no alarm slots") }
        assertFalse("the caller sees the failure", ok)
        assertEquals(1, recorded.size)
        assertTrue("the record names the task: ${recorded.first()}", recorded.first().startsWith("reminders "))
        // The reason is a stable code, not the exception's sentence: the buffer may not carry a message.
        assertTrue("and keeps the reason as a code: ${recorded.first()}", recorded.first().contains("other"))
    }

    @Test fun oneTaskFailingDoesNotStopTheNext() = runBlocking {
        val recorded = mutableListOf<String>()
        var secondRan = false
        StartupTasks.attempt("license", { recorded += it }) { throw RuntimeException("licence server") }
        StartupTasks.attempt("nightly backup", { recorded += it }) { secondRan = true }
        assertTrue("the book still opens and the next task still runs", secondRan)
        assertEquals(1, recorded.size)
    }
}
