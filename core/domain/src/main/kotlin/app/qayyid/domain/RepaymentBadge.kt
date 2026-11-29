package app.qayyid.domain

import java.math.BigInteger
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Repayment habit of one customer in one currency, estimated on the phone from the ledger. Nothing is stored.
 * Rules and default numbers are the build agent's DRAFT from the badge spec: the numbers are judgment, not owner decisions.
 *
 * Average repayment days (ARD): debts and payments dated on or before [today] are replayed in date order (a debt before a payment on the same day).
 * Each payment pays the oldest open debts first; every paid piece is a sample of (payment date - debt date) weighted by its amount.
 * Money paid before a debt exists is held as credit and pays the next debt on that debt's own date (0 days).
 * Reversed entries must be removed by the caller. The badge compares the age of the oldest open debt (the same number the Collection row shows) with the usual time.
 */
object RepaymentBadge {
    data class Params(val minCleared: Int = 3, val floorDays: Int = 7, val slightFactor: Double = 1.0, val followFactor: Double = 2.0, val hardCapDays: Int = 90, val graceExtraDays: Int = 3)
    enum class State { NO_HISTORY, COMMITTED, SLIGHT, FOLLOW_UP }
    class Entry(val date: LocalDate, val amountMinor: Long)
    class Habit(val avgDays: Int?, val clearedCount: Int)

    /** ARD and the number of fully paid debts. [avgDays] is null when nothing was paid. */
    fun habit(debts: List<Entry>, payments: List<Entry>, today: LocalDate): Habit {
        val ds = debts.filter { !it.date.isAfter(today) && it.amountMinor > 0 }.sortedWith(compareBy<Entry> { it.date }.thenBy { it.amountMinor })
        val ps = payments.filter { !it.date.isAfter(today) && it.amountMinor > 0 }.sortedWith(compareBy<Entry> { it.date }.thenBy { it.amountMinor })
        val open = ArrayDeque<LongArray>() // [dayEpoch, remaining]
        var credit = 0L
        var sumDW = BigInteger.ZERO; var sumW = BigInteger.ZERO; var cleared = 0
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
