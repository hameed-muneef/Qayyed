package app.qayyid.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Collection reminders by debt age. Pure Kotlin, no Android, no database.
 *
 * Rules from the product docs:
 * - D-27 (OPEN_DECISIONS): no due-date field on debts. Age buckets 0-30, 31-60, 61-90, 91+ days
 *   (owner-confirmed 2026-11-29: day 90 stays in the 61-90 bucket),
 *   estimated by taking payments off the oldest debts first. Reminders are based on debt age.
 *   Optional per-customer reminder interval.
 * - OD-23 (proposal): reminders fire at 09:00 local, overdue reminders weekly.
 * - FR-7 / NFR-1: amounts stay integer minor units and are never mixed across currencies.
 * - Aging is a pure FIFO estimate (owner-confirmed for v1): when the user explicitly allocates a
 *   payment to a specific debt in the ledger, this estimate can diverge from those allocations.
 *   Allocation-aware open items are a post-v1 item.
 * - Reminder wording (D-23, agreed with the owner): customer "باقي الدين عنده" (the owner changed the order of the
 *   supplier "الدين باقي له عندي".
 *
 * Deterministic: the current date is always passed in; nothing reads a wall clock.
 * Dates are canonical ISO strings ("2026-01-01"), the same convention as Ledger. The persistence
 * layer enforces the format; the domain deliberately does not re-validate on every call. The app
 * layer supplies [today] and the [FIRE_TIME_LOCAL] fire time from one local-timezone source.
 */
object CollectionReminders {

    /** Age tiers (D-27). The docs write the top bucket "90+"; read inclusively after 61-90, so 91 days and over. */
    enum class AgeBucket { FRESH, DUE, OVERDUE, SEVERELY_OVERDUE }

    /** One debt that still has an open balance, per (party, side, currency). */
    data class OpenItem(
        val partyId: String,
        val side: Side,
        val currency: String,
        /** Date of the debt entry, ISO "yyyy-MM-dd". */
        val date: String,
        /** Open amount in minor units, always positive. */
        val outstandingMinor: Long,
        /** The debt's own due date, ISO "yyyy-MM-dd", when the merchant set one. A debt with one is late from the day after it. */
        val due: String? = null,
    )

    /** Per (party, side, currency) reminder bookkeeping the app persists between runs. */
    data class ReminderState(
        /** ISO date of the last reminder for this account, or null if never reminded. */
        val lastRemindedAt: String? = null,
        /** Snoozed until this ISO date (inclusive); no reminder fires before it. */
        val snoozedUntil: String? = null,
        /** Dismissed accounts get no reminders at all (schema status CANCELLED). */
        val dismissed: Boolean = false,
        /** Optional per-customer interval in days (D-27); null uses [DEFAULT_INTERVAL_DAYS]. */
        val intervalDays: Int? = null,
        /**
         * Optional per-customer reminder day, ISO day-of-week 1=Monday .. 7=Sunday; null means any day the account is
         * due. The merchant picks it; nothing infers it.
         */
        val dayOfWeek: Int? = null,
        /** Optional per-customer reminder time "HH:mm" (local); null means [FIRE_TIME_LOCAL]. */
        val timeOfDay: String? = null,
    )

    /** What the app should do for one (party, side, currency) account on [today]. */
    data class Assessment(
        val partyId: String,
        val side: Side,
        val currency: String,
        val bucket: AgeBucket?,
        val outstandingMinor: Long,
        /** ISO date of the oldest open debt after FIFO payment allocation, null when nothing is open. */
        val oldestOpenDate: String?,
        /** True when a reminder should fire on [today]. */
        val due: Boolean,
        /** Next ISO date a reminder can fire, at [FIRE_TIME_LOCAL]; [due] implies this is today; null when none applies (dismissed or no balance). */
        val nextReminderDate: String?,
        /** Agreed user-facing wording for the remaining debt on this side (D-23). */
        val remainingWording: String,
    )

    /** OD-23 proposal: reminders fire at 09:00 local. */
    const val FIRE_TIME_LOCAL = "09:00"

    /** OD-23 proposal: overdue reminders weekly. Also used for the DUE tier for one simple rule. */
    const val DEFAULT_INTERVAL_DAYS = 7
    /** An open debt older than this many days is due for a reminder. Same default as the "who to remind" list. */
    const val DEFAULT_DUE_AFTER_DAYS = 30

    /** Age in whole days between two ISO dates; negative when [from] is after [to]. */
    fun ageInDays(from: String, to: String): Long =
        ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to))

    /** Bucket for an age in days (D-27): 0-30, 31-60, 61-90, 91+. */
    fun bucketOf(ageDays: Long): AgeBucket = when {
        ageDays <= 30 -> AgeBucket.FRESH
        ageDays <= 60 -> AgeBucket.DUE
        ageDays <= 90 -> AgeBucket.OVERDUE
        else -> AgeBucket.SEVERELY_OVERDUE
    }

    /**
     * One debt in the FIFO spread. Same-date debts are broken by when the row was written, then by its reference, so the
     * order is the order the debts were written in rather than an order the random id happens to give. The id is last, so
     * two rows with the same reference (two phones, two counters) still have a fixed order. The defaults keep a caller
     * that only has an id on the old rule.
     */
    class FifoDebt(val id: String, val date: String, val amountMinor: Long,
                   val created: Long = 0L, val reference: String = id, val due: String? = null)

    /** The spread's order: date, then when the debt was written, then its reference, then its id. */
    private val byDate: Comparator<FifoDebt> =
        compareBy<FifoDebt>({ it.date }, { it.created })
            .thenBy(References.order) { it.reference }
            .thenBy { it.id }

    /**
     * D-27 aging estimate: [paymentsMinor] is taken off the oldest debts first.
     * The result lists what is still open as (date, amountMinor) pairs, one per debt still open.
     * Same-date debts tie-break by when they were written and then by reference: the same order the write path
     * allocates payments, so a stored allocation and this spread never disagree about which same-date debt a payment
     * covered first.
     */
    /** One debt still open after the spread, with the due date it carries so the reminder can key off it. */
    class FifoOpen(val id: String, val date: String, val amountMinor: Long, val due: String? = null)

    fun fifoOpen(debts: List<FifoDebt>, paymentsMinor: Long): List<Pair<String, Long>> =
        fifoOpenDetailed(debts, paymentsMinor).map { it.date to it.amountMinor }

    fun fifoOpenDetailed(debts: List<FifoDebt>, paymentsMinor: Long): List<FifoOpen> {
        require(paymentsMinor >= 0)
        var remaining = paymentsMinor
        val open = ArrayList<FifoOpen>()
        for (d in debts.sortedWith(byDate)) {
            // A row whose placements already exceed it arrives here as a negative amount. It must count as nothing: a
            // negative left made the pool GROW below (applied is negative, so remaining went up) and covered the next
            // debt with money nobody paid. The write paths refuse to create that state; this keeps the arithmetic honest
            // for rows rebuilt from storage, where a damaged row can still arrive.
            var left = if (d.amountMinor > 0L) d.amountMinor else 0L
            if (remaining > 0) {
                val applied = minOf(remaining, left)
                left -= applied
                remaining -= applied
            }
            if (left > 0) open += FifoOpen(d.id, d.date, left, d.due)
        }
        return open
    }

    /** Agreed wording (D-23): what remains on this side. */
    fun remainingWording(side: Side): String =
        if (side == Side.RECEIVABLE) REMAINING_CUSTOMER else REMAINING_SUPPLIER

    /**
     * Assess one (party, side, currency) account on [today]. Never mixes currencies:
     * [openItems] must all belong to the same account; assess each currency separately.
     */
    fun assess(
        partyId: String,
        side: Side,
        currency: String,
        openItems: List<OpenItem>,
        state: ReminderState,
        today: String,
        dueAfterDays: Int = DEFAULT_DUE_AFTER_DAYS,
    ): Assessment {
        // An item whose date is not a real ISO date (e.g. from a damaged backup) is left out instead of crashing LocalDate.parse.
        val items = openItems.filter { it.outstandingMinor > 0 && IsoDate.isValid(it.date) }
        val wording = remainingWording(side)
        val outstanding = items.sumOf { it.outstandingMinor }
        if (items.isEmpty()) {
            return Assessment(partyId, side, currency, null, 0, null, due = false, nextReminderDate = null, remainingWording = wording)
        }
        if (state.dismissed) {
            val oldest = items.minOf { it.due?.takeIf { d -> IsoDate.isValid(d) } ?: it.date }
            return Assessment(
                partyId, side, currency, bucketOf(ageInDays(oldest, today)), outstanding, oldest,
                due = false, nextReminderDate = null, remainingWording = wording,
            )
        }

        // The day each open debt is measured from: its own due date when the merchant set one, the day it was written when not.
        // The bucket, the badge (Store.repayment) and the late check below all read THIS, so the app never says two ages for one debt.
        fun dueOf(item: OpenItem): LocalDate? = item.due?.takeIf { IsoDate.isValid(it) }?.let(LocalDate::parse)
        fun baseOf(item: OpenItem): LocalDate = dueOf(item) ?: LocalDate.parse(item.date)
        val oldestBase = items.minOf(::baseOf)
        val oldest = oldestBase.format(ISO)
        val bucket = bucketOf(ageInDays(oldest, today))

        // Snooze wins over everything except dismissal. Report the real next fireable date:
        // at snooze expiry the account may still be FRESH or waiting out its interval.
        // A stored date that is not a real ISO date (a damaged preference) counts as no snooze and no earlier reminder, the way an
        // unreadable debt date is left out above, instead of throwing out of LocalDate.parse.
        val snoozedUntil = state.snoozedUntil?.takeIf { IsoDate.isValid(it) }
        if (snoozedUntil != null && today < snoozedUntil) {
            val atWake = assess(partyId, side, currency, items, state.copy(snoozedUntil = null), snoozedUntil, dueAfterDays)
            // Bucket and balance describe the account today; only the fire date comes from the wake assessment.
            return atWake.copy(due = false, bucket = bucket)
        }

        // Two clocks, and the choice is made PER DEBT (owner, 13 Dec 2026): a debt that carries a due date is late from the DAY
        // AFTER that date, with no N-day wait at all, and the age rule does not apply to it; a debt with no due date keeps the age
        // rule the merchant has always had. Per debt, not per account: one dated invoice must not silence the age-based follow-up
        // on the undated invoices beside it, and one old undated invoice must not pull a dated one forward.
        val todayDate = LocalDate.parse(today)
        // One rule, shared with the manual Remind Today tile (CollectionRule): the due date decides when the debt has one, the merchant's
        // age number when it does not. Kept as the only place either surface asks the question.
        fun lateNow(item: OpenItem): Boolean = CollectionRule.isLate(item.date, item.due, todayDate, dueAfterDays)
        // The first day an open debt can be late: the day after its due date, or the day its age passes the merchant's own number.
        fun lateFrom(item: OpenItem): LocalDate = CollectionRule.firstLateDay(item.date, item.due, dueAfterDays)
        if (items.none(::lateNow)) {
            val next = items.minOf(::lateFrom).format(ISO)
            return Assessment(partyId, side, currency, bucket, outstanding, oldest, due = false, nextReminderDate = next, remainingWording = wording)
        }

        // A persisted interval of 0 or less would make every assessment due (reminder spam); clamp to 1.
        val interval = (state.intervalDays ?: DEFAULT_INTERVAL_DAYS).coerceAtLeast(1).toLong()
        val last = state.lastRemindedAt?.takeIf { IsoDate.isValid(it) }
        return if (last == null) {
            Assessment(partyId, side, currency, bucket, outstanding, oldest, due = true, nextReminderDate = today, remainingWording = wording)
        } else {
            val next = LocalDate.parse(last).plusDays(interval).format(ISO)
            val due = today >= next
            // When the cadence was missed, the next fireable date is today, never a past date.
            Assessment(partyId, side, currency, bucket, outstanding, oldest, due = due, nextReminderDate = if (due) today else next, remainingWording = wording)
        }
    }

    /** Assess every account present in [openItems], keyed by (party, side, currency) so currencies never mix. */
    fun assessAll(
        openItems: List<OpenItem>,
        states: Map<String, ReminderState>,
        today: String,
        dueAfterDays: Int = DEFAULT_DUE_AFTER_DAYS,
    ): List<Assessment> =
        openItems
            .groupBy { Triple(it.partyId, it.side, it.currency) }
            .map { (key, items) ->
                val stateKey = "${key.first}|${key.second}|${key.third}"
                assess(key.first, key.second, key.third, items, states[stateKey] ?: ReminderState(), today, dueAfterDays)
            }
            .sortedWith(compareBy({ it.partyId }, { it.side }, { it.currency }))

    /** The time of day an account is reminded at: the merchant's choice when there is one, else [FIRE_TIME_LOCAL]. */
    fun scheduleTime(state: ReminderState): String = state.timeOfDay ?: FIRE_TIME_LOCAL

    /** True when a reminder for this account may fire at [at] on [date]: its chosen day (or any day) and its chosen time. */
    fun isScheduledFor(state: ReminderState, date: java.time.LocalDate, at: java.time.LocalTime): Boolean {
        val day = state.dayOfWeek
        if (day != null && day != date.dayOfWeek.value) return false
        return scheduleTime(state) == "%02d:%02d".format(at.hour, at.minute)
    }

    /**
     * Every time of day the app has to run at, so each account's chosen time actually fires: the default plus every
     * distinct per-account time, sorted. Always contains [FIRE_TIME_LOCAL].
     */
    fun scheduledTimes(states: Collection<ReminderState>): List<String> =
        (states.map { scheduleTime(it) } + FIRE_TIME_LOCAL).distinct().sorted()

    /** State key used by [assessAll]: "partyId|SIDE|currency". */
    fun stateKey(partyId: String, side: Side, currency: String) = "$partyId|$side|$currency"

    /** Snooze [state] until [until] (inclusive ISO date). */
    fun snooze(state: ReminderState, until: String) = state.copy(snoozedUntil = until)

    /** Dismiss reminders for an account (schema status CANCELLED); a new debt does not un-dismiss. */
    fun dismiss(state: ReminderState) = state.copy(dismissed = true, snoozedUntil = null)

    /** Re-enable reminders for a dismissed account. */
    fun resume(state: ReminderState) = state.copy(dismissed = false)

    /** Record that a reminder fired on [date]; clears any snooze. */
    fun recordFired(state: ReminderState, date: String) = state.copy(lastRemindedAt = date, snoozedUntil = null)

    // Agreed wording, verbatim (D-23).
    const val DEBT_CUSTOMER = "دين عنده"
    const val PAYMENT_CUSTOMER = "دفع لي"
    const val DEBT_SUPPLIER = "دين له عندي"
    const val PAYMENT_SUPPLIER = "ما دفعته له"
    const val REMAINING_CUSTOMER = "باقي الدين عنده"
    const val REMAINING_SUPPLIER = "الدين باقي له عندي"

    private val ISO: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
}
