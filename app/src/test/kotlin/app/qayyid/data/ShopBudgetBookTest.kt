package app.qayyid.data

import app.qayyid.database.KeyWrapper
import app.qayyid.domain.Budgets
import app.qayyid.domain.BudgetWarnings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The shop book and the personal book through the seam: same rules, own file, own rows, own warnings.
 *
 * What this case is for: the shop is not a second implementation. Two books with the same category name must count different money, warn
 * separately, and list their own rows - and the seam is the only place that can be wrong about it.
 */
// Pinned to 34 like every other Robolectric case in this module: the app targets 36 and Robolectric here tops out at 35, so an
// unpinned runner cannot configure the class at all (run 49936192298: "Package targetSdkVersion=36 > maxSdkVersion=35").
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShopBudgetBookTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Plain : KeyWrapper {
        override fun wrap(plain: ByteArray): ByteArray = plain
        override fun unwrap(blob: ByteArray): ByteArray = blob
    }

    private val december = Budgets.Period("2026-12-01", "2026-12-31")
    private val today = "2026-12-15"

    private fun row(id: String, amount: Long, date: String, category: String, currency: String = "YER") =
        CashItem(id, CashKind.EXPENSE, CashSource.MANUAL, category, currency, amount, date)

    /** The shop's budget and the personal budget, both with a line named طعام, over their own rows. */
    private fun books(
        shopRows: List<CashItem>,
        personalRows: List<CashItem>,
    ): Pair<BudgetBook, BudgetBook> {
        val shop = BudgetBook(Mode.BUSINESS, BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)) { shopRows }
        val personal = BudgetBook(Mode.PERSONAL, BudgetStore(tmp.root, Plain(), Mode.PERSONAL.budgetStem)) { personalRows }
        assertTrue(shop.save(listOf(Budgets.Budget("s1", "ميزانية الدكان", "YER", december, listOf(Budgets.Line("طعام", 100000L, ""))))))
        assertTrue(personal.save(listOf(Budgets.Budget("p1", "ميزانية البيت", "YER", december, listOf(Budgets.Line("طعام", 20000L, "حامد"))))))
        return shop to personal
    }

    @Test fun theSameCategoryNameCountsEachBooksOwnMoney() {
        val (shop, personal) = books(
            shopRows = listOf(row("s1", 85000L, "2026-12-03", "طعام"), row("s2", 90000L, "2026-12-04", "بضاعة")),
            personalRows = listOf(row("p1", 16000L, "2026-12-05", "طعام")),
        )
        assertEquals(85000L, shop.progresses(today).single().spentMinor)
        assertEquals(16000L, personal.progresses(today).single().spentMinor)
    }

    @Test fun theDrillDownListsOnlyItsOwnBooksRows() {
        val (shop, personal) = books(
            shopRows = listOf(row("s1", 85000L, "2026-12-03", "طعام"), row("s2", 1000L, "2026-12-03", "بضاعة")),
            personalRows = listOf(row("p1", 16000L, "2026-12-05", "طعام"), row("p2", 2000L, "2026-12-06", "طعام")),
        )
        val shopBudget = shop.load()!!.single()
        val personalBudget = personal.load()!!.single()
        assertEquals(listOf("s1"), shop.rows(shopBudget, shopBudget.lines.single()).map { it.id })
        assertEquals(listOf("p1", "p2"), personal.rows(personalBudget, personalBudget.lines.single()).map { it.id })
    }

    @Test fun eachBookWarnsOnItsOwnFiguresAndOnlyOnce() {
        val (shop, personal) = books(
            // The shop is at 85% of its line: one warning, at eighty. The personal book is at 80% of its own: one warning too.
            shopRows = listOf(row("s1", 85000L, "2026-12-03", "طعام")),
            personalRows = listOf(row("p1", 16000L, "2026-12-05", "طعام")),
        )
        val shopDue = shop.due(today, emptyMap()).due
        val personalDue = personal.due(today, emptyMap()).due
        assertEquals(listOf(BudgetWarnings.Level.EIGHTY), shopDue.map { it.level })
        assertEquals(listOf(BudgetWarnings.Level.EIGHTY), personalDue.map { it.level })
        assertEquals(85000L, shopDue.single().spentMinor)
        assertEquals(16000L, personalDue.single().spentMinor)
        // What the shop has already said has no say over the personal book: each book carries its own memory, keyed by its own budget.
        val shopSaid = mapOf(BudgetWarnings.key("s1", "طعام", december) to BudgetWarnings.Level.EIGHTY)
        assertEquals(0, shop.due(today, shopSaid).due.size)
        assertEquals(1, personal.due(today, shopSaid).due.size)
    }

    @Test fun aReplacedBookCanLeaveNoBudgetBehind() {
        // The shape the restore path will need: replacing a book clears its budgets with the same save it already has.
        val (shop, _) = books(shopRows = emptyList(), personalRows = emptyList())
        assertEquals(1, shop.load()!!.size)
        assertTrue(shop.save(emptyList()))
        assertEquals(0, shop.load()!!.size)
        assertEquals(0, shop.progresses(today).size)
        assertEquals(0, shop.due(today, emptyMap()).due.size)
    }
    /**
     * Two stored lines on one category raise one warning, not two.
     *
     * The due list reads the same merged lines the card and the statement read. Before that, two lines of 10,000 on «طعام» with 16,000
     * spent each measured the whole 16,000 against their own 10,000 and each raised a warning for the same spending (19 Dec 2026).
     */
    @Test fun twoStoredLinesOnOneCategoryRaiseOneWarning() {
        val shop = BudgetBook(Mode.BUSINESS, BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)) {
            listOf(row("e1", 16_000L, "2026-12-05", "طعام"))
        }
        assertTrue(
            shop.save(
                listOf(
                    Budgets.Budget(
                        "s1", "ميزانية الدكان", "YER", december,
                        listOf(Budgets.Line("طعام", 10_000L, "أمينة"), Budgets.Line("طعام", 10_000L, "سالم")),
                    )
                )
            )
        )
        val due = shop.due(today, emptyMap()).due
        assertEquals("two stored lines on one category raised " + due.size + " warnings", 1, due.size)
        assertEquals(16_000L, due.single().spentMinor)
    }

}
