package app.qayyid.data

import android.content.Context
import app.qayyid.domain.BudgetWarnings

/**
 * What the app has already said about each budget line this period, kept so a restart does not start saying it again.
 *
 * The decision itself is pure and lives in [BudgetWarnings]; this only remembers its answers. It is a plain preference rather than a
 * file of its own because it is not money and it is not part of the book: it is "we told him on the 4th", and losing it costs one
 * repeated warning, not a wrong figure. It is still per book, through the same prefix the rest of the preferences use, so a personal
 * budget's warnings can never silence a shop's.
 *
 * Not written here: the warning itself. Nothing in this slice posts a notification or draws a banner - the decision and its memory
 * exist, and the place that shows them is the next piece.
 */
class BudgetWarningMemory(context: Context, private val mode: Mode) {
    private val sp = context.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)
    private val key = mode.prefPrefix + KEY

    /** The levels already said, keyed by budget, line and period. */
    fun load(): Map<String, BudgetWarnings.Level> = BudgetWarnings.decode(sp.getString(key, "").orEmpty())

    /** Records that [level] was said for [entryKey], and answers the memory as it now stands. */
    fun record(entryKey: String, level: BudgetWarnings.Level): Map<String, BudgetWarnings.Level> {
        val next = load() + (entryKey to level)
        sp.edit().putString(key, BudgetWarnings.encode(next)).apply()
        return next
    }

    /** Everything forgotten for this book, which a new period does not need - the period is part of the key - but a reset might. */
    fun clear() {
        sp.edit().remove(key).apply()
    }

    private companion object {
        const val KEY = "budget_warnings"
    }
}
