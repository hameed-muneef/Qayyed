package app.qayyid.domain

import java.math.BigInteger
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Repayment habit of one customer in one currency, estimated on the phone from the ledger. Nothing is stored.
 * Rules and default numbers are the build agent's DRAFT from the badge spec: the numbers are judgment, not owner decisions.
 *
 * Average repayment days (ARD): stored payment_allocation rows say exactly which debt each payment covered, so each stored row
 * is a sample of (payment ENTRY date - debt ENTRY date) weighted by its amount. An allocation row's own createdAt is never used:
 * a payment dated 10 days after the debt took 10 days, no matter when the row was written. Only the unallocated remainder
 * (payments minus their stored rows, debts minus rows pointing at them: an overpayment, a partial allocation, or old data written
 * before rows existed) is still estimated: dated on or before [today], replayed in date order (a debt before a payment on the same
 * day, same-date ties by when the row was written and then by its reference, the write path's order), oldest open debts
 * first. Money paid before a debt exists is held as credit and pays the next debt on that debt's own date (0 days).
 * Reversed entries and voided rows must be removed by the caller. The badge compares the age of the oldest open debt (the same number the Collection row shows) with the usual time.
 */
object RepaymentBadge {
    data class Params(val minCleared: Int = 3, val floorDays: Int = 7, val slightFactor: Double = 1.0, val followFactor: Double = 2.0, val hardCapDays: Int = 90, val graceExtraDays: Int = 3)
    enum class State { NO_HISTORY, COMMITTED, SLIGHT, FOLLOW_UP }
    /**
     * One debt or payment in the replay. [created] and [reference] are the row's own, so a same-day tie is broken the way
     * the read-time spread breaks it ([CollectionReminders.fifoOpen]) instead of by the random id. The defaults keep a
     * caller that only has an id on the old rule.
     */
    class Entry(val id: String, val date: LocalDate, val amountMinor: Long,
                val created: Long = 0L, val reference: String = id)
    /** A stored payment_allocation row, resolved by the caller to its two entries. Only entry dates are ever read. */
    class Alloc(val debtId: String, val paymentId: String, val amountMinor: Long)
    class Habit(val avgDays: Int?, val clearedCount: Int)

    /** The replay's order: date, then when the row was written, then its reference, then its id. */
    private val byDate: Comparator<Entry> =
        compareBy<Entry>({ it.date }, { it.created })
            .thenBy(References.order) { it.reference }
            .thenBy { it.id }

    /** ARD and the number of fully paid debts. [avgDays] is null when nothing was paid. Stored rows win; only the remainder is estimated. */
    fun habit(debts: List<Entry>, payments: List<Entry>, allocations: List<Alloc>, today: LocalDate): Habit {
        val debtById = debts.associateBy { it.id }
        val payById = payments.associateBy { it.id }
        var sumDW = BigInteger.ZERO; var sumW = BigInteger.ZERO
        val debtCovered = HashMap<String, Long>()
        val paySpent = HashMap<String, Long>()
        for (a in allocations) {
            val d = debtById[a.debtId] ?: continue
            val p = payById[a.paymentId] ?: continue
            // Same window as the replay: entries dated after today do not count yet.
            if (a.amountMinor <= 0 || d.date.isAfter(today) || p.date.isAfter(today)) continue
            // Entry dates only, never the row's createdAt (Trap: a manual allocation written late must not backdate or postdate the wait).
            val days = maxOf(0L, p.date.toEpochDay() - d.date.toEpochDay())
            sumDW += BigInteger.valueOf(days).multiply(BigInteger.valueOf(a.amountMinor)); sumW += BigInteger.valueOf(a.amountMinor)
            debtCovered.merge(a.debtId, a.amountMinor, Long::plus)
            paySpent.merge(a.paymentId, a.amountMinor, Long::plus)
        }
        var cleared = 0
        val ds = debts.filter { !it.date.isAfter(today) && it.amountMinor > 0 }.map {
            val left = (it.amountMinor - (debtCovered[it.id] ?: 0L)).coerceAtLeast(0L)
            if (left == 0L) cleared++
            Entry(it.id, it.date, left, it.created, it.reference)
        }.filter { it.amountMinor > 0 }.sortedWith(byDate)
        val ps = payments.filter { !it.date.isAfter(today) && it.amountMinor > 0 }.map {
            Entry(it.id, it.date, (it.amountMinor - (paySpent[it.id] ?: 0L)).coerceAtLeast(0L), it.created, it.reference)
        }.filter { it.amountMinor > 0 }.sortedWith(byDate)
        val open = ArrayDeque<LongArray>() // [dayEpoch, remaining]
        var credit = 0L
        var di = 0; var pi = 0
        while (di < ds.size || pi < ps.size) {
            val takeDebt = di < ds.size && (pi >= ps.size || !ds[di].date.isAfter(ps[pi].date))
            if (takeDebt) {
                val d = ds[di++]; var left = d.amountMinor
                if (credit > 0) { val a = minOf(credit, left); credit -= a; left -= a; sumW += BigInteger.valueOf(a) }
                if (left > 0) open.addLast(longArrayOf(d.date.toEpochDay(), left)) else cleared++
            } else {
                val p = ps[pi++]; var left = p.amountMinor
                while (left > 0 && open.isNotEmpty()) {
                    val head = open.first(); val a = minOf(left, head[1])
                    val days = maxOf(0L, p.date.toEpochDay() - head[0])
                    sumDW += BigInteger.valueOf(days).multiply(BigInteger.valueOf(a)); sumW += BigInteger.valueOf(a)
                    head[1] -= a; left -= a
                    if (head[1] == 0L) { open.removeFirst(); cleared++ }
                }
                credit += left
            }
        }
        if (sumW.signum() == 0) return Habit(null, cleared)
        // round half up: floor((2*sumDW + sumW) / (2*sumW))
        val ard = sumDW.shiftLeft(1).add(sumW).divide(sumW.shiftLeft(1)).toInt()
        return Habit(ard, cleared)
    }

    /**
     * The state, or null when there is no open debt (nothing to compare). [oldestOpenDays] is the Collection row's age.
     * Fewer than minCleared paid debts: NO_HISTORY, even with an old open debt.
     */
    fun state(habit: Habit, oldestOpenDays: Long?, p: Params = Params()): State? {
        if (oldestOpenDays == null) return null
        val avg = habit.avgDays
        if (avg == null || habit.clearedCount < p.minCleared) return State.NO_HISTORY
        val d = maxOf(0L, oldestOpenDays)
        if (d > p.hardCapDays) return State.FOLLOW_UP
        val n = maxOf(avg, p.floorDays).toDouble()
        return when {
            d <= n * p.slightFactor + p.graceExtraDays -> State.COMMITTED
            d <= n * p.followFactor -> State.SLIGHT
            else -> State.FOLLOW_UP
        }
    }

    fun ageDays(oldestOpen: LocalDate, today: LocalDate): Long = maxOf(0L, ChronoUnit.DAYS.between(oldestOpen, today))
}
