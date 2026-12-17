package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the picker offers, and what it does not. The owner's decision (11 Dec 2026) was a curated list - every Arab
 * currency and the ones he named - while the ISO table stays whole in the code, because a book can hold a currency the
 * picker never offers (a backup, an import, another phone) and it has to store, scale and display correctly.
 *
 * These tests pin both halves: the offered list, and the table's continued answer for a code that is not on it.
 */
class CurrencyPickerTest {

    private val arabCurrencies = listOf(
        "YER", "EGP", "SAR", "AED", "QAR", "KWD", "BHD", "OMR", "JOD", "IQD", "LYD", "TND", "DZD", "MAD", "SDG", "SYP",
        "LBP", "MRU", "SOS", "DJF", "KMF",
    )
    private val named = listOf("USD", "EUR", "GBP", "TRY", "RUB", "CNY", "JPY", "CHF", "SEK", "NOK", "DKK", "ISK")

    @Test fun thePickerOffersEveryArabCurrencyAndTheNamedOnesAndNothingElse() {
        for (c in arabCurrencies + named) assertTrue(c in Currencies.pickable, "$c is missing from the picker")
        assertEquals(arabCurrencies.size + named.size, Currencies.pickable.size, "the picker offers a currency nobody asked for")
        assertEquals(Currencies.pickable.size, Currencies.pickable.distinct().size, "a currency is offered twice")
        for (c in Currencies.pickable) assertTrue(c in Currencies.codes, "$c is offered but is not in the table")
    }

    @Test fun aCurrencyHeDidNotNameIsNotOffered() {
        // Out on his word. They stay in the table, which the next test covers; they are just not put in front of him.
        for (c in listOf("KRW", "INR", "PKR", "BDT", "LKR", "NPR", "AFN", "IRR", "CAD", "AUD", "NZD", "PLN", "CZK", "HUF",
                "RON", "UAH", "SGD", "HKD", "THB", "MYR", "IDR", "PHP", "VND", "BRL", "MXN", "ARS", "CLP", "PEN", "COP",
                "ZAR", "NGN", "KES", "ETB", "GHS", "TZS", "UGX", "XOF", "XAF")) {
            assertFalse(c in Currencies.pickable, "$c should not be offered")
            assertTrue(c in Currencies.codes, "$c must stay in the table for an imported book")
            // And it is still reachable in the list a picker actually shows, at the tail, because a book restored from another phone can
            // hold it: the curated list is what he is offered first, not the only thing the table lets him keep (Fateh's review, 17 Dec 2026).
            assertTrue(c in Currencies.offeredFor("YER"), "$c must stay reachable at the tail of offeredFor for a restored book")
        }
    }

    @Test fun aCurrencyThePickerDoesNotOfferStillStoresAndDisplaysAtItsOwnScale() {
        // A book that arrives holding PLN: it is not offered, and every rule still answers for it.
        assertTrue(Currencies.isKnown("PLN"))
        assertEquals(2, Currencies.exponent("PLN"))
        assertEquals("زلوتي بولندي", Currencies.nameAr("PLN"))
        // And a zero-decimal one, where a build that assumed two decimals would be a hundredfold wrong.
        assertEquals(0, Currencies.exponent("KRW"))
        assertEquals(0, Currencies.exponent("JPY"), "JPY is offered and is zero-decimal: the list must not assume two")
        assertTrue("JPY" in Currencies.pickable)
    }

    @Test fun aCurrencyWithoutADistinctSymbolShowsItsCode() {
        // Four "kr" and two "Rs" read the same beside a figure, so those currencies read as codes instead.
        for (c in listOf("SEK", "NOK", "DKK", "ISK", "LKR", "NPR")) assertEquals(c, Currencies.short(c), "$c must read as its code")
        // The symbols that are unambiguous stay: the riyal forms, the dollar, the euro, the pound, the lira, the yen.
        assertEquals("$", Currencies.short("USD"))
        assertEquals("€", Currencies.short("EUR"))
        assertEquals("£", Currencies.short("GBP"))
        assertEquals("¥", Currencies.short("JPY"))
        assertEquals("ر.س", Currencies.short("SAR"))
        assertEquals("ر.ي", Currencies.short("YER"))
        assertEquals("د.ك", Currencies.short("KWD"))
        assertEquals("ل.ت", Currencies.short("TRY"))
        // A code the table does not know still reads as itself, never as an invented symbol.
        assertEquals("ZZZ", Currencies.short("ZZZ"))
    }
}
