package app.qayyid

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.data.Mode
import app.qayyid.data.recordRearmFailure
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A failed reminder re-arm is filed in the ring of the book the phone is on.
 *
 * It was filed under BUSINESS unconditionally, so a re-arm failure that happened while the merchant was in the personal book was recorded in
 * the business book's ring: he opens the log of the book he is in and finds nothing, and the other book carries a line about an alarm that
 * belongs to neither book in particular. That is the wrong-book shape the restore refusal had, in the one place nobody had looked.
 *
 * What it drives: recordRearmFailure (Reminders.kt), which is the whole of what the receiver does with the failure - build the line from the
 * closed-set code and write it to the ring of the saved book. What it does not drive: ReminderReceiver.onReceive itself, because its catch
 * needs Reminders.schedule to throw, and the throw is the platform's; the call site is one line that this function's signature keeps honest.
 */
@RunWith(AndroidJUnit4::class)
class RearmFailureRingInstrumentedTest {
    private val app: QayyidApp = ApplicationProvider.getApplicationContext()
    private var wasOn: Mode = Mode.BUSINESS

    @Before fun setUp() { wasOn = app.savedMode() }

    /** The pointer is the phone's state, not this case's: put it back, whatever the case did. */
    @After fun tearDown() { app.writeModePref(wasOn) }

    @Test fun aRearmFailureInThePersonalBookLandsInThePersonalRing() {
        app.writeModePref(Mode.PERSONAL)
        assertEquals("the saved pointer is what decides the ring", Mode.PERSONAL, app.savedMode())
        val businessBefore = app.prefsOf(Mode.BUSINESS).startupFailures
        val personalBefore = app.prefsOf(Mode.PERSONAL).startupFailures

        recordRearmFailure(app, 1_767_000_000_000L)

        val personal = app.prefsOf(Mode.PERSONAL).startupFailures
        assertEquals("one re-arm failure, one new line in the personal ring: " + personal, personalBefore.size + 1, personal.size)
        assertTrue("and it is this failure, named by its own code: " + personal.first(), personal.first().contains("task:schedule_threw"))
        assertTrue("under the task it belongs to: " + personal.first(), personal.first().startsWith("reminders "))
        assertEquals("the business ring is not where a personal book's failure goes: " + app.prefsOf(Mode.BUSINESS).startupFailures,
            businessBefore, app.prefsOf(Mode.BUSINESS).startupFailures)
    }
}
