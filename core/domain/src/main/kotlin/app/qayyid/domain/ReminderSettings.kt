package app.qayyid.domain

import java.time.LocalDate

/**
 * State behind the reminders settings screen (SCREEN_SPECS screen 16: a switch, the upcoming list, a custom reminder;
 * D-27: optional per-customer interval). No UI, no Android, no storage, no clock: the screen reads a snapshot from this
 * and hands the result back for saving, and the app layer keeps it (today: Prefs, one key per account).
 *
 * It only owns the switches. Which accounts are due and when they next fire stays in [CollectionReminders]; this holder
 * keeps the per-account state that assessment needs and refuses edits that would make reminders useless or spammy.
 *
 * Account key: [CollectionReminders.stateKey] ("partyId|SIDE|currency"), so a party that is both customer and supplier
 * has one row per side and per currency and they never mix.
 */
data class ReminderSettings(
    /** The master switch. Off means no reminder at all, whatever the per-account state says. */
    val enabled: Boolean = true,
    val states: Map<String, CollectionReminders.ReminderState> = emptyMap(),
) {
    /** Saved state for an account, or the defaults when it was never touched. */
    fun state(key: String): CollectionReminders.ReminderState = states[key] ?: CollectionReminders.ReminderState()

    /** True when a reminder may fire for this account at all: master switch on and the account not dismissed. */
    fun active(key: String): Boolean = enabled && !state(key).dismissed

    /** What the interval field shows: the saved interval, or the default when it was never set. */
    fun effectiveIntervalDays(key: String): Int =
        state(key).intervalDays?.coerceAtLeast(MIN_INTERVAL_DAYS) ?: CollectionReminders.DEFAULT_INTERVAL_DAYS

    // ---- edits: each returns the new settings or the reason the change was refused ----

    sealed interface Change {
        data class Ok(val settings: ReminderSettings) : Change
        data class Rejected(val reason: Reason) : Change
    }

    enum class Reason {
        /** An interval, or a number of snooze days, outside the allowed range. */
        INVALID_INTERVAL,
        /** A date that is not an exact ISO date. */
        INVALID_DATE,
        /** A snooze that ends before today: it would do nothing, so it is a mistake worth showing. */
        SNOOZE_IN_THE_PAST,
        /** A snooze further out than [MAX_SNOOZE_DAYS]: that is a dismissal, not a snooze. */
        SNOOZE_TOO_LONG,
    }

    fun withEnabled(value: Boolean): ReminderSettings = copy(enabled = value)

    /** Set the per-account interval in days; null restores the default cadence. */
    fun withInterval(key: String, days: Int?): Change {
        if (days != null && days !in MIN_INTERVAL_DAYS..MAX_INTERVAL_DAYS) return Change.Rejected(Reason.INVALID_INTERVAL)
        return Change.Ok(update(key) { it.copy(intervalDays = days) })
    }

    /** Snooze this account until [until] (inclusive). */
    fun withSnoozeUntil(key: String, until: String, today: String): Change {
        if (!IsoDate.isValid(until)) return Change.Rejected(Reason.INVALID_DATE)
        if (!IsoDate.isValid(today)) return Change.Rejected(Reason.INVALID_DATE)
        if (until < today) return Change.Rejected(Reason.SNOOZE_IN_THE_PAST)
        val limit = LocalDate.parse(today).plusDays(MAX_SNOOZE_DAYS.toLong()).toString()
        if (until > limit) return Change.Rejected(Reason.SNOOZE_TOO_LONG)
        return Change.Ok(update(key) { CollectionReminders.snooze(it, until) })
    }

    /** Snooze for [days] days from [today]; 1 means "not before tomorrow". */
    fun withSnoozeDays(key: String, days: Int, today: String): Change {
        if (days !in 1..MAX_SNOOZE_DAYS) return Change.Rejected(Reason.INVALID_INTERVAL)
        if (!IsoDate.isValid(today)) return Change.Rejected(Reason.INVALID_DATE)
        return withSnoozeUntil(key, LocalDate.parse(today).plusDays(days.toLong()).toString(), today)
    }

    /** Stop reminding for this account (schema status CANCELLED); a new debt does not bring it back. */
    fun withDismissed(key: String): ReminderSettings = update(key) { CollectionReminders.dismiss(it) }

    /** Undo [withDismissed]. */
    fun withResumed(key: String): ReminderSettings = update(key) { CollectionReminders.resume(it) }

    /** Record that a reminder went out on [date]; clears any snooze. A malformed date changes nothing. */
    fun withFired(key: String, date: String): ReminderSettings =
        if (IsoDate.isValid(date)) update(key) { CollectionReminders.recordFired(it, date) } else this

    /**
     * The state of every account one run just reminded, built complete before anything is written, so a write cannot
     * stop half way and leave some accounts marked and some not. Accounts not in [keys] are not in the result.
     */
    fun firedAll(keys: Collection<String>, date: String): Map<String, CollectionReminders.ReminderState> {
        val next = keys.fold(this) { acc, k -> acc.withFired(k, date) }
        return keys.associateWith { next.state(it) }
    }

    /** The rows the settings screen lists, in the order it was given. */
    fun rows(keys: List<String>): List<Row> = keys.map { Row(it, active(it), effectiveIntervalDays(it), state(it).snoozedUntil, state(it).dismissed) }

    data class Row(val key: String, val active: Boolean, val intervalDays: Int, val snoozedUntil: String?, val dismissed: Boolean)

    // ---- what the screen shows next, from the same rules the notification job uses ----

    /** Accounts with a reminder due on [today], from the open items the app already computed. */
    fun dueKeys(openItems: List<CollectionReminders.OpenItem>, today: String, dueAfterDays: Int = CollectionReminders.DEFAULT_DUE_AFTER_DAYS): List<String> =
        if (!enabled) emptyList() else CollectionReminders.assessAll(openItems, states, today, dueAfterDays).filter { it.due }
            .map { CollectionReminders.stateKey(it.partyId, it.side, it.currency) }

    /** Next date a reminder can fire for one account, or null when none applies (switch off, dismissed, nothing open). */
    fun nextReminderDate(key: String, openItems: List<CollectionReminders.OpenItem>, today: String, dueAfterDays: Int = CollectionReminders.DEFAULT_DUE_AFTER_DAYS): String? {
        if (!enabled) return null
        val account = openItems.filter { CollectionReminders.stateKey(it.partyId, it.side, it.currency) == key }
        if (account.isEmpty()) return null
        val a = CollectionReminders.assess(account.first().partyId, account.first().side, account.first().currency, account, state(key), today, dueAfterDays)
        return a.nextReminderDate
    }

    private fun update(key: String, f: (CollectionReminders.ReminderState) -> CollectionReminders.ReminderState): ReminderSettings =
        copy(states = states + (key to f(state(key))))

    companion object {
        const val MIN_INTERVAL_DAYS = 1
        const val MAX_INTERVAL_DAYS = 365
        const val MAX_SNOOZE_DAYS = 365
    }
}
