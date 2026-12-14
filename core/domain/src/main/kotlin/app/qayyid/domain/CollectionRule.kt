package app.qayyid.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * One rule for "this debt is late", used by every surface that says it: the scheduled reminder engine and the manual Remind Today tile.
 *
 * The rule (owner, 13 Dec 2026): when a debt carries a due date, that date decides - it is late from the day after it, with no waiting.
 * When it carries no due date, the merchant's own age setting decides, and it is late once its age is past that number. Age and due date
 * are two answers to one question, so a debt written 40 days ago and due in 60 days is NOT late, and a debt written last week and due
 * yesterday IS. Before this, the tile used age alone and the engine used the due date: the two disagreed on exactly those debts, and the
 * merchant was reminded about one and never told about the other.
 *
 * An age bucket is a different question ("how old is this money") and is never called overdue.
 */
object CollectionRule {
    /** True when this debt counts as late on [today]. An unparseable date counts as not late: nothing is claimed about a date that is not one. */
    fun isLate(entryDate: String, due: String?, today: LocalDate, ageDays: Int): Boolean {
        val dueDate = dueDate(due)
        return if (dueDate != null) today > dueDate else ageOf(entryDate, today)?.let { it > ageDays } ?: false
    }

    /** The first day this debt can be late: the day after its due date, or the day its age passes the merchant's number. */
    fun firstLateDay(entryDate: String, due: String?, ageDays: Int): LocalDate {
        val dueDate = dueDate(due)
        return if (dueDate != null) dueDate.plusDays(1L) else LocalDate.parse(entryDate).plusDays(ageDays + 1L)
    }

    private fun dueDate(due: String?): LocalDate? =
        due?.takeIf { IsoDate.isValid(it) }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun ageOf(entryDate: String, today: LocalDate): Long? =
        runCatching { ChronoUnit.DAYS.between(LocalDate.parse(entryDate), today) }.getOrNull()
}
