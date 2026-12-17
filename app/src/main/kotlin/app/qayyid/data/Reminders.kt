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

/** One source for "today" and the fire time: the phone's local time zone (owner decision). */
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
        // The currencies that HOLD data, not the enabled list. On every book that can exist the two sets are equal: the
        // currency trigger in QayyidDatabase refuses a ledger entry whose currency has no enabled row, and
        // LedgerRepository.disableCurrency refuses to switch off a currency that holds records. So this read and the enabled
        // list the money screens use give the same set today.
        //
        // It is written this way because a reminder is about money owed, and the data is what says which currencies carry
        // it. Do not swap this read for the enabled list without deciding what a reminder covers: that changes which debts
        // a customer is chased for, which is not a tidy-up.
        for (p in snap.partiesOf(Side.RECEIVABLE)) for (c in snap.inUseCurrencies)
            for (o in snap.openDebtsDetailed(p.id, Side.RECEIVABLE, c)) items += CollectionReminders.OpenItem(p.id, Side.RECEIVABLE, c, o.date, o.amountMinor, due = o.due)
        return items
    }

    /** Every account key that has an open debt, the keys the settings holder needs state for. */
    fun accountKeys(snap: Snapshot): List<String> = openItems(snap).map { CollectionReminders.stateKey(it.partyId, it.side, it.currency) }.distinct()

    fun due(snap: Snapshot, state: (String) -> CollectionReminders.ReminderState, today: String, dueAfterDays: Int = CollectionReminders.DEFAULT_DUE_AFTER_DAYS, at: LocalTime = LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL)): List<Due> {
        val items = openItems(snap)
        val states = items.map { CollectionReminders.stateKey(it.partyId, it.side, it.currency) }.distinct().associateWith(state)
        val date = runCatching { LocalDate.parse(today) }.getOrNull()
        return CollectionReminders.assessAll(items.filter { runCatching { java.time.LocalDate.parse(it.date) }.isSuccess }, states, today, dueAfterDays)
            .filter { it.due }
            // A per-customer day and time: an account only fires on its chosen weekday and at its chosen time, so
            // the app can run several times a day and each account still hears from it once.
            .filter { a -> date == null || CollectionReminders.isScheduledFor(states[CollectionReminders.stateKey(a.partyId, a.side, a.currency)] ?: CollectionReminders.ReminderState(), date, at) }
            .map { a -> Due(a.partyId, snap.party(a.partyId)?.name ?: "", a.currency, CollectionReminders.stateKey(a.partyId, a.side, a.currency)) }
    }
}

object Reminders {
    const val CHANNEL = "collection"

    /**
     * One notification slot per mode, so one mode's reminder never replaces the other's, from the one allocator so it cannot land on
     * another feature's id. [NOTIF_ID] stays as the business book's slot: cases and the reminder itself read it by name.
     */
    const val NOTIF_ID = 4201

    fun notifId(mode: Mode): Int = NotificationIds.of(NotificationIds.Feature.COLLECTION_REMINDER, mode)

    /**
     * The body of the reminder: who is due, under the book's own label. The business book's label names the customer's
     * side of the debt («باقي الدين عنده»); the personal book's party is neither a customer nor a supplier, so it names
     * the direction with the owner's pair instead. A pure function, so a test reads exactly what the notification says.
     */
    fun notificationBody(names: List<String>, personal: Boolean): String =
        (if (personal) app.qayyid.P.partyDebtor else S.remainingWord(true)) + ": " + names.joinToString("، ")

    /** The modes a background run may act on: they exist on disk. A run never makes a mode. */
    fun modes(app: QayyidApp): List<Mode> = Mode.values().filter { app.modeExists(it) }

