package app.qayyid.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Whether a reminder could actually be shown right now, as Android reports it - which is a different question from whether the merchant
 * turned reminders on.
 *
 * Three states, and they must not be collapsed: notifications off for the whole app, no channel created yet, and a channel the merchant
 * muted. The middle one is NOT blocked: the channel is created on the first run (Reminders.runMode), so on a fresh install - or any install
 * where the reminder has not fired yet - there is nothing to warn about. Reading the channel's importance with a default of NONE would turn
 * that absence into "muted", which is why the channel is read for null first.
 */
enum class ReminderDelivery {
    /** A reminder posted now would be shown. */
    ALLOWED,

    /** Notifications are off for the app, or the permission was never granted (Android 13+). */
    APP_OFF,

    /** The app may post, but this app's collection channel is muted by the merchant. */
    CHANNEL_MUTED,
}

/** What the screen needs to know, as an interface so the three states can be tested without a device. */
interface NotificationStatus {
    fun appNotificationsEnabled(): Boolean

    /** The collection channel's importance, or null when the channel does not exist yet. */
    fun channelImportance(): Int?
}

/**
 * The three states from [status], in the order that matters: the app-wide switch first, because it makes the channel's state irrelevant.
 * No channel yet answers [ReminderDelivery.ALLOWED] - absence is not muted.
 */
fun reminderDelivery(status: NotificationStatus): ReminderDelivery {
    if (!status.appNotificationsEnabled()) return ReminderDelivery.APP_OFF
    val importance = status.channelImportance() ?: return ReminderDelivery.ALLOWED
    return if (importance == IMPORTANCE_NONE) ReminderDelivery.CHANNEL_MUTED else ReminderDelivery.ALLOWED
}

/** NotificationManager.IMPORTANCE_NONE. Kept as a literal so the rule above can be tested off-device. */
internal const val IMPORTANCE_NONE = 0

/** The device's answer. Reads the channel for null before its importance: a missing channel is not a muted one. */
class AndroidNotificationStatus(private val context: Context) : NotificationStatus {
    private val manager get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

    override fun appNotificationsEnabled(): Boolean {
        // Android 13+ posts are refused without the permission even when the app-wide switch reads as on.
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return manager.areNotificationsEnabled()
    }

    override fun channelImportance(): Int? {
        val channel = if (Build.VERSION.SDK_INT >= 26) manager.getNotificationChannel(Reminders.CHANNEL) else null
        return channel?.importance
    }
}
