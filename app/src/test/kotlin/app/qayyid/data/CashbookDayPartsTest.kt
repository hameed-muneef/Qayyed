package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fateh's fixture for the day close, in parts, exactly as he gave the figures (12 Dec 2026).
 *
 * YER opens the day with 125,000, receives 35,025 and spends 12,000: movement +23,025, closing 148,025. A backdated YER expense of
 * 2,500 lands before that day: the recalculated opening is 122,500 and the closing 145,525, while a saved close keeps its own saved
 * numbers and is only flagged stale. USD is untouched throughout, and nothing is ever converted or added across currencies.
 */
class CashbookDayPartsTest {
    private fun item(id: String, kind: CashKind, currency: String, minor: Long, date: String, cancelled: Boolean = false) =
        CashItem(
            id = id, kind = kind, source = CashSource.MANUAL, category = "test", currency = currency,
            amountMinor = minor, dateIso = date, cancelled = cancelled,
        )

    private val day = "2026-12-12"
    private val before = "2026-12-11"

    private fun book() = listOf(
        // the day opens with 125,000 already in the box
        item("open", CashKind.INCOME, "YER", 125_000, before),
        item("in", CashKind.INCOME, "YER", 35_025, day),
        item("out", CashKind.EXPENSE, "YER", 12_000, day),
        // a second currency with its own movement that day
        item("usd", CashKind.EXPENSE, "USD", 5_000, day),
    )

    @Test fun thePartsAddUpToTheClosingBalance() {
        val p = CashbookDayRules.parts(book(), day, "YER")
        assertEquals(125_000L, p.openingMinor)
        assertEquals(35_025L, p.inflowMinor)
        assertEquals(12_000L, p.outflowMinor)
        assertEquals(23_025L, p.movementMinor)
        assertEquals(148_025L, p.closingMinor)
        assertEquals("closing is opening plus movement", p.openingMinor + p.movementMinor, p.closingMinor)
    }

    @Test fun anotherCurrencyIsItsOwnCloseAndIsNotTouched() {
        val usd = CashbookDayRules.parts(book(), day, "USD")
        assertEquals(0L, usd.openingMinor)
        assertEquals(5_000L, usd.outflowMinor)
        assertEquals(-5_000L, usd.movementMinor)
        assertEquals(-5_000L, usd.closingMinor)
        // and the YER close is exactly what it was before USD was looked at
        assertEquals(148_025L, CashbookDayRules.parts(book(), day, "YER").closingMinor)
    }

    @Test fun aBackdatedExpenseMovesTheOpeningAndTheClosing() {
        val withBackdated = book() + item("back", CashKind.EXPENSE, "YER", 2_500, before)
        val p = CashbookDayRules.parts(withBackdated, day, "YER")
        assertEquals("the backdated expense is in the opening, not the day", 122_500L, p.openingMinor)
        assertEquals("the day's own movement is unchanged", 23_025L, p.movementMinor)
        assertEquals(145_525L, p.closingMinor)
    }

    @Test fun aCancelledRowCountsNothing() {
        val withCancelled = book() + item("gone", CashKind.INCOME, "YER", 9_999, day, cancelled = true)
        assertEquals(148_025L, CashbookDayRules.parts(withCancelled, day, "YER").closingMinor)
    }

    @Test fun aSavedCloseIsFlaggedStaleAndKeepsItsNumbers() {
        val original = book()
        val saved = CashbookClosing(
            dateIso = day, currency = "YER",
            revisions = listOf(CashbookClosingRules.snapshot(original, day, "YER", 148_025, null, 1L, 1)),
        )
        assertFalse("nothing changed yet", CashbookClosingRules.isStale(saved, original))
        val withBackdated = original + item("back", CashKind.EXPENSE, "YER", 2_500, before)
        assertTrue("a backdated row behind the day makes the saved close stale", CashbookClosingRules.isStale(saved, withBackdated))
        assertEquals("the saved figures are kept as they were saved", 148_025L, saved.latest.expectedBalanceMinor)
        assertEquals("the recalculated close is what the rule now says", 145_525L, CashbookDayRules.parts(withBackdated, day, "YER").closingMinor)
    }

    @Test fun aDayIsClosedOnlyWhenEveryCurrencyThatNeedsOneHasOne() {
        val items = book()
        assertEquals(listOf("USD", "YER"), CashbookDayRules.currenciesNeedingAClose(items, day))
        val yerOnly = listOf(CashbookClosing(dateIso = day, currency = "YER", revisions = listOf(
            CashbookClosingRules.snapshot(items, day, "YER", 148_025, null, 1L, 1))))
        assertEquals("USD still has no close, so the day is not closed", false, CashbookDayRules.dayFullyClosed(yerOnly, items, day))
        val both = yerOnly + CashbookClosing(dateIso = day, currency = "USD", revisions = listOf(
            CashbookClosingRules.snapshot(items, day, "USD", 0L, null, 1L, 1)))
        assertEquals("every currency that moved that day has a close", true, CashbookDayRules.dayFullyClosed(both, items, day))
    }

    @Test fun aDayWithNoMovementNeedsNoCloseAndHasNoStatus() {
        assertTrue(CashbookDayRules.currenciesNeedingAClose(book(), "2026-12-01").isEmpty())
        // The owner's call: an inactive day is neither closed nor unclosed, so there is no status to show.
        assertNull(CashbookDayRules.dayFullyClosed(emptyList(), book(), "2026-12-01"))
    }
}
