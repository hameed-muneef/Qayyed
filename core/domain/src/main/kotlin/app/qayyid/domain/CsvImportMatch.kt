package app.qayyid.domain

/**
 * Which party each imported row belongs to, decided before anything is written.
 *
 * This is the one place an import could put a customer's money in two places, so it does not merge and it does not guess: a row
 * either joins a party the book already has, is plainly new, or is ambiguous and comes back with the parties it could be so the
 * merchant picks. Nothing here writes; it answers a question the preview screen shows.
 *
 * The rules, and why each one:
 * - names are compared through [PersonSearch.normalize], the same rule the people search uses, so «على» and «علي» with the
 *   different alef forms are the same person and a trailing space is not a different one.
 * - a row with a phone joins a party only when the phones agree on their digits: a name that matches with a different phone is
 *   a brother with the same name as often as it is a typo, and the app must not decide which.
 * - a row with NO phone never joins an existing party automatically, not even when the book has only one party of that name.
 *   Nothing to match on is not a match: the worst outcome here is a second «أحمد» quietly collecting half of one man's debts, and
 *   a merchant looking at his own customers' names catches a wrong join faster than any rule does. Those rows are ambiguous when
 *   a party of that name exists - he picks the customer - and new when none does.
 */
object CsvImportMatch {
    /**
     * A party as the matcher needs it: what it is called, the phone the merchant typed if any, and whether he has put it away.
     * [archived] is carried because a deleted customer is off every list, and an import that quietly put money back on him would be
     * adding to an account the merchant cannot see.
     */
    class Party(val id: String, val name: String, val phone: String?, val archived: Boolean = false)

    enum class Kind {
        /** The row joins this party. */
        EXISTING,
        /** No party of that name and phone: the import would create one. */
        NEW,
        /** More than one party could be meant: the merchant picks, or the row waits. */
        AMBIGUOUS,
    }

    /** One row's answer. [partyId] is set only for [Kind.EXISTING]; [candidates] only for [Kind.AMBIGUOUS]. */
    class Match(
        val row: CsvImport.Row,
        val kind: Kind,
        val partyId: String?,
        val candidates: List<Party>,
    )

    /** Every row's answer, in file order, so the preview reads top to bottom like the file. */
    fun match(rows: List<CsvImport.Row>, parties: List<Party>): List<Match> {
        // One pass over the book: the same name normalised once, not once per row.
        val byName: Map<String, List<Party>> = parties.groupBy { PersonSearch.normalize(it.name) }
        return rows.map { row ->
            val sameName = byName[PersonSearch.normalize(row.name)].orEmpty()
            when {
                sameName.isEmpty() -> Match(row, Kind.NEW, null, emptyList())
                else -> {
                    val wanted = row.phone?.let { PersonSearch.digits(it) }.orEmpty()
                    // A phone is the tie-breaker when the file has one; without it there is nothing to break a tie with.
                    val exact = if (wanted.isEmpty()) emptyList() else sameName.filter { p -> PersonSearch.digits(p.phone.orEmpty()) == wanted }
                    when {
                        // An archived party is never joined by itself, however well the row matches: he is off the lists, and the
                        // merchant is the one who decides whether this row brings him back or belongs to a namesake.
                        exact.size == 1 && !exact[0].archived -> Match(row, Kind.EXISTING, exact[0].id, emptyList())
                        exact.size >= 1 -> Match(row, Kind.AMBIGUOUS, null, exact)
                        // No phone in the file is not a match, however few parties share the name: he picks, or it comes in as a
                        // new person. Only a phone that agrees on its digits joins a row to an existing party by itself.
                        else -> Match(row, Kind.AMBIGUOUS, null, sameName)
                    }
                }
            }
        }
    }
}
