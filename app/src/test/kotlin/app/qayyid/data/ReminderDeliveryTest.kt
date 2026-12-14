package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three ways a reminder can fail to be delivered, kept apart.
 *
 * The trap this pins: reading the channel's importance with a default of NONE turns "no channel yet" into "muted". The channel is created on
 * the reminder's first run (Reminders.runMode), so on a fresh install - and on any install where the reminder has not fired yet - there is no
 * channel, and a merchant who has done nothing wrong must not be told his notifications are blocked.
 */
class ReminderDeliveryTest {
    private fun status(app: Boolean, importance: Int?) = object : NotificationStatus {
        override fun appNotificationsEnabled() = app
        override fun channelImportance() = importance
    }

    @Test fun aFreshInstallWithNoChannelIsNotBlocked() {
        assertEquals(ReminderDelivery.ALLOWED, reminderDelivery(status(app = true, importance = null)))
    }

    @Test fun aMutedChannelIsNamedAsSuchAndNotAsTheAppSwitch() {
        assertEquals(ReminderDelivery.CHANNEL_MUTED, reminderDelivery(status(app = true, importance = IMPORTANCE_NONE)))
    }

    @Test fun aChannelAtItsNormalImportanceIsAllowed() {
        assertEquals(ReminderDelivery.ALLOWED, reminderDelivery(status(app = true, importance = 3)))
    }

    @Test fun theAppSwitchWinsOverWhateverTheChannelSays() {
        assertEquals(ReminderDelivery.APP_OFF, reminderDelivery(status(app = false, importance = null)))
        assertEquals(
            "notifications off for the app is the app's state, not the channel's",
            ReminderDelivery.APP_OFF,
            reminderDelivery(status(app = false, importance = IMPORTANCE_NONE)),
        )
        assertEquals(ReminderDelivery.APP_OFF, reminderDelivery(status(app = false, importance = 3)))
    }

    @Test fun absenceIsNotMutedAndMutedIsNotAbsence() {
        // The two are read from the same value, so this case exists to keep a default from ever collapsing them again.
        val absent = reminderDelivery(status(app = true, importance = null))
        val muted = reminderDelivery(status(app = true, importance = IMPORTANCE_NONE))
        assertEquals(ReminderDelivery.ALLOWED, absent)
        assertEquals(ReminderDelivery.CHANNEL_MUTED, muted)
        assertTrue("a missing channel and a muted one must not answer the same", absent != muted)
    }
}
