package app.qayyid.domain

import app.qayyid.domain.StatementPeriod.Error
import app.qayyid.domain.StatementPeriod.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatementPeriodTest {
    private fun ok(o: Outcome): StatementPeriod.Period = (o as Outcome.Ok).period
    private fun bad(o: Outcome): Error = (o as Outcome.Bad).error

    @Test fun fullHistoryUsesTheEarliestAndLatestEntry() {
        val p = StatementPeriod.fullHistory(listOf("2026-03-02", "2025-12-31", "2026-01-15", "2026-03-02"), today = "2026-11-29")
        assertEquals(StatementPeriod.Period("2025-12-31", "2026-03-02"), p)
    }

    @Test fun fullHistoryKeepsAFutureDatedEntry() {
        // A date edit (D-3) can move an entry ahead of today; the default period must still cover it.
        val p = StatementPeriod.fullHistory(listOf("2026-01-01", "2027-01-05"), today = "2026-11-29")
        assertEquals(StatementPeriod.Period("2026-01-01", "2027-01-05"), p)
    }

    @Test fun fullHistoryFallsBackToTodayWhenThereIsNothing() {
        assertEquals(StatementPeriod.Period("2026-11-29", "2026-11-29"), StatementPeriod.fullHistory(emptyList(), "2026-11-29"))
        // Malformed stored dates are ignored, never passed through as a range.
        assertEquals(StatementPeriod.Period("2026-11-29", "2026-11-29"),
            StatementPeriod.fullHistory(listOf("", "31/12/2025", "2026-02-30"), "2026-11-29"))
    }

    @Test fun aValidRangeIsAcceptedInclusiveOfBothEnds() {
        val p = ok(StatementPeriod.of("2026-01-01", "2026-01-31"))
        assertEquals(StatementPeriod.Period("2026-01-01", "2026-01-31"), p)
        assertTrue(StatementPeriod.contains(p, "2026-01-01"))
        assertTrue(StatementPeriod.contains(p, "2026-01-31"))
        assertFalse(StatementPeriod.contains(p, "2025-12-31"))
        assertFalse(StatementPeriod.contains(p, "2026-02-01"))
    }

    @Test fun oneDayRangeIsAllowed() {
        assertEquals(StatementPeriod.Period("2026-02-28", "2026-02-28"), ok(StatementPeriod.of("2026-02-28", "2026-02-28")))
    }

    @Test fun aReversedRangeIsReported() {
        assertEquals(Error.FromAfterTo, bad(StatementPeriod.of("2026-02-01", "2026-01-31")))
    }

    @Test fun onlyExactIsoDatesAreAccepted() {
        assertEquals(Error.InvalidFrom, bad(StatementPeriod.of("2026-1-1", "2026-01-31")))
        assertEquals(Error.InvalidTo, bad(StatementPeriod.of("2026-01-01", "31/01/2026")))
        assertEquals(Error.InvalidFrom, bad(StatementPeriod.of("", "2026-01-31")))
        // A date that looks right but does not exist.
        assertEquals(Error.InvalidTo, bad(StatementPeriod.of("2026-01-01", "2026-02-30")))
        // Leap day: valid in 2028, not in 2026.
        assertTrue(StatementPeriod.of("2028-02-29", "2028-03-01") is Outcome.Ok)
        assertEquals(Error.InvalidFrom, bad(StatementPeriod.of("2026-02-29", "2026-03-01")))
    }

    @Test fun missingEndsFallBackToTheFullHistory() {
        val dates = listOf("2026-01-10", "2026-04-20")
        assertEquals(StatementPeriod.Period("2026-01-10", "2026-04-20"),
            ok(StatementPeriod.resolved(null, null, dates, today = "2026-11-29")))
        assertEquals(StatementPeriod.Period("2026-01-10", "2026-04-20"),
            ok(StatementPeriod.resolved("", " ", dates, today = "2026-11-29")))
        // One end chosen: the other comes from the history, not from today.
        assertEquals(StatementPeriod.Period("2026-02-01", "2026-04-20"),
            ok(StatementPeriod.resolved("2026-02-01", null, dates, today = "2026-11-29")))
        assertEquals(StatementPeriod.Period("2026-01-10", "2026-03-31"),
            ok(StatementPeriod.resolved(null, "2026-03-31", dates, today = "2026-11-29")))
    }

    @Test fun aChosenRangeWiderThanTheHistoryIsKept() {
        assertEquals(StatementPeriod.Period("2025-01-01", "2026-12-31"),
            ok(StatementPeriod.resolved("2025-01-01", "2026-12-31", listOf("2026-01-10"), today = "2026-11-29")))
    }

    @Test fun resolvedReportsBadInputRatherThanFixingIt() {
        val dates = listOf("2026-01-10")
        assertEquals(Error.FromAfterTo, bad(StatementPeriod.resolved("2026-05-01", "2026-04-01", dates, today = "2026-11-29")))
        assertEquals(Error.InvalidFrom, bad(StatementPeriod.resolved("May 2026", null, dates, today = "2026-11-29")))
    }
}
