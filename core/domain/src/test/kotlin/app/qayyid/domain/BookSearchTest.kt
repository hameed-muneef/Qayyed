package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The search rule, on the shapes a merchant actually types. Everything here runs on a plain JVM: this is the part of search whose
 * correctness does not depend on a screen.
 */
class BookSearchTest {
    private fun record(
        id: String = "e1",
        party: String = "سالم أحمد",
        date: String = "2026-03-09",
        amount: Long = 125_000,
        currency: String = "YER",
        words: String = "",
    ) = BookSearch.Record(id, "p1", party, date, amount, currency, words)

    private fun q(s: String) = BookSearch.parse(s)

    // ---- text: the merchant's own words, through the same normalisation the people search uses ----

    @Test fun aWordInTheNoteFindsTheRecord() {
        assertTrue(BookSearch.matchesRecord(record(words = "بضاعة قماش"), q("قماش")))
        assertFalse(BookSearch.matchesRecord(record(words = "بضاعة قماش"), q("حديد")))
    }

    @Test fun arabicLetterFormsInTheNoteBehaveAsTheyDoInTheNameSearch() {
        assertTrue(BookSearch.matchesRecord(record(words = "إيجار المحل"), q("ايجار")), "alef without hamza finds alef with it")
        assertTrue(BookSearch.matchesRecord(record(words = "مصروف فاطمة"), q("فاطمه")), "a partial word finds it")
        assertTrue(BookSearch.matchesRecord(record(words = "مُحَمَّد"), q("محمد")), "diacritics do not hide the word")
    }

    @Test fun thePartysNameFindsHisRecordsToo() {
        assertTrue(BookSearch.matchesRecord(record(party = "عبدالله"), q("عبد الله")))
        assertTrue(BookSearch.matchesRecord(record(party = "عبد الله"), q("عبدالله")))
    }

    @Test fun anEmptyQueryIsNoFilterAtAll() {
        assertTrue(BookSearch.matchesRecord(record(), q("")))
        assertTrue(BookSearch.matchesRecord(record(), q("   ")))
    }

    // ---- amounts: exact, and written the way the merchant writes them ----

    @Test fun anAmountIsExactAndNotAContains() {
        val r = record(amount = 125_000) // 1,250.00 in a two-decimal currency
        assertTrue(BookSearch.matchesRecord(r, q("1250")), "1250 finds it")
        assertTrue(BookSearch.matchesRecord(r, q("1,250")), "1,250 finds it")
        assertTrue(BookSearch.matchesRecord(r, q("1,250.00")), "1,250.00 finds it")
        assertTrue(BookSearch.matchesRecord(r, q("1250.00")), "1250.00 finds it")
        assertTrue(BookSearch.matchesRecord(r, q("١٢٥٠")), "Arabic-Indic digits find it")
        assertFalse(BookSearch.matchesRecord(r, q("125")), "125 does not find 1,250")
        assertFalse(BookSearch.matchesRecord(r, q("250")), "250 does not find 1,250")
        assertFalse(BookSearch.matchesRecord(record(amount = 150_000), q("500")), "500 does not find 1,500")
        assertFalse(BookSearch.matchesRecord(record(amount = 1_500_000), q("500")), "500 does not find 15,000")
    }

    @Test fun theCurrencysOwnDecimalsDecideWhatAnAmountIs() {
        val noDecimals = BookSearch.Record("e1", "p1", "سالم", "2026-03-09", 1_250, "JPY", "")
        assertTrue(BookSearch.matchesRecord(noDecimals, q("1250")), "a currency with no minor unit reads 1250 as 1250")
        assertFalse(BookSearch.matchesRecord(noDecimals, q("12.50")), "and 12.50 is not a whole unit")
        val threeDecimals = BookSearch.Record("e2", "p1", "سالم", "2026-03-09", 1_234, "KWD", "")
        assertTrue(BookSearch.matchesRecord(threeDecimals, q("1.234")), "three decimals: 1.234 is 1234 minor")
        assertNull(BookSearch.amountOf(q("1.2340"), 3), "and 1.2340 carries more decimals than the currency has")
    }

    @Test fun aQueryWithMoreDecimalsThanTheCurrencyHasIsNotThatAmount() {
        assertNull(BookSearch.amountOf(q("12.345"), 2))
        assertEquals(1_234L, BookSearch.amountOf(q("12.34"), 2))
        assertEquals(1_200L, BookSearch.amountOf(q("12"), 2))
        assertEquals(1_230L, BookSearch.amountOf(q("12.3"), 2))
        assertEquals(12_345L, BookSearch.amountOf(q("12.345"), 3))
        assertNull(BookSearch.amountOf(q("سالم"), 2))
    }

    // ---- dates: both shapes the app itself prints ----

    @Test fun aDateInEitherShapeFindsTheDay() {
        val r = record(date = "2026-03-09")
        assertTrue(BookSearch.matchesRecord(r, q("2026-03-09")), "ISO")
        assertTrue(BookSearch.matchesRecord(r, q("9/3/2026")), "the day-first shape the statements print")
        assertTrue(BookSearch.matchesRecord(r, q("٩/٣/٢٠٢٦")), "Arabic-Indic digits in the day-first shape")
        assertFalse(BookSearch.matchesRecord(r, q("8/3/2026")), "a different day")
    }

    @Test fun aDateThatDoesNotExistIsNotADate() {
        assertNull(BookSearch.dateOf("31/2/2026"))
        assertNull(BookSearch.dateOf("2026-13-01"))
        assertEquals("2026-03-09", BookSearch.dateOf("9/3/2026"))
        assertEquals("2026-03-09", BookSearch.dateOf("2026-03-09"))
    }

    // ---- phones: unchanged, and still reachable through a digits query ----

    @Test fun aDigitsQueryStillFindsAPhone() {
        val query = q("7712")
        assertTrue(BookSearch.matchesParty("علي", "771234567", query))
        assertFalse(BookSearch.matchesParty("علي", "700000000", query))
        assertTrue(BookSearch.matchesParty("علي", "771234567", q("٧٧١٢")), "Arabic-Indic digits still find the phone")
    }

    @Test fun aNumberIsBothAnAmountAndAPhoneQueryAtOnce() {
        val query = q("500")
        assertTrue(BookSearch.matchesRecord(record(amount = 50_000), query), "the amount")
        assertTrue(BookSearch.matchesParty("سالم", "771500999", query), "and the phone")
    }
}
