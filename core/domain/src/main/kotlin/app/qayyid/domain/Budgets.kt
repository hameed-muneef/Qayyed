package app.qayyid.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Budgets: what he means to spend on a thing this period, against what the cashbook says he actually spent.
 *
 * Pure: no Android, no file, no clock. The screen reads [progress] with today's date and the cashbook's own category totals, so the
 * budget and the cashbook can never disagree about the same money - the same rule the collection list and the wallet follow.
 *
 * The four product calls this file encodes, each his to overturn (they are assumptions, not decisions):
 * - A budget is per PERIOD, and the period is a property, not "this month" baked in: [Period] is a start and an end, and [monthOf]
 *   is one way to make one. A school term or a season is the same object with different dates.
 * - A budget is per CURRENCY and its lines are all in it. Nothing here converts: a minor unit of one currency is not a minor unit
 *   of another, and the app does not invent rates.
 * - A line maps to a SPENDING CATEGORY, because the "actually spent" side has to come from something the ledger already records.
 * - The responsible person is a name, with an optional party id: "أمينة" on the groceries without her being a customer.
 *
 * What it deliberately does not decide: what happens when a budget is exceeded (warning, block, or nothing) and whether a budget
 * may span currencies or periods. [State] reports the facts; nothing here acts on them.
 */
object Budgets {
    /** An inclusive span of ISO dates. A month is the common one; a term or a season is the same object. */
    data class Period(val start: String, val end: String) {
        init {
            require(IsoDate.isValid(start)) { "budget period start is not a date: " + start }
            require(IsoDate.isValid(end)) { "budget period end is not a date: " + end }
            require(start <= end) { "budget period ends before it starts: " + start + ".." + end }
        }
        fun contains(date: String): Boolean = date >= start && date <= end
        override fun toString(): String = start + ".." + end
    }

    /** One line: a category, what he budgeted for it, and who is responsible for it. */
    data class Line(val category: String, val budgetedMinor: Long, val responsible: String, val partyId: String? = null)

    /** One budget: a name, one currency, one period, and its lines. */
    data class Budget(val id: String, val name: String, val currency: String, val period: Period, val lines: List<Line>)

    /**
     * The budgets with every line naming [old] renamed to [next], and how many lines moved.
     *
     * Only the line being renamed is folded into a line already on [next], its budgeted amount added, because the dialog
     * refuses two lines on one category and that category's rows would be counted twice. Every other line is left exactly
     * as it was - including a pair of duplicates the budget already held before this rename, from a restored backup or
     * from before the dialog enforced one line each. A rename that folded the whole list summed those two and changed a
     * budget he never touched (17 Dec 2026).
     */
    fun renamed(budgets: List<Budget>, old: String, next: String): Pair<List<Budget>, Int> {
        if (old.isEmpty() || next.isEmpty() || old == next) return budgets to 0
        var moved = 0
        val out = budgets.map { b ->
            val moving = b.lines.filter { it.category == old }
            if (moving.isEmpty()) b else {
                val kept = b.lines.filter { it.category != old }.toMutableList()
                for (l in moving) {
                    val at = kept.indexOfFirst { it.category == next }
                    if (at >= 0) kept[at] = kept[at].copy(budgetedMinor = kept[at].budgetedMinor + l.budgetedMinor)
                    else kept.add(l.copy(category = next))
                }
                moved += moving.size
                b.copy(lines = kept)
            }
        }
        return out to moved
    }

    /**
     * Where a budget stands. [OVER] is the only one that is a fact about the money; [AHEAD] and [ON_PACE] are the same money read
     * against the clock, which is the difference between 80% spent in week one and 80% spent on the 28th.
     */
    /**
     * Where a budget stands. [ENDED] is not a fact about the money at all: it says the period is over, so the figures are a record
     * rather than a plan and no sentence about pace or progress belongs on it (S6, 22 Dec 2026).
     */
    enum class State { NOT_STARTED, ON_PACE, AHEAD, OVER, ENDED }

    /** One line's money. [remainingMinor] is negative when the line is over, which is the figure he needs to see as a minus. */
    data class LineProgress(val line: Line, val spentMinor: Long) {
        val budgetedMinor: Long get() = line.budgetedMinor
        val remainingMinor: Long get() = line.budgetedMinor - spentMinor
        val over: Boolean get() = spentMinor > line.budgetedMinor
    }

