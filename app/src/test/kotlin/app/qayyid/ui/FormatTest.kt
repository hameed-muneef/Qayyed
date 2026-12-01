package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Amount text shown to the user: Western digits (OD-19), two decimals, thousands commas, wrapped as one left-to-right unit. Plain JVM. */
class FormatTest {
    private val lri = "\u2066"
    private val pdi = "\u2069"
    private fun bare(s: String) = s.replace(lri, "").replace(pdi, "")

    @Test fun twoDecimalsAndThousandsSeparators() {
        assertEquals("0", bare(formatMinor(0)))
        assertEquals("0.05", bare(formatMinor(5)))
        assertEquals("1", bare(formatMinor(100)))
        assertEquals("12.50", bare(formatMinor(1_250)))
        assertEquals("999.99", bare(formatMinor(99_999)))
        assertEquals("1,000", bare(formatMinor(100_000)))
        assertEquals("1,234,567.89", bare(formatMinor(123_456_789)))
    }

    @Test fun bigYerAmountsKeepGrouping() {
        assertEquals("100,000,000,000", bare(formatMinor(10_000_000_000_000L)))
        assertEquals("85,000", bare(formatMinor(8_500_000)))
    }

    @Test fun negativeAmountsKeepTheMinusInsideTheUnit() {
        val s = formatMinor(-250_00)
        assertTrue(s.startsWith(lri) && s.endsWith(pdi))
        assertEquals("-250", bare(s))
        assertEquals("-250.25", bare(formatMinor(-250_25)))
    }

    @Test fun digitsAreAlwaysWestern() {
        for (v in listOf(0L, 5L, 123_456_789L, -99L, 10_000_000_000_000L)) {
            val s = bare(formatMinor(v))
            assertTrue(s, s.none { it in '\u0660'..'\u0669' || it in '\u06F0'..'\u06F9' })
            assertTrue(s, s.all { it.isDigit() && it in '0'..'9' || it in ",.-" })
        }
    }

    @Test fun moneyWithCurrencyIsOneIsolatedUnitAndSignedOnRequest() {
        val plain = formatMoney(1_250_00, "YER")
        assertTrue(plain.startsWith(lri) && plain.endsWith(pdi))
        assertEquals("1,250 ر.ي", bare(plain))
        assertEquals("+1,250 ر.ي", bare(formatMoney(1_250_00, "YER", signed = true)))
        assertEquals("-1,250 ر.ي", bare(formatMoney(-1_250_00, "YER", signed = true)))
        assertEquals("-5 ر.س", bare(formatMoney(-500, "SAR")))
        assertEquals("1,250.50 ر.ي", bare(formatMoney(1_250_50, "YER")))
    }

    @Test fun typedAmountsGroupAsTheUserTypes() {
        assertEquals("0", groupTyped(""))
        assertEquals("1,234", groupTyped("1234"))
        assertEquals("1,234,567.5", groupTyped("1234567.5"))
        assertEquals("12.", groupTyped("12."))
    }

    @Test fun typedAmountsParseToMinorUnitsWithoutRounding() {
        assertEquals(1250L, parseAmount("12.5"))
        assertEquals(1205L, parseAmount("12.05"))
        assertEquals(1200L, parseAmount("12."))
        assertEquals(1234L, parseAmount("12.345")) // extra decimals are cut by the pad, never rounded up
        assertEquals(5L, parseAmount(".05"))
        assertNull(parseAmount(""))
        assertNull(parseAmount("."))
        assertNull(parseAmount("1.2.3"))
        // The field keeps what was typed up to fifteen whole digits, so twelve digits parse; the cap is enforced on save.
        assertEquals(12_345_678_901_200L, parseAmount("123456789012"))
        assertNull(parseAmount("1234567890123456")) // sixteen whole digits is past what the field keeps
    }
}