    /** Sets the next 09:00 alarm. Inexact on purpose: no exact-alarm permission needed, a few minutes of drift is fine. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val app = ctx.applicationContext as QayyidApp
        val modes = modes(app)
        // One alarm per time of day any account of any mode is set to: the default 09:00 plus each customer's own time, so a
        // customer set to 17:30 hears from the app at 17:30 and not at 09:00. Times come from prefs, no database read.
        val times = modes.flatMap { app.prefsOf(it).reminderTimes() }.ifEmpty { app.prefsOf(Mode.BUSINESS).reminderTimes() }.distinct().sorted()
        val anyOn = modes.any { app.prefsOf(it).remindersOn }
        for (t in times) {
            val at = runCatching { LocalTime.parse(t) }.getOrNull() ?: continue
            val pi = PendingIntent.getBroadcast(ctx, requestCode(at), Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_AT, t), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.cancel(pi)
            if (anyOn) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, LocalClock.nextFireAt(at), pi)
        }
    }

    /** Request code per time of day: the default time keeps the original code 1, others are offset by minute of day. */
    private fun requestCode(at: LocalTime): Int =
        if (at == LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL)) 1 else 100 + at.hour * 60 + at.minute

    const val EXTRA_AT = "at"

    /** Looks at the books and posts one notification if any customer is due. Returns how many customers it named. Blocking. */
    fun runNow(ctx: Context, at: LocalTime = LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL)): Int {
        val app = ctx.applicationContext as QayyidApp
        // Each existing mode on its own switch, state and notification. One mode failing does not stop the other.
        var named = 0
        // A mode that cannot run (its database is missing, or its book will not open) is skipped AND recorded in that mode's own
        // failure log: a mode that keeps failing must tell someone instead of failing silently every morning.
        for (m in modes(app)) named += try {
            runMode(ctx, m, at)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Exception, not Throwable: an Error (OOM, a broken native load) is not turned into a log line, and the catch body itself
            // could throw again while concatenating and writing, which would abort the loop and cost the other mode its run.
            app.prefsOf(m).recordStartupFailure(WriteFailure.startupLine("reminders " + m.key + " skipped", e))
            0
        }
        return named
    }

    /** One mode's run. [mode] is the caller's: the prefs, the store and the notification id all come from it, never from the active mode. */
    fun runMode(ctx: Context, mode: Mode, at: LocalTime): Int {
        val app = ctx.applicationContext as QayyidApp
        val prefs = app.prefsOf(mode)
        if (!prefs.remindersOn) return 0
        val snap = app.store(mode, create = false).snapshot()
        val today = LocalClock.today().toString()
        // The settings holder (master switch + per-account state) is what decides; the rules inside are still CollectionReminders'.
        var settings = prefs.reminderSettings(ReminderPlanner.accountKeys(snap))
        if (!settings.enabled) return 0
        val due = ReminderPlanner.due(snap, settings::state, today, prefs.remindAfterDays, at).filter { settings.active(it.key) }
        if (due.isEmpty()) return 0
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, S.collection, NotificationManager.IMPORTANCE_DEFAULT))
        // Nothing can be shown (notifications off for the app, or the channel muted): do not mark anyone as reminded.
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return 0
        val names = due.map { it.name }.distinct()
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Names stay off the lock screen: the public version shows only the title (OD-23: private by default).
        val text = notificationBody(names, mode == Mode.PERSONAL)
        // The title names the mode in the public version too: the body names customers and stays private, but the owner must be able to
        // tell a personal reminder from a business one on a lock screen.
        val title = S.reminderTitle(if (mode == Mode.PERSONAL) S.modePersonal else S.modeBusiness)
        val publicVersion = Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).build()
        val n = Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            .setContentIntent(open).setAutoCancel(true).build()
        // The state for every account this run names is built complete before anything is written, and written in one
        // transaction: a run marks all of them or none, so a kill part way through cannot leave the rest to be reminded
        // again the same day. Written only after the notification is actually posted, because a notification the system
        // refuses must mark nobody.
        // The window between the post and the write exists on purpose: a kill inside it costs a duplicate reminder on the
        // next run that day. All-or-none was chosen over marking each account as it is named, so this must not later be
        // "fixed" with a partial mark.
        val nextStates = settings.firedAll(due.map { it.key }, today)
        try { nm.notify(notifId(mode), n) } catch (_: SecurityException) { return 0 } // no notification permission on Android 13+: nothing is marked as sent
        prefs.saveReminderStates(nextStates)
        return names.size
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            val at = intent?.getStringExtra(Reminders.EXTRA_AT)?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.parse(CollectionReminders.FIRE_TIME_LOCAL)
            try { Reminders.runNow(ctx, at) } catch (_: Exception) { } finally {
                // Re-arming is the only call here that talks to the system, and it used to sit in the same statement as the completion: a throw
                // from it skipped pending.finish(), so the broadcast was never finished. The completion runs whatever happens, and the failure is
                // recorded with its own code - an inexact alarm gives no result and no readback, so "the arming call threw" is the whole fact.
                try { Reminders.schedule(ctx) } catch (e: Exception) {
                    runCatching {
                        val app = ctx.applicationContext as? QayyidApp
                        if (app != null) recordRearmFailure(app)
                        WriteTrace.log("reminders rearm failed: " + WriteFailure.codeOf(e))
                    }
                }
                pending.finish()
            }
        }.start()
    }
}

/**
 * The line a failed re-arm leaves, in the ring of the book the phone is on.
 *
 * It used to be filed under BUSINESS unconditionally, so a re-arm failure in a personal book was recorded in the business book's ring - the
 * merchant reads the log of the book he is in and finds either someone else's line or nothing. The ring comes from the saved pointer
 * ([QayyidApp.savedMode]), never from [QayyidApp.mode]: a receiver that only has to file a line must not fall back, note a fallback, or open
 * either book to decide where the line goes.
 */
internal fun recordRearmFailure(app: QayyidApp, at: Long = System.currentTimeMillis()) {
    val line = WriteFailure.startupLine("reminders", WriteFailure.TaskFailed(WriteFailure.TaskFailed.SCHEDULE_THREW), at)
    Prefs(app, app.savedMode()).recordStartupFailure(line)
}

/** Re-arms the alarm after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            try {
                // The phone was off at a reminder time: catch up once for each time already passed today. runNow stays
                // quiet for anyone already reminded today, so running more than one time cannot remind twice.
                val now = LocalDateTime.now(LocalClock.zone).toLocalTime()
                val capp = ctx.applicationContext as QayyidApp
                for (t in Reminders.modes(capp).flatMap { capp.prefsOf(it).reminderTimes() }.distinct().sorted()) {
                    val at = runCatching { LocalTime.parse(t) }.getOrNull() ?: continue
                    if (!now.isBefore(at)) runCatching { Reminders.runNow(ctx, at) }
                }
                // Same catch-up for the nightly automatic backup: one run if the phone was off past its fire time.
                runCatching { ScheduledBackup.catchUp(ctx) }
            } finally { runCatching { Reminders.schedule(ctx) }; runCatching { ScheduledBackup.schedule(ctx) }; pending.finish() }
        }.start()
    }
}
