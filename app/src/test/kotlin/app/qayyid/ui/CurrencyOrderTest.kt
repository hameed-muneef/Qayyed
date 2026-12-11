package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The order every currency list reads in (owner, 11 Dec 2026): the display currency first, then SAR, then USD, then EUR,
 * then the rest by ISO code.
 */
class CurrencyOrderTest {
    @Test fun theDisplayCurrencyComesFirst() {
        // The display currency leads, then the named three in their order: SAR before USD.
        assertEquals(listOf("EUR", "SAR", "USD"), currencyOrder("EUR", listOf("USD", "EUR", "SAR")))
    }

    @Test fun theNamedCurrenciesComeNextAndTheRestByCode() {
        // The display currency is not enabled (the country-currency fallback), so the list starts with the named three and
        // the rest are alphabetical, which is a defined tiebreak rather than the order the shop happened to enable them.
        assertEquals(
            listOf("SAR", "USD", "EUR", "AED", "KWD", "YER"),
            currencyOrder("EGP", listOf("USD", "EUR", "SAR", "YER", "AED", "KWD")),
        )
    }

    @Test fun theDisplayCurrencyIsNotRepeated() {
        assertEquals(listOf("USD", "SAR", "EUR"), currencyOrder("USD", listOf("USD", "EUR", "SAR")))
    }
}
