package app.qayyid.data

import app.qayyid.QayyidApp
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.domain.Budgets
import app.qayyid.domain.BudgetWarnings

/**
 * One book's budgets: its own file, its own rows, and the figures the screen and the warning both read.
 *
 * The personal book and the shop book are the same feature with different sources, so this is the seam. Give it a store and a way to read
 * the book's rows, and everything above it - the card, the list a line opens, the warning - is book-blind. The alternative, a second copy
 * of the screen's arithmetic for the shop, is how two books start disagreeing about what "spent" means.
 *
 * The store and the rows are injected rather than reached for, so a JVM case can hand it a shop book and a personal book and show that
 * each counts only its own rows, with no device in the way.
 */
class BudgetBook(
    val mode: Mode,
    private val store: BudgetStore,
    private val rows: () -> List<CashItem>,
) {
    /** Null when a file is there and cannot be read; the caller says which that is instead of drawing an empty book over it. */
    fun load(): List<Budgets.Budget>? = store.loadOrNull()

    fun save(budgets: List<Budgets.Budget>, replaceUnreadable: Boolean = false): Boolean = store.save(budgets, replaceUnreadable)

    /** Whether the file can be read right now: the question a write has to ask before it replaces it. */
    fun readable(): Boolean = store.loadOrNull() != null

    /** A budgets file that is there and cannot be decoded: what a restore must not replace without saying so. */
    fun unreadable(): Boolean = store.unreadable()

    /** The file itself, for the two places that move it whole: a backup that carries it, and a restore that replaces it. */
    fun budgetStore(): BudgetStore = store

    fun items(): List<CashItem> = rows()

    /** Every budget in this book at today: what the list draws, and nothing about how it is drawn. */
    fun progresses(today: String): List<Budgets.Progress> = (load() ?: emptyList()).map { progress(it, today) }

    /** The rows behind one line: what the drill-down lists, from this book's own cashbook. */
    fun rows(budget: Budgets.Budget, line: Budgets.Line): List<CashItem> =
        itemsInCategory(items(), budget.currency, budget.period, line.category)

    /** One budget at today, with this book's own rows as the "spent" side. */
    fun progress(budget: Budgets.Budget, today: String): Budgets.Progress =
        Budgets.progress(budget, today) { category -> spentInCategory(items(), budget.currency, budget.period, category) }

    /** The lines of this book that have something new to say, given what this book has already said. */
    fun due(today: String, warned: Map<String, BudgetWarnings.Level>): Run {
        val budgets = load() ?: return Run(emptyList(), emptyMap())
        val items = items()
        val out = ArrayList<Due>()
        val levels = HashMap<String, BudgetWarnings.Level>()
        // The merged lines, the same ones the card and the statement read: two stored lines on one category would otherwise raise
        // two warnings for the same spending, each against its own half of the budget (19 Dec 2026).
        for (b in budgets) {
            // An ended period says nothing: its money is a record, and a warning about a budget that closed in October arriving in
            // November is noise about a plan nobody can act on (S6, 22 Dec 2026).
            if (b.period.end < today) continue
            for (line in Budgets.mergedLines(b)) {
                val spent = spentInCategory(items, b.currency, b.period, line.category)
                val key = BudgetWarnings.key(b.id, line.category, b.period)
                // Every line's level is remembered, not only the ones with something to say: a line that fell back under its
                // threshold has to be re-armed so its next crossing is said (S7, 22 Dec 2026).
                val now = BudgetWarnings.levelOf(spent, line.budgetedMinor)
                levels[key] = now
                val level = BudgetWarnings.due(b.id, line.category, b.period, spent, line.budgetedMinor, warned[key]) ?: continue
                out.add(Due(b, line, level, spent))
            }
        }
        return Run(out, levels)
    }

    /** What one pass of the warning found: the lines with something to say, and the level every line stands at now. */
    class Run(val due: List<Due>, val levels: Map<String, BudgetWarnings.Level>)

    /** One line with something to say: the budget it belongs to, the line, its figures, and the level to say. */
    class Due(val budget: Budgets.Budget, val line: Budgets.Line, val level: BudgetWarnings.Level, val spentMinor: Long)

    companion object {
        /**
         * A book's budgets, wired to that book's own store and its own rows: the shop counts the shop's cashbook and the shop's ledger,
         * the personal book counts its own. One key alias for both files, the same way the cashbook uses one - the files are separated
         * by name and by which book opens them.
         */
        fun of(app: QayyidApp, mode: Mode): BudgetBook {
            val store = BudgetStore(app, mode, AndroidKeyWrapper("qayyid_budget_wrap"))
            return BudgetBook(mode, store) {
                // A book that is not there, or that this phone cannot open, has no rows: the warning says nothing rather than guessing.
                val ledger = runCatching { app.store(mode, create = false).snapshot() }.getOrNull() ?: return@BudgetBook emptyList()
                CashbookAggregator.unifiedItems(ledger, app.cashbookOf(mode).snapshot())
            }
        }
    }
}
