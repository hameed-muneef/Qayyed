package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The per-currency decimal places, tested on their own: a currency with three decimals keeps its third digit through
 * parse, display and back, a currency with none never grows a decimals part, and two currencies in one book are totalled
 * each at its own scale rather than at a shared one.
 */
class CurrencyScaleTest {
    @Test fun theTableCarriesTheStandardExponents() {
        // The Gulf and Arab set the shop actually trades in, plus the two zero-decimal cases and the world currencies.
        for (c in listOf("KWD", "BHD", "OMR", "JOD", "TND", "IQD", "LYD")) assertEquals(3, Currencies.exponent(c), c)
        for (c in listOf("YER", "EGP", "SAR", "AED", "QAR", "USD", "EUR", "GBP", "MAD", "DZD")) assertEquals(2, Currencies.exponent(c), c)
        for (c in listOf("JPY", "KRW")) assertEquals(0, Currencies.exponent(c), c)
        // A code the table does not know is read as hundredths, the rule every amount in the app was written under, and
        // it is still a code: nothing silently invents a name or a symbol for it.
        assertEquals(Currencies.DEFAULT_EXPONENT, Currencies.exponent("ZZZ"))
        assertEquals(1_000L, Currencies.scale(3))
    }

    @Test fun everyCodeInTheTableHasANameAndAShortSymbol() {
        assertTrue(Currencies.codes.size > 50, "the table covers the Gulf and Arab set and the world currencies")
        for (code in Currencies.codes) {
            assertTrue(Currencies.nameAr(code).isNotBlank(), "$code has no Arabic name")
            assertTrue(Currencies.short(code).isNotBlank(), "$code has no short symbol")
            assertTrue(code.length == 3 && code == code.uppercase(), "$code is not an ISO-shaped code")
        }
    }

    @Test fun aThreeDecimalAmountKeepsItsThirdDigitThroughParseAndDisplay() {
        // 1.234 dinar is 1234 fils. A build that read it at two decimals would show 12.34, a hundredfold error.
        val m = assertNotNull(Minor.parse("1.234", Currencies.exponent("KWD")))
        assertEquals(1234L, m.units)
        assertEquals("1.234", m.display(Currencies.exponent("KWD")))
        assertEquals("1.234", amountText(m.units, "KWD"))
        assertEquals("1.234", amountText(m.units, "KWD", grouped = false))
        // Grouping is about the whole part only, and the fraction keeps all three digits.
        assertEquals("1,234.567", amountText(1_234_567L, "KWD"))
        assertEquals("1234.567", amountText(1_234_567L, "KWD", grouped = false))
        // A whole dinar is still whole, and a bare "12" is twelve whole units, not twelve fils.
        assertEquals("12", amountText(12_000L, "KWD"))
        assertEquals("12", amountText(12_000L, "KWD", grouped = false))
        assertEquals(12_000L, assertNotNull(Minor.parse("12", 3)).units)
        // And it comes back out of the text it went into, digit for digit.
        assertEquals(1234L, assertNotNull(Minor.parse(amountText(1234L, "KWD", grouped = false), 3)).units)
    }

    @Test fun aFourthDecimalIsRefusedRatherThanDropped() {
        // More decimals than the currency has is a typed mistake, not a value to round away.
        assertNull(Minor.parse("1.2345", 3))
        assertNull(Minor.parse("1.234", 2))
        assertNull(Minor.parse("0.5", 0))
    }

    @Test fun aZeroDecimalAmountNeverGrowsADecimalsPart() {
        assertEquals(500L, assertNotNull(Minor.parse("500", 0)).units)
        assertEquals("500", amountText(500L, 0))
        assertEquals("1,234,567", amountText(1_234_567L, "JPY"))
        assertEquals("1234567", amountText(1_234_567L, "JPY", grouped = false))
        // No value at exponent 0 can produce a fraction, whatever the integer is.
        for (v in listOf(0L, 1L, 5L, 99L, 100L, 123_456_789L, -7L)) {
            assertTrue(!amountText(v, 0).contains("."), "exponent 0 printed a fraction for $v")
            assertTrue(!Minor.parse(v.toString(), 0).toString().contains("."), "exponent 0 parsed to a fraction for $v")
        }
    }

    @Test fun hasFractionFollowsTheCurrencyNotAHardCodedHundred() {
        assertTrue(hasFraction(1234L, "KWD"))
        assertTrue(!hasFraction(1000L, "KWD")) // 1.000 dinar is one whole dinar
        assertTrue(hasFraction(5L, "YER"))
        assertTrue(!hasFraction(500L, "JPY"))
        // A currency with no minor unit has no fraction to show: every amount in it is whole by definition.
        assertTrue(!hasFraction(1L, "JPY"))
        assertTrue(!hasFraction(999L, "JPY"))
    }

    @Test fun aMixedBookTotalsEachCurrencyAtItsOwnScale() {
        // A Kuwaiti dinar at a rate of 500 YER, a riyal at 1, and a yen at 3 YER: each converts with its own exponent, so
        // 1.234 KWD = 617.00 YER and 100 JPY = 300.00 YER. One shared exponent would have made the dinar row 10x too small.
        val r = FxEstimate.total(
            base = "YER",
            amounts = listOf("KWD" to 1234L, "YER" to 10_000L, "JPY" to 100L),
            rates = mapOf("KWD" to 500L * FxEstimate.SCALE, "JPY" to 3L * FxEstimate.SCALE),
        )
        assertEquals(emptyList(), r.missing)
        assertEquals(10_000L + 61_700L + 30_000L, r.totalMinor)
    }

    @Test fun theLedgerKeepsTwoCurrenciesApartAtTheirOwnScales() {
        // The book never adds two currencies: each balance is in its own unit, so a dinar balance and a riyal balance can
        // sit in the same book without either being rescaled to the other.
        val dinar = AccountKey("p1", Side.RECEIVABLE, "KWD")
        val riyal = AccountKey("p1", Side.RECEIVABLE, "YER")
        val entries = listOf(
            Entry("e1", EntryType.DEBT, dinar, Minor(1234), 1234L, "2026-01-01"),
            Entry("e2", EntryType.DEBT, riyal, Minor(123_400), 123_400L, "2026-01-01"),
        )
        val view = Ledger.ofStoredEntries(setOf("KWD", "YER"), entries)
        assertEquals(1234L, view.balance(dinar))
        assertEquals(123_400L, view.balance(riyal))
        // Each one prints at its own scale: the same-shaped integers are different money.
        assertEquals("1.234", amountText(view.balance(dinar), "KWD"))
        assertEquals("1,234", amountText(view.balance(riyal), "YER"))
    }
}
