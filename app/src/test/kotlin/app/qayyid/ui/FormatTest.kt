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

    @Test fun aMarginWithNoIncomeIsNotAShareOfAnything() {
        // Expenses and no income: the cashbook used to print «عجز 100%», a share of an income that does not exist.
        assertNull(marginPctOf(incomeMinor = 0L, netMinor = -500_000L))
        assertEquals(25, marginPctOf(incomeMinor = 400_000L, netMinor = 100_000L))
        assertEquals(-50, marginPctOf(incomeMinor = 400_000L, netMinor = -200_000L))
        assertEquals(0, marginPctOf(incomeMinor = 400_000L, netMinor = 0L))
    }

    @Test fun twoDecimalsAndThousandsSeparators() {
        assertEquals("0", bare(formatMinor(0, "YER")))
        assertEquals("0.05", bare(formatMinor(5, "YER")))
        assertEquals("1", bare(formatMinor(100, "YER")))
        assertEquals("12.50", bare(formatMinor(1_250, "YER")))
        assertEquals("999.99", bare(formatMinor(99_999, "YER")))
        assertEquals("1,000", bare(formatMinor(100_000, "YER")))
        assertEquals("1,234,567.89", bare(formatMinor(123_456_789, "YER")))
    }

    /**
     * The money the shop holds for a party, on the collection card and on the reminders card (one function draws both): it
     * is a balance the shop holds, so it says «رصيد». It said «دين عنده» — the opposite of the truth — because a positive
     * magnitude went through the receivable row word. The owner approved the fix on 10 Dec.
     */
    @Test fun aReminderCarriesEachAmountAtItsOwnScale() {
        // The reminder sentence passes every amount with its own currency, so a dinar is thousandths and a yen is whole.
        // Nothing else in the suite pins this for a non-2-decimal currency, and a regression here would print 1,234 KWD
        // where the merchant meant 1.234 - the tenfold error in the one message a customer reads.
        val one = reminderMessageText("سالم", 1234L, "KWD")
        assertTrue("a dinar keeps its third digit: " + one, one.contains("1.234"))
        assertTrue("and its own symbol: " + one, one.contains("د.ك"))
        assertTrue("and never the hundredths reading: " + one, !one.contains("12.34"))
        val yen = reminderMessageText("سالم", 500L, "JPY")
        assertTrue("a yen has no fraction: " + yen, yen.contains("500 ¥"))
        assertTrue("and never a hundredths reading: " + yen, !yen.contains("5.00"))
        // Two currencies in one reminder, each at its own scale.
        val both = reminderMessageTextFor("سالم", listOf("KWD" to 1234L, "JPY" to 500L))
        assertTrue("both figures, each at its own scale: " + both, both.contains("1.234") && both.contains("500"))
        assertTrue("and no hundredths reading anywhere: " + both, !both.contains("12.34"))
    }

    @Test fun theHeldLineSaysBalanceAndNotDebt() {
        for (held in listOf(400L, 3_000L, 40_000L)) {
            val text = heldCreditText(held, "YER")
            assertEquals("held " + held, "رصيد " + formatMinor(held, "YER"), text)
            assertTrue("held " + held + " must not say he owes it: " + text, !text.contains("دين عنده"))
        }
        // The personal book is unchanged: what the shop holds there is what that party is owed.
        assertEquals(app.qayyid.P.partyCreditor + " " + formatMinor(400L, "YER"), heldCreditText(400L, "YER", personal = true))
        // Zero carries no word, in either book.
        assertEquals(formatMinor(0L, "YER"), heldCreditText(0L, "YER"))
        assertEquals(formatMinor(0L, "YER"), heldCreditText(0L, "YER", personal = true))
    }

    @Test fun bigYerAmountsKeepGrouping() {
        assertEquals("100,000,000,000", bare(formatMinor(10_000_000_000_000L, "YER")))
        assertEquals("85,000", bare(formatMinor(8_500_000, "YER")))
    }

    @Test fun negativeAmountsKeepTheMinusInsideTheUnit() {
        val s = formatMinor(-250_00, "YER")
        assertTrue(s.startsWith(lri) && s.endsWith(pdi))
        assertEquals("-250", bare(s))
        assertEquals("-250.25", bare(formatMinor(-250_25, "YER")))
    }

    @Test fun digitsAreAlwaysWestern() {
        for (v in listOf(0L, 5L, 123_456_789L, -99L, 10_000_000_000_000L)) {
            val s = bare(formatMinor(v, "YER"))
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
        assertEquals(1250L, parseAmount("12.5", "YER"))
        assertEquals(1205L, parseAmount("12.05", "YER"))
        assertEquals(1200L, parseAmount("12.", "YER"))
        // A third decimal in a two-decimal currency is a typed mistake, and it is refused rather than cut: dropping the
        // digit would quietly change the amount. The field stops it at the second decimal as it is typed; this is the
        // last line, for text that reached the parser another way.
        assertNull(parseAmount("12.345", "YER"))
        assertEquals(5L, parseAmount(".05", "YER"))
        assertNull(parseAmount("", "YER"))
        assertNull(parseAmount(".", "YER"))
        assertNull(parseAmount("1.2.3", "YER"))
        // The field keeps what was typed up to fifteen whole digits, so twelve digits parse; the cap is enforced on save.
        assertEquals(12_345_678_901_200L, parseAmount("123456789012", "YER"))
        assertNull(parseAmount("1234567890123456", "YER")) // sixteen whole digits is past what the field keeps
    }

    @Test fun aRawAmountFromAnUnsantitisedFieldIsRefusedInsteadOfThrowing() {
        // The wallet deposit field took its text raw, so a grouping separator, Arabic-Indic digits or a space reached parseAmount from a
        // button handler with nothing catching it. It now refuses them; the field sanitises, so they never get here from a pad-less field.
        // A grouped figure is now well formed and parses: the field groups as it is typed, so refusing every comma would refuse
        // what the field itself shows. What is refused is grouping that is not grouping ("12,5", "1,23") and a space, which is
        // not a thousands mark here. Flagged as a changed assertion: the rule changed on purpose, the refusal is still pinned.
        assertEquals(100_000L, parseAmount("1,000", "YER"))
        assertNull(parseAmount("12,5", "YER"))
        assertNull(parseAmount("1,23", "YER"))
        assertNull(parseAmount("1 000", "YER"))
        // Arabic-Indic digits are NOT a refusal: Kotlin's toLongOrNull reads any Unicode decimal digit, so a keyboard that types them
        // already parsed before this change and still does. Asserted so nobody "fixes" that into a refusal by accident.
        assertEquals(100_000L, parseAmount("\u0661\u0660\u0660\u0660", "YER"))
        assertNull(parseAmount("1.2.3", "YER"))
        assertNull(parseAmount("12.345", "YER")) // a third decimal is refused, not cut
    }

    @Test fun anArabicDecimalMarkAndThousandsSeparatorAreReadAsOneNumber() {
        // An Arabic keyboard does not type "." for a decimal: it types U+066B (٫), and for thousands U+066C (٬). "١٢٫٥٠" has no dot in it at
        // all, so the split saw one part and the whole text went to toLongOrNull, which refuses U+066B: the amount read as "not a number".
        assertEquals(1250L, parseAmount("\u0661\u0662\u066B\u0665\u0660", "YER"))          // ١٢٫٥٠
        assertEquals(1250L, parseAmount("12\u066B50", "YER"))                                  // 12٫50, Latin digits with the Arabic mark
        // The thousands separator is dropped the way the amount field drops it, so it never reaches the number. The ASCII
        // comma is dropped too: the field now groups with it as the person types (groupedAmountInput), so the figure the
        // field shows has to read back as itself.
        assertEquals(123_400L, parseAmount("1,234", "YER"))                                   // 1,234 as the field shows it
        assertEquals(123_400L, parseAmount("\u0661\u066C\u0662\u0663\u0664", "YER"))       // ١٬٢٣٤
        assertEquals(123_400L, parseAmount("1\u066C234", "YER"))                               // 1٬234
        // Grouping has to be real grouping: the separator sits after three digits, not four. A figure that groups wrongly
        // is refused (see the next test), which is why this one is written the way a person writes it.
        assertEquals(123_456_700L, parseAmount("\u0661\u066C\u0662\u0663\u0664\u066C\u0665\u0666\u0667", "YER")) // ١٬٢٣٤٬٥٦٧ = 1,234,567
    }

    /**
     * A separator that is not thousands grouping is a malformed figure, refused rather than read as a different amount: a
     * pasted "12,5" is not 125, and a figure grouped wrongly is not quietly repaired. The whole-part cap cannot be widened
     * with separators either.
     */
    @Test fun aSeparatorThatIsNotGroupingIsRefused() {
        assertNull(parseAmount("12,5", "YER"))       // a decimal comma is not a thousands mark
        assertNull(parseAmount("1,2345", "YER"))     // a last group of four
        assertNull(parseAmount("1234,567", "YER"))   // a first group of four
        assertNull(parseAmount(",123", "YER"))
        assertNull(parseAmount("1,234,", "YER"))
        assertNull(parseAmount("1,,234", "YER"))
        assertNull(parseAmount("12.5,0", "YER"))     // a separator inside the fraction
        assertNull(parseAmount("\u0661\u0662\u0663\u0664\u066C\u0665\u0666\u0667", "YER")) // the Arabic mark, same rule
        // Real grouping still reads, in both scripts.
        assertEquals(123_400L, parseAmount("1,234", "YER"))
        assertEquals(123_456_700L, parseAmount("1,234,567", "YER"))
        assertEquals(123_456_700L, parseAmount("\u0661\u066C\u0662\u0663\u0664\u066C\u0665\u0666\u0667", "YER"))
        // Fifteen whole digits are the cap, and separators cannot buy a sixteenth.
        assertEquals(12_345_678_901_234_500L, parseAmount("123,456,789,012,345", "YER"))
        assertNull(parseAmount("1,234,567,890,123,456", "YER"))
    }

    /**
     * A per-currency net row states its direction in a word, never in a minus sign: the card's header already says
     * «الصافي عليك» or «الصافي لك», so a signed figure under it states the debt twice, and a bare positive figure beside it
     * reads as though it stood the same way.
     */
    @Test fun aNetRowCarriesItsDirectionInAWordNotASign() {
        assertEquals(app.qayyid.S.splitOwedToMe, netRowWord(40_000L))
        assertEquals(app.qayyid.S.splitIOwe, netRowWord(-40_000L))
        assertEquals("", netRowWord(0L))
        for (v in listOf(40_000L, -40_000L)) {
            val caption = netRowCaption(v, "ر.ي")
            assertTrue("a net row caption carries a sign: $caption", !caption.contains("-"))
            assertTrue("a net row caption lost its currency: $caption", caption.contains("ر.ي"))
        }
        assertEquals("ر.ي", netRowCaption(0L, "ر.ي"))
    }

    /** The picker shows the balance the person stands in most, not whichever currency came first. */
    @Test fun thePickerShowsTheLargestBalanceOfTheCurrencies() {
        assertEquals("USD" to 90_000L, largestBalanceRow(listOf("YER" to 10_000L, "USD" to 90_000L)))
        assertEquals("YER" to -100_000L, largestBalanceRow(listOf("YER" to -100_000L, "USD" to 90_000L)))
        assertNull(largestBalanceRow(listOf("YER" to 0L, "USD" to 0L)))
        assertNull(largestBalanceRow(emptyList()))
        // A tie keeps the order it was given, so the row does not jump between two equal balances.
        assertEquals("YER" to 5_000L, largestBalanceRow(listOf("YER" to 5_000L, "USD" to -5_000L)))
    }

    @Test fun whatTheFieldShowsReadsBackAsTheSameAmount() {
        // The amount field hands parseAmount the digits the person typed, never a grouped figure, so these are the values
        // whose shown form is the same digits and the round trip has to hold for them exactly.
        for (v in listOf(0L, 5L, 50L, 100L, 1_250L, 12_345L, 99_999L)) {
            val shown = bare(formatMinor(v, "YER"))
            assertEquals("$v shown as \"$shown\" must read back as itself", v, parseAmount(shown, "YER"))
        }
        // Above that the figure is grouped for reading, and the field groups as it is typed, so the shown form reads back
        // as itself. This used to be a refusal; the field now produces exactly this string, so it has to parse.
        assertEquals("1,000", bare(formatMinor(100_000L, "YER")))
        assertEquals(100_000L, parseAmount("1,000", "YER"))
    }
}
