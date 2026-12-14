package app.qayyid.ui

import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The two screens that were missed read money in the app's currency order too.
 *
 * The order was settled for Home and the currency chooser, and these two kept reading the stored order: the search screen's row lines and its
 * totals sorted by ISO code, and the debts tab passed the raw stored list. With SAR and EUR both present, ISO order puts EUR first, which is
 * the opposite of the order every other money list uses.
 */
class SearchCurrencyOrderTest {
    private fun party() = PartyEntity("p", "علي", null, true, true, null, 1L)

    private fun entry(id: String, currency: String, side: Side, amount: Long) =
        LedgerEntryEntity(id, "R-$id", "DEBT", "p", side.name, currency, amount, amount, "2026-12-01", null, null, 1L, null, null, "t")

    // The stored order is deliberately the wrong one: EUR before SAR.
    private fun snap() = Snapshot(
        null,
        listOf("EUR", "SAR"),
        listOf(party()),
        listOf(
            entry("d1", "EUR", Side.RECEIVABLE, 4_000L),
            entry("d2", "SAR", Side.RECEIVABLE, 9_000L),
        ),
    )

    @Test fun theSearchRowsReadCurrenciesInTheAppsOrder() {
        val rows = searchRows(snap(), "", null)
        assertEquals("the two currencies are both shown", 2, rows.single().lines.size)
        assertEquals(listOf("SAR", "EUR"), rows.single().lines.map { it.currency })
    }

    @Test fun theSearchTotalsReadTheSameOrderAsTheRows() {
        val totals = openTotals(searchRows(snap(), "", null))
        assertEquals(listOf("SAR", "EUR"), totals.map { it.currency })
    }

    @Test fun theDebtsTabReceivesTheSameOrderItDraws() {
        val s = snap()
        val ordered = currencyOrder(s.currencies, s.currencyUsage)
        val rows = DebtsTabRows.rows(s.parties, Side.RECEIVABLE, ordered) { id, side, c -> s.openDebts(id, side, c) }
        assertEquals(listOf("SAR", "EUR"), rows.single().second.map { it.first })
    }
}
