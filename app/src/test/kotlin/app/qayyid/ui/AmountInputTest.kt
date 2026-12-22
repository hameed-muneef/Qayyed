package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals("12", sanitizeAmountInput("12", "YER"))
        assertEquals("12", sanitizeAmountInput("\u0661\u0662", "YER"))      // ١٢
        assertEquals("12", sanitizeAmountInput("\u06F1\u06F2", "YER"))      // ۱۲
        assertEquals("12.50", sanitizeAmountInput("\u0661\u0662\u066B\u0665\u0660", "YER")) // ١٢٫٥٠ with the Arabic decimal mark
    }

    @Test fun leadingZerosCollapseAndABareDotGetsAZero() {
        assertEquals("0", sanitizeAmountInput("00", "YER"))
        assertEquals("7", sanitizeAmountInput("007", "YER"))
        assertEquals("0.", sanitizeAmountInput("0.", "YER"))
        assertEquals("0.5", sanitizeAmountInput(".5", "YER"))
        assertEquals("0.5", sanitizeAmountInput("0000.5", "YER"))
        assertEquals("", sanitizeAmountInput("", "YER"))
    }

    /**
     * A typed amount is never reinterpreted: the field keeps what the person typed up to fifteen whole digits, and the ledger cap
     * is enforced when the entry is saved (AmountTooLarge), not by silently dropping digits here.
     */
    @Test fun wholeDigitsAreKeptSoATypedAmountIsNeverReinterpreted() {
        assertEquals("123456789012", sanitizeAmountInput("123456789012", "YER"))
        assertEquals("100000000000", sanitizeAmountInput("100000000000", "YER"))        // exactly the ledger cap of 10^13 minor units
        assertEquals("100000000001", sanitizeAmountInput("100000000001", "YER"))        // one above it
        assertEquals("12345678901234", sanitizeAmountInput("12345678901234", "YER"))    // fourteen digits, kept in full
        assertEquals("123456789012345", sanitizeAmountInput("1234567890123456", "YER")) // sixteen are cut at fifteen, far above the cap
        assertEquals("99999999999.99", sanitizeAmountInput("99999999999.999", "YER"))
        assertEquals("12.34", sanitizeAmountInput("12.345", "YER"))
        assertEquals(10_000_000_000_000L, parseAmount(sanitizeAmountInput("100000000000", "YER"), "YER"))
        assertEquals(app.qayyid.domain.Ledger.MAX_UNITS, parseAmount(sanitizeAmountInput("100000000000", "YER"), "YER"))
        assertEquals(10_000_000_000_100L, parseAmount(sanitizeAmountInput("100000000001", "YER"), "YER"))  // 100,000,000,001.00, one above the cap
        assertEquals(1_234_567_890_123_400L, parseAmount(sanitizeAmountInput("12345678901234", "YER"), "YER"))
        assertEquals(9_999_999_999_999L, parseAmount(sanitizeAmountInput("99999999999.99", "YER"), "YER"))
    }

    @Test fun spacesLettersAndThousandsMarksAreDropped() {
        assertEquals("12", sanitizeAmountInput("  1 2 ", "YER"))
        assertEquals("12", sanitizeAmountInput("abc1b2", "YER"))
        assertEquals("12500", sanitizeAmountInput("12\u066C500", "YER")) // ٬ Arabic thousands mark
        assertEquals("1234.56", sanitizeAmountInput("1,234.56", "YER"))
    }

    /**
     * CURRENT BEHAVIOUR, shown so that a decision is visible, not as a wish: a pasted sign is dropped, a decimal comma
     * is read as a thousands mark, and a second dot is ignored while its digits carry on. If Hameed decides otherwise,
     * change the function and these three lines together.
     */
    @Test fun currentBehaviour_signCommaAndSecondDot() {
        assertEquals("50", sanitizeAmountInput("-50", "YER"))
        assertEquals("125", sanitizeAmountInput("12,5", "YER"))
        assertEquals("1.23", sanitizeAmountInput("1.2.3", "YER"))
    }

    @Test fun sanitisedTextAlwaysParsesOrIsEmptyOrEndsInADot() {
        for (raw in listOf("", "0", "0.", "12.5", "\u0661\u0662", "99999999999.99", "1.2.3", "-50", "12,5")) {
            val s = sanitizeAmountInput(raw, "YER")
            if (s.isNotEmpty()) assertTrue("'$s' from '$raw'", parseAmount(s, "YER") != null)
        }
        assertNull(parseAmount("", "YER"))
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
        assertEquals("92,233,720,368,547,758.07", bare(formatMinor(Long.MAX_VALUE, "YER")))
    }

    /** The field groups the whole part as it is typed, with the same comma the amounts are displayed with. */
    @Test fun theFieldGroupsTheWholePartAsItIsTyped() {
        assertEquals("999", groupAmountInput("999"))
        assertEquals("1,234", groupAmountInput("1234"))
        assertEquals("1,234,567", groupAmountInput("1234567"))
        assertEquals("12,345.5", groupAmountInput("12345.5"))
        assertEquals("0.50", groupAmountInput("0.50"))
        assertEquals("", groupAmountInput(""))
    }

    /** A comma is inserted behind the caret as the digits grow, so the caret has to move with the text, not to the end. */
    @Test fun theCaretKeepsItsPlaceWhenACommaIsInserted() {
        // Typed at the end: the caret ends up after the last digit, not before it.
        assertEquals(GroupedAmount("1,234", 5), groupedAmountInput("1234", "YER", 4))
        // Editing after the first digit of a grouped figure keeps the caret right after that digit.
        assertEquals(GroupedAmount("1,234", 1), groupedAmountInput("1,234", "YER", 2))
        // A pasted grouped value is cleaned and regrouped, and its commas are not counted as digits.
        assertEquals("1,234,567.89", groupedAmountInput("1,234,567.89", "YER", 13).text)
        // Pasting without separators produces the same text as typing it.
        assertEquals("1,234,567.89", groupedAmountInput("1234567.89", "YER", 10).text)
    }

    /**
     * The keystroke sequence, not the sanitiser alone: typing the decimal point first inserted a leading zero while the
     * caret was counted in raw characters, so the caret landed between the zero and the point and the next digit went in
     * front of it. An intended 0.50 was saved as 5.00. Each step here is one keystroke through the same function the three
     * amount fields call.
     */
    @Test fun aDecimalPointTypedFirstKeepsTheDigitsAfterIt() {
        fun typed(keys: String, currency: String): String {
            // The field's value is what the keyboard left; the grouping is drawn over it, so the reading is the grouped figure.
            var value = ""
            var caret = 0
            for (k in keys) {
                val raw = value.substring(0, caret) + k + value.substring(caret)
                if (refusesAmountChange(value, raw, currency)) continue
                value = raw
                caret += 1
            }
            return groupAmountInput(sanitizeAmountInput(value, currency))
        }
        assertEquals("0.50", typed(".50", "YER"))    // two decimals
        assertEquals("0.505", typed(".505", "KWD"))  // three decimals
        assertEquals("505", typed(".505", "JPY"))    // no decimals: the point is refused, the digits are whole yen
        assertEquals("0.5", typed("0.5", "YER"))
        assertEquals("1,234", typed("1234", "YER"))
        assertEquals("12,345.6", typed("12345.6", "YER"))
    }

    /** A restored field puts the caret back where it was, clamped to the text that came back, never at zero. */
    @Test fun aRestoredFieldDoesNotPutTheCaretAtZero() {
        assertEquals(5, restoredCaretOffset(-1, 5))   // nothing saved: the end of the amount
        assertEquals(2, restoredCaretOffset(2, 5))    // saved: kept where it was
        assertEquals(5, restoredCaretOffset(9, 5))    // clamped to the restored text
        assertEquals(0, restoredCaretOffset(4, 0))    // an empty field has one place for the caret
    }

    /**
     * The keystroke half of the rule, which used to be a silent cut: a typed separator that does not group and a typed digit
     * past the currency's decimals are refused, so the field keeps what he typed and he can fix it. A deletion is still allowed.
     */
    @Test fun aTypedSeparatorOrAnExtraDecimalIsRefusedRatherThanCut() {
        // A typed comma that does not group: "12" + "," would read 12,5 as 125 after the sanitiser dropped it.
        assertTrue(refusesAmountChange("12", "12,", "YER"))
        // A rejected comma never becomes the previous field value. Deletion is allowed, then the field regroups it.
        assertFalse(refusesAmountChange("1,234", "1,23", "YER"))
        val afterDeletion = groupedAmountInput("1,23", "YER", 4).text
        assertEquals("123", afterDeletion)
        assertFalse(refusesAmountChange(afterDeletion, "1235", "YER"))
        // The app's own grouping is not something he types, but a comma that does group is allowed if it arrives.
        assertFalse(refusesAmountChange("1,23", "1,234", "YER"))
        // A digit past the currency's decimals: refused, not dropped.
        assertTrue(refusesAmountChange("0.50", "0.505", "YER"))
        assertFalse(refusesAmountChange("0.50", "0.505", "KWD"))   // three decimals are the dinar's own
        // Ordinary typing is untouched.
        assertFalse(refusesAmountChange("", "1", "YER"))
        // A value carrying its own commas (pasted, never inserted by the app any more) with a digit typed after the last
        // group reads "1,2345", which is not a well-grouped figure: refused with the separator's own sentence rather than
        // read as 12,345. Typed digits never reach this state - the value holds no commas the app put there.
        assertTrue(refusesAmountChange("1,234", "1,2345", "YER"))
        assertFalse(refusesAmountChange("1234", "12345", "YER"))
        assertFalse(refusesAmountChange("0.5", "0.50", "YER"))
        // A deletion is always allowed.
        assertFalse(refusesAmountChange("0.505", "0.50", "YER"))
        // A decimal point in a zero-decimal currency: refused, so the field keeps 12 and the merchant sees the point did not
        // land. It used to be accepted and then dropped by the sanitiser, and the next digit joined the whole part, so 1, 2,
        // point, 5 in JPY read 125 and saved 125 (campaign failure, 13 Dec 2026). The paste path refused "12.5" all along.
        for (zero in listOf("JPY", "KRW", "VND", "CLP", "UGX", "ISK", "DJF", "KMF", "XOF", "XAF")) {
            assertTrue("a typed point in " + zero + " must be refused", refusesAmountChange("12", "12.", zero))
            assertTrue("a typed Arabic point in " + zero + " must be refused", refusesAmountChange("12", "12\u066B", zero))
            assertTrue("a pasted fraction in " + zero + " must be refused", refusesAmountChange("", "12.5", zero))
            assertEquals("nothing is dropped quietly in " + zero, "12", sanitizeAmountInput("12.", zero))
        }
        // A currency with decimals still takes its point.
        assertFalse(refusesAmountChange("12", "12.", "YER"))
        assertFalse(refusesAmountChange("12", "12.", "KWD"))
        // A paste is still the paste rule, unchanged.
        assertTrue(refusesAmountChange("", "12,5", "YER"))
        assertTrue(refusesAmountChange("", "1,234.567", "YER"))
    }

    /**
     * The rule asks what the text became, not how it got there (main's refinement, 22 Dec 2026). The old paste rules inferred
     * a paste from net text growth, so a replacement that kept the length - select all, type «12,5» - slipped past every one
     * of them, and an IME that delivers a paste as separate keystrokes took the typing path instead.
     */
    @Test fun aReplacementThatCannotBeReadIsRefusedWhateverItsLength() {
        // A selection replaced with a figure the sanitiser would read as a different number, at the same length as it replaced.
        assertTrue(refusesAmountChange("1,234", "12,5", "YER"))
        assertEquals(AmountRefusal.SEPARATOR, amountRefusal("1,234", "12,5", "YER"))
        // Replacing a selection with a figure carrying more decimals than the currency has.
        assertTrue(refusesAmountChange("1,234", "1.2345", "YER"))
        assertEquals(AmountRefusal.FRACTION, amountRefusal("1,234", "1.2345", "YER"))
        // A replacement that is readable is accepted, shorter, longer or the same length.
        assertFalse(refusesAmountChange("1,234", "125", "YER"))
        assertFalse(refusesAmountChange("1,234", "12345", "YER"))
        assertFalse(refusesAmountChange("1,234", "1,500", "YER"))
        // A letter, a space or a second point is something the sanitiser would delete, so it is refused and said instead.
        assertEquals(AmountRefusal.NOT_MONEY, amountRefusal("12", "12a", "YER"))
        assertEquals(AmountRefusal.NOT_MONEY, amountRefusal("12", "1 2", "YER"))
        assertEquals(AmountRefusal.NOT_MONEY, amountRefusal("1.2", "1.2.3", "YER"))
        // A dot in a currency with no decimals has its own sentence, not the generic one.
        assertEquals(AmountRefusal.NO_DECIMALS, amountRefusal("12", "12.5", "JPY"))
        // A paste delivered as separate keystrokes is the same rule: every step is judged on its result.
        assertTrue(refusesAmountChange("12", "12,", "YER"))
        assertTrue(refusesAmountChange("12", "12.5", "JPY"))
        assertFalse(refusesAmountChange("12", "12.5", "YER"))
    }

    /**
     * The fields' rule, now one rule for all of them: what would change the figure he typed, or make the sanitiser drop
     * something, is refused and said, and nothing he typed is deleted under his eyes (Hameed, 21 Dec 2026; unified across the
     * cashbox, the entry form and the wallet, 22 Dec 2026).
     */
    @Test fun theAmountFieldsRefuseWhatWouldChangeTheNumber() {
        // A thousands comma inside the whole part groups it and changes nothing: accepted, and the display regroups the digits.
        assertFalse(refusesAmountChange("1,000", "1,000,000", "YER"))
        assertFalse(refusesAmountChange("100", "1,000", "YER"))
        // A trailing comma is not a grouping, so it is refused and the separator's own sentence says why.
        assertTrue(refusesAmountChange("100", "100,", "YER"))
        assertEquals(AmountRefusal.SEPARATOR, amountRefusal("100", "100,", "YER"))
        // A dot where the currency has no decimals would have been deleted and the figure read as another number. JPY is the
        // zero-decimal currency this book offers; YER, the book's own, carries two.
        assertTrue(refusesAmountChange("100", "100.", "JPY"))
        assertTrue(refusesAmountChange("100", "100.0", "JPY"))
        assertFalse(refusesAmountChange("100", "100.", "YER"))
        // A third decimal in a two-decimal currency would have been dropped without a word.
        assertTrue(refusesAmountChange("100.00", "100.001", "YER"))
        assertFalse(refusesAmountChange("100.0", "100.01", "YER"))
        // A comma after the decimal point would have merged the fraction into the whole part.
        assertTrue(refusesAmountChange("12.5", "12.5,", "YER"))
        // A letter or a space would have been deleted under his eyes.
        assertTrue(refusesAmountChange("100", "100x", "YER"))
        assertTrue(refusesAmountChange("100", "100 ", "YER"))
        // A digit, an Arabic-Indic digit and a deletion are all fine.
        assertFalse(refusesAmountChange("100", "1000", "YER"))
        assertFalse(refusesAmountChange("100", "100\u0661", "YER"))
        assertFalse(refusesAmountChange("1,000", "100", "YER"))
        // A paste carrying a decimal point in a currency with none is refused whole rather than read as another figure.
        assertTrue(refusesAmountChange("100", "100.000", "JPY"))
    }

    /** The ledger's documented cap, refused at the field instead of only at save (S3a/S3b, 21 Dec 2026). */
    @Test fun aFigureAboveTheLedgerCapIsRefusedAtTheField() {
        assertEquals(10_000_000_000_000L, app.qayyid.domain.Ledger.MAX_UNITS)
        // The cap is in minor units: a two-decimal currency reaches it at 10^11 units, a zero-decimal one at 10^13.
        assertFalse(amountAboveLedgerLimit("1000000", "YER"))
        assertFalse(amountAboveLedgerLimit("100000000000", "YER"))      // exactly the cap
        assertTrue(amountAboveLedgerLimit("100000000001", "YER"))
        assertTrue(amountAboveLedgerLimit("10000000000000", "YER"))
        assertTrue(amountAboveLedgerLimit("99999999999999", "YER"))     // fourteen digits, above it
        // A billion he named is well inside it, which is why no size refusal may fire on a figure like that.
        assertFalse(amountAboveLedgerLimit("1000000000", "YER"))
        assertFalse(amountAboveLedgerLimit("1000000000", "USD"))
        assertFalse(amountAboveLedgerLimit("10000000000000", "JPY"))    // the cap itself, no decimals
        assertTrue(amountAboveLedgerLimit("10000000000001", "JPY"))
        // A figure the parser cannot read is not this rule's business.
        assertFalse(amountAboveLedgerLimit("", "YER"))
    }

    /**
     * The scaling guard: no currency has four decimals today, and the guard is here so that the day one does, a figure that
     * would wrap negative is refused instead of saved (Fateh's inventory, 21 Dec 2026).
     */
    @Test fun aWholePartThatWouldOverflowWhenScaledIsRefused() {
        assertEquals(999_999_999_999_999L, parseAmountForExponent("999999999999999", 0))
        assertNull(parseAmountForExponent("999999999999999", 4))
        assertEquals(100_000_000_000_000L, parseAmountForExponent("1000000000000", 2))
    }
}
