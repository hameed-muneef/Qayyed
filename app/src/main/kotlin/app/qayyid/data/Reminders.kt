package app.qayyid.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.Notification
import app.qayyid.MainActivity
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.Side
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** One source for "today" and the fire time: the phone's local time zone (decision relayed with the reminders module). */
object LocalClock {
    val zone: ZoneId get() = ZoneId.systemDefault()
    fun today(): LocalDate = LocalDate.now(zone)
    /** Epoch millis of the next 09:00 local time strictly after [now]. */
    fun nextFire(now: LocalDateTime = LocalDateTime.now(zone)): Long = nextFireAt(LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL), now)

    /** Epoch millis of the next [at] local time strictly after [now]. */
    fun nextFireAt(at: LocalTime, now: LocalDateTime = LocalDateTime.now(zone)): Long {
        var t = now.toLocalDate().atTime(at)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.atZone(zone).toInstant().toEpochMilli()
    }
}

/** Decides which customers get a reminder today. Pure over a snapshot, so it can be tested without notifications. */
object ReminderPlanner {
    class Due(val partyId: String, val name: String, val currency: String, val key: String)

    private fun openItems(snap: Snapshot): List<CollectionReminders.OpenItem> {
        val items = ArrayList<CollectionReminders.OpenItem>()
        for (p in snap.partiesOf(Side.RECEIVABLE)) for (c in snap.currencies)
            for ((d, amt) in snap.openDebts(p.id, Side.RECEIVABLE, c)) items += CollectionReminders.OpenItem(p.id, Side.RECEIVABLE, c, d, amt)
        return items
    }

    /** Every account key that has an open debt, the keys the settings holder needs state for. */
    fun accountKeys(snap: Snapshot): List<String> = openItems(snap).map { CollectionReminders.stateKey(it.partyId, it.side, it.currency) }.distinct()

    fun due(snap: Snapshot, state: (String) -> CollectionReminders.ReminderState, today: String, dueAfterDays: Int = CollectionReminders.DEFAULT_DUE_AFTER_DAYS): List<Due> {
        val items = openItems(snap)
        val states = items.map { CollectionReminders.stateKey(it.partyId, it.side, it.currency) }.distinct().associateWith(state)
        return CollectionReminders.assessAll(items.filter { runCatching { java.time.LocalDate.parse(it.date) }.isSuccess }, states, today, dueAfterDays)
            .filter { it.due }
            .map { a -> Due(a.partyId, snap.party(a.partyId)?.name ?: "", a.currency, CollectionReminders.stateKey(a.partyId, a.side, a.currency)) }
    }
}

object Reminders {
    const val CHANNEL = "collection"
    const val NOTIF_ID = 4101

    /** Sets the next 09:00 alarm. Inexact on purpose: no exact-alarm permission needed, a few minutes of drift is fine. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if ((ctx.applicationContext as QayyidApp).prefs.remindersOn) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, LocalClock.nextFire(), pi)
    }

    /** Looks at the books and posts one notification if any customer is due. Returns how many customers it named. Blocking. */
    fun runNow(ctx: Context): Int {
        val app = ctx.applicationContext as QayyidApp
        if (!app.prefs.remindersOn) return 0
        val snap = app.store().snapshot()
        val today = LocalClock.today().toString()
        // The settings holder (master switch + per-account state) is what decides; the rules inside are still CollectionReminders'.
        var settings = app.prefs.reminderSettings(ReminderPlanner.accountKeys(snap))
        if (!settings.enabled) return 0
        val due = ReminderPlanner.due(snap, settings::state, today, app.prefs.remindAfterDays).filter { settings.active(it.key) }
        if (due.isEmpty()) return 0
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, S.collection, NotificationManager.IMPORTANCE_DEFAULT))
        // Nothing can be shown (notifications off for the app, or the channel muted): do not mark anyone as reminded.
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return 0
        val names = due.map { it.name }.distinct()
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Names stay off the lock screen: the public version shows only the title (OD-23: private by default).
        val text = S.remainingWord(true) + ": " + names.joinToString("، ")
        val publicVersion = Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(S.collection).build()
        val n = Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(S.collection).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            .setContentIntent(open).setAutoCancel(true).build()
        try { nm.notify(NOTIF_ID, n) } catch (_: SecurityException) { return 0 } // no notification permission on Android 13+: nothing is marked as sent
        due.forEach { settings = settings.withFired(it.key, today); app.prefs.saveReminderState(it.key, settings.state(it.key)) }
        return names.size
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            try { Reminders.runNow(ctx) } catch (_: Exception) { } finally { Reminders.schedule(ctx); pending.finish() }
        }.start()
    }
}

/** Re-arms the alarm after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            try {
                // The phone was off at 09:00: catch up once today. runNow stays quiet for anyone already reminded today.
                if (!LocalDateTime.now(LocalClock.zone).toLocalTime().isBefore(LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL))) runCatching { Reminders.runNow(ctx) }
                // Same catch-up for the nightly automatic backup: one run if the phone was off past its fire time.
                runCatching { ScheduledBackup.catchUp(ctx) }
            } finally { runCatching { Reminders.schedule(ctx) }; runCatching { ScheduledBackup.schedule(ctx) }; pending.finish() }
        }.start()
    }
}
