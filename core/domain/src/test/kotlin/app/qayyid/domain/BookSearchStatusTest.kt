package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The status half of "search transactions by amount and status": a record stands, or a reversal cancelled it. Each case below is
 * the one the filter exists for, and each fails the moment [BookSearch.matchesStatus] stops reading the status it names.
 */
class BookSearchStatusTest {
    private fun record(id: String, cancelled: Boolean) =
        BookSearch.Record(id, "p", "علي", "2026-12-01", 125_000, "YER", "", cancelled)

    @Test fun anyKeepsBothStates() {
        assertTrue(BookSearch.matchesStatus(record("a", false), BookSearch.Status.ANY))
        assertTrue(BookSearch.matchesStatus(record("b", true), BookSearch.Status.ANY))
    }

    @Test fun activeIsTheStandingRecordAndNotTheCancelledOne() {
        assertTrue(BookSearch.matchesStatus(record("a", false), BookSearch.Status.ACTIVE))
        assertFalse(BookSearch.matchesStatus(record("b", true), BookSearch.Status.ACTIVE))
    }

    @Test fun cancelledIsTheReversedRecordOnly() {
        assertTrue(BookSearch.matchesStatus(record("b", true), BookSearch.Status.CANCELLED))
        assertFalse(BookSearch.matchesStatus(record("a", false), BookSearch.Status.CANCELLED))
    }

    /**
     * The two filters together: a query that finds both the debt and its cancellation narrows to one of them, which is what the
     * chips promise. Written against the amount rule as well, because that is the pair the owner asked for.
     */
    @Test fun theStatusNarrowsTheSameAmountHit() {
        val q = BookSearch.parse("1250")
        val live = BookSearch.Record("a", "p", "علي", "2026-12-01", 125_000, "YER", "")
        val cancelled = BookSearch.Record("b", "p", "علي", "2026-12-01", 125_000, "YER", "", cancelled = true)
        assertTrue(BookSearch.matchesRecord(live, q))
        assertTrue(BookSearch.matchesRecord(cancelled, q))
        assertTrue(BookSearch.matchesStatus(live, BookSearch.Status.ACTIVE))
        assertFalse(BookSearch.matchesStatus(cancelled, BookSearch.Status.ACTIVE))
    }
}