    /** A whole budget at one moment: every line, the totals, how far through the period he is, and the state that follows. */
    data class Progress(val budget: Budget, val lines: List<LineProgress>, val elapsedPermille: Int, val ended: Boolean = false) {
        val budgetedMinor: Long get() = budget.lines.sumOf { it.budgetedMinor }
        val spentMinor: Long get() = lines.sumOf { it.spentMinor }
        val remainingMinor: Long get() = budgetedMinor - spentMinor
        val over: Boolean get() = spentMinor > budgetedMinor
        /** Spent as a fraction of the budget, in thousandths, so nothing here is a float that rounds differently on two phones. */
        val spentPermille: Int get() = if (budgetedMinor <= 0L) (if (spentMinor > 0L) 1000 else 0) else ((spentMinor * 1000L) / budgetedMinor).toInt()
        val state: State
            get() = when {
                // An ended period speaks in the past tense whatever the money did: last month's budget is a record, not a plan.
                ended -> State.ENDED
                over -> State.OVER
                spentMinor == 0L -> State.NOT_STARTED
                // Spending running faster than the calendar: the message that matters in week one.
                spentPermille > elapsedPermille -> State.AHEAD
                else -> State.ON_PACE
            }
    }

    /** The month [iso] falls in, as a period: the first day to the last, with the month's real length. */
    fun monthOf(iso: String): Period {
        val d = LocalDate.parse(iso)
        val m = YearMonth.of(d.year, d.month)
        return Period(m.atDay(1).toString(), m.atEndOfMonth().toString())
    }

    /** How many days the period has, both ends counted. */
    fun daysIn(p: Period): Int = (ChronoUnit.DAYS.between(LocalDate.parse(p.start), LocalDate.parse(p.end)) + 1).toInt()

    /**
     * How far through the period [today] is, in thousandths: 0 before it starts, 1000 on the last day and after it. The day counts
     * as spent when it starts, so on the first day of a month one day of it is already gone rather than zero.
     */
    fun elapsedPermille(p: Period, today: String): Int {
        if (today < p.start) return 0
        if (today >= p.end) return 1000
        val total = daysIn(p)
        if (total <= 0) return 1000
        val done = (ChronoUnit.DAYS.between(LocalDate.parse(p.start), LocalDate.parse(today)) + 1).toInt()
        return ((done.toLong() * 1000L) / total).toInt().coerceIn(0, 1000)
    }

    /**
     * The budget at [today], with what was actually spent per category from [spentOf].
     *
     * [spentOf] is asked per category rather than given a total, because a total cannot answer the only question a budget is for:
     * which line is over. The caller reads the cashbook for the same period and currency, so nothing is counted twice and nothing
     * is counted that the cashbook did not record.
     */
    fun progress(budget: Budget, today: String, spentOf: (category: String) -> Long): Progress =
        Progress(
            budget,
            mergedLines(budget).map { LineProgress(it, spentOf(it.category).coerceAtLeast(0L)) },
            elapsedPermille(budget.period, today),
            ended = budget.period.end < today,
        )

    /**
     * The budget's lines with one line per category, because that is the only shape in which "spent" can be told once.
     *
     * [spentOf] answers per category, so two lines naming one category are each handed the whole category's spend. Summed, that
     * counted the same money twice: two lines of 10,000 on «بقالة» with 5,000 spent read 10,000 spent and 10,000 left, on the card and
     * in the statement alike (19 Dec 2026). The dialog refuses a second line on one category, so this is the shape a restored backup
     * or an older file arrives in - not a state the screen can create. Merging here rather than in each reader means the card, the
     * per-person list, the warning and the exported statement cannot drift from one another: they all read [Progress.lines].
     *
     * The budgeted amounts add up, because both are real money he set aside. The responsible name is the names the lines carry when
     * they agree, so the card still credits the person it named.
     */
    fun mergedLines(budget: Budget): List<Line> {
        val byCategory = LinkedHashMap<String, MutableList<Line>>()
        for (l in budget.lines) byCategory.getOrPut(l.category) { ArrayList() }.add(l)
        return byCategory.map { (_, lines) ->
            if (lines.size == 1) lines[0]
            else lines[0].copy(
                budgetedMinor = lines.sumOf { it.budgetedMinor },
                responsible = lines.map { it.responsible.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · "),
                // A party link on any of the merged lines survives the merge: taking only the first line's dropped it whenever the first
                // one happened to have none, which is a silent loss of a link nobody could see afterwards (19 Dec 2026).
                partyId = lines.mapNotNull { it.partyId?.trim()?.ifEmpty { null } }.firstOrNull(),
            )
        }
    }
}
