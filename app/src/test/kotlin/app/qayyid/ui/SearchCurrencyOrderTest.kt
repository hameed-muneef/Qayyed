package app.qayyid.ui

import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    /**
     * The totals above the debts list read the same order as the rows under them.
     *
     * They were built by walking the stored currency list, so with SAR and EUR both present the total for EUR was printed first - a
     * total that does not match the order of the list it sits above. The stored list here is deliberately the wrong one.
     */
    @Test fun theTotalsAboveTheDebtsListReadTheAppsOrder() {
        val s = snap()
        assertEquals(listOf("EUR", "SAR"), s.currencies)
        assertEquals(listOf("SAR" to 9_000L, "EUR" to 4_000L), tabOpenTotals(s, listOf("p"), Side.RECEIVABLE))
    }

    /**
     * The reminder sentence lists the currencies in the app's order too: it leaves the app, and a customer reading EUR before SAR in a
     * message the shop sends is the same defect as a total in the wrong place on screen.
     */
    @Test fun theReminderSentenceKeepsTheAppsOrder() {
        val s = snap()
        val amounts = tabOpenTotals(s, listOf("p"), Side.RECEIVABLE)
        val text = reminderMessageTextFor("علي", amounts)
        val sar = app.qayyid.S.currencyShort("SAR")
        val eur = app.qayyid.S.currencyShort("EUR")
        assertTrue("SAR is named before EUR in the message: " + text, text.indexOf(sar) in 0 until text.indexOf(eur))
    }
    @Test fun theDebtsTabReceivesTheSameOrderItDraws() {
        val s = snap()
        val ordered = currencyOrder(s.currencies, s.currencyUsage)
        val rows = DebtsTabRows.rows(s.parties, Side.RECEIVABLE, ordered) { id, side, c -> s.openDebts(id, side, c) }
        assertEquals(listOf("SAR", "EUR"), rows.single().second.map { it.first })
    }
}
