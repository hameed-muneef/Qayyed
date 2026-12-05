package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The currency chips read base-first when the base is enabled, and otherwise keep the enabled order untouched. */
class CurrencyOrderTest {
    @Test fun theBaseCurrencyComesFirstWhenItIsEnabled() {
        // The base is EUR, so EUR comes first and the rest keep their enabled order: this is the case the name describes.
        assertEquals(listOf("EUR", "USD", "SAR"), currencyOrder("EUR", listOf("USD", "EUR", "SAR")))
    }

    @Test fun theEnabledOrderIsKeptWhenTheBaseIsNotEnabled() {
        // the country-currency fallback: the base is not one of the enabled currencies
        assertEquals(listOf("USD", "EUR", "SAR"), currencyOrder("EGP", listOf("USD", "EUR", "SAR")))
    }

    @Test fun theBaseAlreadyFirstIsNotRepeated() {
        assertEquals(listOf("USD", "EUR", "SAR"), currencyOrder("USD", listOf("USD", "EUR", "SAR")))
    }
}
