package app.qayyid.domain

/**
 * The period a statement covers (SCREEN_SPECS section 14: the statement screen has a period selector; the CSV, Excel and
 * PDF exports take the same range). Pure Kotlin: the screens pass dates in and get a checked range back. No labels, no
 * formatting, no clock of its own.
 *
 * Rules:
 * - Both ends are inclusive ISO dates ("yyyy-MM-dd"), the same convention as [Ledger] and the export modules, so text
 *   comparison is date comparison.
 * - The default is the full history: the earliest entry date to the latest one. With no entries at all it is today to
 *   today, so the picker always has a valid range to show.
 * - The range is validated, never silently corrected: a bad date or a reversed range is reported as an error.
 * - The range is not clamped to the data. Choosing a wider period than the history is allowed and simply yields an
 *   empty or partly empty statement; that keeps the picker honest about what the merchant asked for.
 */
object StatementPeriod {

    data class Period(val from: String, val to: String)

    sealed interface Error {
        /** [from] is not an exact ISO date ("yyyy-MM-dd"). */
        data object InvalidFrom : Error
        /** [to] is not an exact ISO date ("yyyy-MM-dd"). */
        data object InvalidTo : Error
        /** Both are valid dates but the range runs backwards. */
        data object FromAfterTo : Error
    }

    sealed interface Outcome {
        data class Ok(val period: Period) : Outcome
        data class Bad(val error: Error) : Outcome
    }

    /** A checked range, or the reason it cannot be used. */
    fun of(from: String, to: String): Outcome {
        if (!IsoDate.isValid(from)) return Outcome.Bad(Error.InvalidFrom)
        if (!IsoDate.isValid(to)) return Outcome.Bad(Error.InvalidTo)
        if (from > to) return Outcome.Bad(Error.FromAfterTo)
        return Outcome.Ok(Period(from, to))
    }

    /** First and last entry date in [dates], ignoring blank and malformed ones; today to today when none is usable. */
    fun fullHistory(dates: List<String>, today: String): Period {
        val valid = dates.filter { IsoDate.isValid(it) }
        if (valid.isEmpty()) return Period(today, today)
        return Period(valid.min(), valid.max())
    }

    /**
     * What the picker shows when the merchant has not chosen anything: a missing end falls back to the full history,
     * and whatever was chosen is checked. Null or blank means "not chosen".
     */
    fun resolved(from: String?, to: String?, dates: List<String>, today: String): Outcome {
        val full = fullHistory(dates, today)
        val f = from?.takeIf { it.isNotBlank() } ?: full.from
        val t = to?.takeIf { it.isNotBlank() } ?: full.to
        return of(f, t)
    }

    /** True when [date] is inside the period; both ends count. */
    fun contains(period: Period, date: String): Boolean = date >= period.from && date <= period.to
}
