package app.qayyid.ui

import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The «ديون» list and its open total leave an archived party out.
 *
 * The state is reachable: deleteParty refuses while a balance stands, so an archived party with an open debt arrives from a backup
 * restore (RestoreArchivedWithBalanceTest holds that same state at the database level). The tab listed him under «دين علي» and his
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
        assertEquals("the archived party is still a row in «دين علي»", listOf("p-live"), rows.map { it.first.id })
    }

    @Test
    fun anArchivedPartysAmountIsNotInTheOpenTotal() {
        val totals = DebtsTabRows.totals(listOf(live, archived), Side.PAYABLE, listOf("YER")) { id, _ ->
            if (id == "p-archived") listOf("YER" to 70_000L) else listOf("YER" to 50_000L)
        }
        assertEquals("the archived party's amount is still in the total", listOf("YER" to 50_000L), totals)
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
