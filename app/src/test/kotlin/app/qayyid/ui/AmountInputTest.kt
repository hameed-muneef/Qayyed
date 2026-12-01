package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text a person types or pastes into an amount field (sanitizeAmountInput) and the signed money text (formatMoneySigned).
 * Plain JVM. Expected values were worked out by hand and with a line-by-line port of the function, not by running Gradle.
 */
class AmountInputTest {
    private val lri = "\u2066"
    private val pdi = "\u2069"
    private fun bare(s: String) = s.replace(lri, "").replace(pdi, "")

    @Test fun westernArabicIndicAndPersianDigitsAreTheSame() {
        assertEquals("12", sanitizeAmountInput("12"))
        assertEquals("12", sanitizeAmountInput("\u0661\u0662"))      // ١٢
        assertEquals("12", sanitizeAmountInput("\u06F1\u06F2"))      // ۱۲
        assertEquals("12.50", sanitizeAmountInput("\u0661\u0662\u066B\u0665\u0660")) // ١٢٫٥٠ with the Arabic decimal mark
    }

    @Test fun leadingZerosCollapseAndABareDotGetsAZero() {
        assertEquals("0", sanitizeAmountInput("00"))
        assertEquals("7", sanitizeAmountInput("007"))
        assertEquals("0.", sanitizeAmountInput("0."))
        assertEquals("0.5", sanitizeAmountInput(".5"))
        assertEquals("0.5", sanitizeAmountInput("0000.5"))
        assertEquals("", sanitizeAmountInput(""))
    }

    /**
     * A typed amount is never reinterpreted: the field keeps what the person typed up to fifteen whole digits, and the ledger cap
     * is enforced when the entry is saved (AmountTooLarge), not by silently dropping digits here.
     */
    @Test fun wholeDigitsAreKeptSoATypedAmountIsNeverReinterpreted() {
        assertEquals("123456789012", sanitizeAmountInput("123456789012"))
        assertEquals("100000000000", sanitizeAmountInput("100000000000"))        // exactly the ledger cap of 10^13 minor units
        assertEquals("100000000001", sanitizeAmountInput("100000000001"))        // one above it
        assertEquals("12345678901234", sanitizeAmountInput("12345678901234"))    // fourteen digits, kept in full
        assertEquals("123456789012345", sanitizeAmountInput("1234567890123456")) // sixteen are cut at fifteen, far above the cap
        assertEquals("99999999999.99", sanitizeAmountInput("99999999999.999"))
        assertEquals("12.34", sanitizeAmountInput("12.345"))
        assertEquals(10_000_000_000_000L, parseAmount(sanitizeAmountInput("100000000000")))
        assertEquals(app.qayyid.domain.Ledger.MAX_UNITS, parseAmount(sanitizeAmountInput("100000000000")))
        assertEquals(10_000_000_000_100L, parseAmount(sanitizeAmountInput("100000000001")))  // 100,000,000,001.00, one above the cap
        assertEquals(1_234_567_890_123_400L, parseAmount(sanitizeAmountInput("12345678901234")))
        assertEquals(9_999_999_999_999L, parseAmount(sanitizeAmountInput("99999999999.99")))
    }

    @Test fun spacesLettersAndThousandsMarksAreDropped() {
        assertEquals("12", sanitizeAmountInput("  1 2 "))
        assertEquals("12", sanitizeAmountInput("abc1b2"))
        assertEquals("12500", sanitizeAmountInput("12\u066C500")) // ٬ Arabic thousands mark
        assertEquals("1234.56", sanitizeAmountInput("1,234.56"))
    }

    /**
     * CURRENT BEHAVIOUR, shown so that a decision is visible, not as a wish: a pasted sign is dropped, a decimal comma
     * is read as a thousands mark, and a second dot is ignored while its digits carry on. If Hameed decides otherwise,
     * change the function and these three lines together.
     */
    @Test fun currentBehaviour_signCommaAndSecondDot() {
        assertEquals("50", sanitizeAmountInput("-50"))
        assertEquals("125", sanitizeAmountInput("12,5"))
        assertEquals("1.23", sanitizeAmountInput("1.2.3"))
    }

    @Test fun sanitisedTextAlwaysParsesOrIsEmptyOrEndsInADot() {
        for (raw in listOf("", "0", "0.", "12.5", "\u0661\u0662", "99999999999.99", "1.2.3", "-50", "12,5")) {
            val s = sanitizeAmountInput(raw)
            if (s.isNotEmpty()) assertTrue("'$s' from '$raw'", parseAmount(s) != null)
        }
        assertNull(parseAmount(""))
    }

    @Test fun signedMoneyKeepsTheSignInsideTheNumbersUnit() {
        val p = formatMoneySigned(1_250_00, "YER", "+")
        assertTrue(p.startsWith(lri) && p.endsWith(pdi))
        assertEquals(1, p.count { it == '\u2066' })   // one isolate only: the sign is not outside it
        assertEquals("+1,250 \u0631.\u064A", bare(p))
        assertEquals("\u22121,250 \u0631.\u064A", bare(formatMoneySigned(1_250_00, "YER", "\u2212")))
        assertEquals("+98,765,432,100 \u0631.\u0633", bare(formatMoneySigned(98_765_432_100_00L, "SAR", "+")))
        assertEquals("+5 \u0631.\u0633", bare(formatMoneySigned(-500, "SAR", "+")))  // the sign argument decides, the value's own sign is dropped
    }

    @Test fun largestLongStillFormats() {
        assertEquals("92,233,720,368,547,758.07", bare(formatMinor(Long.MAX_VALUE)))
    }
}
