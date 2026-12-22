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

    /**
     * Forgets one line's warning, which is how a line that fell back below its threshold is re-armed: the next crossing says it
     * again. Forgetting is not "marking said", so it is safe before a notification is posted.
     */
    fun forget(entryKey: String) {
        val cur = load()
        if (!cur.containsKey(entryKey)) return
        sp.edit().putString(key, BudgetWarnings.encode(cur - entryKey)).apply()
    }

    /**
     * Moves every line's memory from [oldName] to [newName], so a renamed line keeps what was already said about it.
     *
     * The key is budgetId|category|period (BudgetWarnings.kt:38-40). A rename that left the old key behind let the next run find a
     * fresh one and announce the same crossing twice: a line at 120% warned yesterday, he renames its category, and it warns again
     * about the same overspend (main's sweep, 22 Dec 2026). Where both keys exist - a rename that folded one line into another -
     * the further-along level wins, because the fault being fixed is a repeat and a level already said must not be said again.
     */
    fun renameCategory(oldName: String, newName: String) {
        val cur = load()
        val moved = BudgetWarnings.renamed(cur, oldName, newName)
        if (moved != cur) sp.edit().putString(key, BudgetWarnings.encode(moved)).apply()
    }

    /** Everything forgotten for this book. A restore calls this: the restored rows are not the rows the warnings were about. */
    fun clear() {
        sp.edit().remove(key).apply()
    }

    /**
     * Forgets one budget, and leaves every other budget's memory alone. Called when a budget is deleted: the id is minted per budget, so a
     * budget created again is a different id and would not repeat its warnings - but a delete that left the rows behind would grow the file
     * for ever, and a book recreated from a backup could carry an id that already spoke (17 Dec 2026).
     */
    fun forgetBudget(budgetId: String) {
        val kept = load().filterKeys { !it.startsWith(budgetId + "|") }
        sp.edit().putString(key, BudgetWarnings.encode(kept)).apply()
    }

    private companion object {
        const val KEY = "budget_warnings"
    }
}
