package app.qayyid.ui

import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The «ديون» list and its open total leave an archived party out.
 *
 * The state is reachable: deleteParty refuses while a balance stands, so an archived party with an open debt arrives from a backup
 * restore (RestoreArchivedWithBalanceTest holds that same state at the database level). The tab listed him under «دين عليك» and his
 * amount sat in the total under it, while every other list and every other figure in the app kept him out.
 */
class DebtsTabRowsTest {

    private fun party(id: String, name: String, customer: Boolean, supplier: Boolean, archivedAt: Long? = null) =
        PartyEntity(id, name, null, customer, supplier, archivedAt, 0L)

    private val live = party("p-live", "مورد حي", customer = false, supplier = true)
    private val archived = party("p-archived", "مورد محذوف", customer = false, supplier = true, archivedAt = 1_700_000_000_000L)

    /** The fake ledger: the archived party holds 700.00 in YER, the live one [amount] in YER and nothing in any other currency. */
    private fun openFor(amount: Long) = { id: String, _: Side, currency: String ->
        when {
            currency != "YER" -> emptyList()
            id == "p-archived" -> listOf("2026-12-01" to 70_000L)
            else -> listOf("2026-12-01" to amount)
        }
    }

    @Test
    fun anArchivedPartyIsNotARowUnderDebtOnMe() {
        val rows = DebtsTabRows.rows(listOf(live, archived), Side.PAYABLE, listOf("YER"), openFor(50_000L))
        assertEquals("the archived party is still a row in «دين عليك»", listOf("p-live"), rows.map { it.first.id })
    }

    @Test
    fun anArchivedPartysAmountIsNotInTheOpenTotal() {
        // The total now reads the same open function the rows do, so an archived party is left out of both the same way.
        val totals = DebtsTabRows.totals(listOf(live, archived), Side.PAYABLE, listOf("YER"), openFor(50_000L))
        assertEquals("the archived party's amount is still in the total", listOf("YER" to 50_000L), totals)
    }

    /**
     * The figure above the list is the sum of the rows in it.
     *
     * The tab used to total each party's NET effect while the rows showed open amounts, so one party's credit silently cancelled
     * another party's open debt: rows of 5,000 read 4,000 above (the owner's decision, 14 Dec 2026).
     */
    @Test
    fun theTotalIsTheSumOfTheRows() {
        val a = party("p-a", "أ", customer = true, supplier = false)
        val b = party("p-b", "ب", customer = true, supplier = false)
        val open = { id: String, _: Side, c: String ->
            if (c != "YER") emptyList() else listOf("2026-12-01" to (if (id == "p-a") 120_000L else 380_000L))
        }
        val rows = DebtsTabRows.rows(listOf(a, b), Side.RECEIVABLE, listOf("YER"), open)
        val totals = DebtsTabRows.totals(listOf(a, b), Side.RECEIVABLE, listOf("YER"), open)
        assertEquals("the rows do not sum to 500,000", 500_000L, rows.sumOf { r -> r.second.sumOf { it.second } })
        assertEquals("the total above the list is not the sum of the rows", listOf("YER" to 500_000L), totals)
    }

    /** A credit is stated on its own line and never folded into the figure above the rows. */
    @Test
    fun aPartyWithACreditKeepsTheTotalOnTheRowsAndStatesTheCredit() {
        val a = party("p-a", "أ", customer = true, supplier = false)
        val b = party("p-b", "ب", customer = true, supplier = false)
        val open = { _: String, _: Side, c: String -> if (c != "YER") emptyList() else listOf("2026-12-01" to 500_000L) }
        val balance = { id: String, _: Side, c: String -> if (c != "YER") 0L else if (id == "p-a") 500_000L else -300_000L }
        assertEquals("the total is not the rows' own sum", listOf("YER" to 1_000_000L), DebtsTabRows.totals(listOf(a, b), Side.RECEIVABLE, listOf("YER"), open))
        assertEquals("the credit is not stated on its own line", listOf("YER" to 300_000L), DebtsTabRows.credits(listOf(a, b), Side.RECEIVABLE, listOf("YER"), balance))
    }

    /** A credit that exactly cancels an open debt keeps the currency line, and shows both numbers instead of vanishing. */
    @Test
    fun aCreditThatCancelsAnOpenDebtKeepsTheCurrencyLine() {
        val a = party("p-a", "أ", customer = true, supplier = false)
        val b = party("p-b", "ب", customer = true, supplier = false)
        val open = { id: String, _: Side, c: String -> if (c != "YER" || id != "p-a") emptyList() else listOf("2026-12-01" to 500_000L) }
        val balance = { id: String, _: Side, c: String -> if (c != "YER") 0L else if (id == "p-a") 500_000L else -500_000L }
        val totals = DebtsTabRows.totals(listOf(a, b), Side.RECEIVABLE, listOf("YER"), open)
        val credits = DebtsTabRows.credits(listOf(a, b), Side.RECEIVABLE, listOf("YER"), balance)
        assertEquals("the currency line vanished although a row is on screen", listOf("YER" to 500_000L), totals)
        assertEquals("the credit that cancels it is not stated", listOf("YER" to 500_000L), credits)
    }

    @Test
    fun aLivePartyStillShowsItsOpenAmount() {
        val rows = DebtsTabRows.rows(listOf(live, archived), Side.PAYABLE, listOf("YER", "SAR"), openFor(50_000L))
        assertEquals(1, rows.size)
        assertEquals(listOf("YER" to 50_000L), rows[0].second)
    }

    @Test
    fun aPartyOfTheOtherRoleOnlyIsNotOnThisSide() {
        val customer = party("p-cust", "عميل فقط", customer = true, supplier = false)
        val rows = DebtsTabRows.rows(listOf(customer, live), Side.PAYABLE, listOf("YER"), openFor(50_000L))
        assertEquals(listOf("p-live"), rows.map { it.first.id })
    }
}
