package app.qayyid.ui

import app.qayyid.P
import app.qayyid.export.Unsigned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The credit line under «دين علي» says the right thing in the right book, and a credit-only currency is not invisible.
 *
 * Two defects in one line of the summary: it used the personal book's word for a credit in the work book, so a supplier the shop had overpaid
 * read as another sum owed; and it only drew a currency that also had an open total, so a currency where the shop held a credit and owed nothing
 * appeared nowhere.
 */
class DebtsCreditLineTest {
    @Test fun theWorkBookSaysExcessWhereThePersonalBookSaysTheyAreOwed() {
        assertEquals("the personal book names the debt, not a customer or supplier", P.creditors, debtsCreditLabel(personal = true))
        assertEquals("the work book uses the owner's phrase for a credit under a debt header", Unsigned.ROW_EXCESS, debtsCreditLabel(personal = false))
        assertNotEquals(
            "a shop's supplier must not read with the personal book's word",
            debtsCreditLabel(personal = true),
            debtsCreditLabel(personal = false),
        )
    }

    @Test fun aCurrencyWithOnlyACreditStillReachesTheSummary() {
        val currencies = debtsSummaryCurrencies(totals = emptyList(), credits = listOf("USD" to 5_000L))
        assertEquals(listOf("USD"), currencies)
    }

    @Test fun aCurrencyWithBothKeepsItsPlaceAndIsNotListedTwice() {
        val currencies = debtsSummaryCurrencies(
            totals = listOf("YER" to 10_000L, "SAR" to 4_000L),
            credits = listOf("SAR" to 1_000L, "USD" to 5_000L),
        )
        assertEquals(listOf("YER", "SAR", "USD"), currencies)
        assertEquals("no currency twice", currencies.size, currencies.distinct().size)
    }

    @Test fun aZeroCreditAddsNoCurrency() {
        assertEquals(emptyList<String>(), debtsSummaryCurrencies(totals = emptyList(), credits = listOf("USD" to 0L)))
    }

    @Test fun aCurrencyWithOnlyAnOpenTotalIsUnchanged() {
        assertEquals(listOf("YER"), debtsSummaryCurrencies(totals = listOf("YER" to 10_000L), credits = emptyList()))
        assertTrue("and the summary is not empty, so the empty line stays away", debtsSummaryCurrencies(listOf("YER" to 1L), emptyList()).isNotEmpty())
    }
}
