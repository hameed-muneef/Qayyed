package app.qayyid.domain

/**
 * The one rule for a debt's due date: it may be absent, but it may never fall before the debt's own date.
 *
 * A mistyped year would make the debt late the instant it is saved, and every age and reminder figure would be built on a date
 * that cannot be true. The rule is here, in one place, because three paths reach it and each used to be on its own: the write
 * path (LedgerRepository.recordDebt), the date edit (editEntryDate, which checked only that the new date was a valid ISO date and
 * so could move a debt past its own due date), and a restore, which validated that both dates parse and never that they agree.
 * ISO dates compare correctly as text, so this needs no calendar.
 */
object EntryDates {
    /** True when [due] may stand beside [entryDate]: absent, or on or after it. */
    fun dueIsAllowed(entryDate: String, due: String?): Boolean = due == null || due >= entryDate
}
