package app.qayyid.domain

/**
 * What one search query means, decided once, for both books.
 *
 * The app had a people search only: a name substring, or a phone's digits ([PersonSearch]). Nothing searched the records themselves, so
 * a merchant could not find a debt by what he wrote on it, by its amount or by its date - in either book. This is the rule those
 * searches now share, kept here because it is pure: the shapes a query can take are decided without a database, a screen or a locale,
 * and the tests that pin them run on a plain JVM.
 *
 * A query is read in every shape it could be at once, and a record matches if it matches any of them:
 * - text: the note, the description or the party's name, compared through [PersonSearch.normalize], so alef forms, ta marbuta, diacritics,
 *   Arabic-Indic digits and the spaces inside a name all behave as they already do in the people search.
 * - an amount: when the query is a number, exactly that amount in the record's own currency. Exact, because "500" also being found by
 *   1,500 and 15,000 would make the amount search useless. The number is accepted the way a merchant writes it: with or without the
 *   currency's decimals, with thousands separators, and in Arabic-Indic or Western digits.
 * - a date: when the query is a date, the records dated that day. Both shapes the app itself prints are accepted, ISO and the day-first
 *   form the statements use.
 *
 * A query that is a number is ALSO still a phone search: the digits are handed to [PersonSearch] unchanged, so a customer whose phone
 * ends in 500 is not lost because 500 is also an amount.
 */
object BookSearch {
    /** One record a search can find: what the result row shows, and the three fields a query is compared against. */
    class Record(
        val id: String,
        val partyId: String,
        val partyName: String,
        /** ISO date. */
        val date: String,
        val amountMinor: Long,
        /** The record's own currency, which is what its [amountMinor] is scaled by. */
        val currency: String,
        /** The merchant's own words: the description and the note, joined. Empty when he wrote none. */
        val words: String,
        /**
         * True when this record was cancelled: either it is the reversal row, or a reversal in the book names it. The book never
         * edits or deletes an entry, so this is the only status an entry itself has, and it is what the status filter selects on.
         */
        val cancelled: Boolean = false,
    )

    /**
     * The status a transaction can be filtered by. Two states, because two are what the ledger has: an entry stands, or a reversal
     * cancelled it. [ANY] is no filter.
     */
    enum class Status { ANY, ACTIVE, CANCELLED }

    /** A query read in the shapes it can have. [text] is normalised; the others are null when the query is not that shape. */
    class Query(
        /** The query through [PersonSearch.normalize]: what text matching compares against. */
        val text: String,
        /** The query's digits with separators removed, or "" when it holds none. */
        val digits: String,
        /** The ISO date the query names, or null. */
        val isoDate: String?,
    ) {
        val isEmpty: Boolean get() = text.isEmpty()
        /** True when the query holds only digits and at most one decimal mark: a phone, or an amount. */
        val looksNumeric: Boolean get() = digits.isNotEmpty() && text.all { it in '0'..'9' || it in DECIMAL }
    }

    private val THOUSANDS = charArrayOf(',', '\u066C', '\u00A0', ' ')
    private val DECIMAL = charArrayOf('.', '\u066B')

    /** Reads [query] once. Empty or blank reads as [Query.isEmpty], which every caller treats as "no filter". */
    fun parse(query: String): Query {
        val text = PersonSearch.normalize(query)
        val iso = dateOf(query)
        // A thousands separator is not part of a number: "1,250.00" is the amount 1250.00, and it has to be read as one.
        val cleaned = text.filterNot { it in THOUSANDS }
        val numeric = iso == null && cleaned.isNotEmpty() && cleaned.all { it in '0'..'9' || it in DECIMAL }
        return Query(
            text = if (numeric) cleaned else text,
            // A number is still a phone search too: the digits go to PersonSearch unchanged, so a customer whose phone ends in 500 is
            // not lost because 500 is also an amount.
            digits = when {
                numeric -> cleaned.filter { it in '0'..'9' }
                iso != null -> ""
                else -> PersonSearch.digits(query)
            },
            isoDate = iso,
        )
    }

    /**
     * The amount a query asks for, in minor units of a currency with [exponent] decimals, or null when the query is not a number or
     * carries more decimal places than the currency has (a query that cannot be that currency's amount).
     */
    fun amountOf(q: Query, exponent: Int): Long? {
        if (!q.looksNumeric) return null
        val digits = q.text.filter { it in '0'..'9' }
        if (digits.isEmpty()) return null
        val scale = Currencies.scale(exponent)
        val dot = q.text.indexOfFirst { it in DECIMAL }
        if (dot < 0) {
            val whole = digits.toLongOrNull() ?: return null
            // A whole number is that many units: 1250 in a currency with two decimals is 125000 minor.
            if (whole > Long.MAX_VALUE / scale) return null
            return whole * scale
        }
        val whole = q.text.substring(0, dot).filter { it in '0'..'9' }.ifEmpty { "0" }.toLongOrNull() ?: return null
        val frac = q.text.substring(dot + 1).filter { it in '0'..'9' }
        if (frac.length > exponent) return null
        val padded = frac.padEnd(exponent, '0').ifEmpty { "0" }
        val minor = if (exponent == 0) 0L else padded.toLongOrNull() ?: return null
        if (whole > Long.MAX_VALUE / scale) return null
        return whole * scale + minor
    }

    /**
     * The ISO date a query names, or null. Both shapes the app itself writes are read: the stored "2026-03-09" and the day-first
     * "9/3/2026" every screen and statement prints. Arabic-Indic digits are read too, because the query arrives through the same
     * keyboard as everything else. A query that is not a real date is not one: 31/2/2026 names nothing.
     */
    fun dateOf(query: String): String? {
        val t = PersonSearch.normalize(query).trim()
        if (t.isEmpty()) return null
        val iso = if (t.length == 10 && t[4] == '-' && t[7] == '-') t else null
        if (iso != null && IsoDate.isValid(iso)) return iso
        val parts = t.split('/')
        if (parts.size != 3) return null
        val d = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val y = parts[2].toIntOrNull() ?: return null
        if (y < 1000 || y > 9999) return null
        val isoFromParts = try {
            java.time.LocalDate.of(y, m, d).toString()
        } catch (_: java.time.DateTimeException) {
            return null
        }
        return isoFromParts
    }

    /** A record matches when its own words, its party's name, its amount or its date match the query. */
    fun matchesRecord(record: Record, q: Query): Boolean {
        if (q.isEmpty) return true
        if (q.text.isNotEmpty()) {
            if (PersonSearch.normalize(record.words).contains(q.text)) return true
            if (PersonSearch.normalize(record.partyName).contains(q.text)) return true
        }
        q.isoDate?.let { if (it == record.date) return true }
        amountOf(q, Currencies.exponent(record.currency))?.let { if (it == record.amountMinor) return true }
        return false
    }

    /**
     * A record matches the status filter. The amount half of "search by amount and status" is [matchesRecord]'s exact-amount rule,
     * which was already there; this is the half that was missing.
     */
    fun matchesStatus(record: Record, status: Status): Boolean = when (status) {
        Status.ANY -> true
        Status.ACTIVE -> !record.cancelled
        Status.CANCELLED -> record.cancelled
    }

    /** A party matches by name or by any part of the phone, exactly as the people search always has. */
    fun matchesParty(name: String, phone: String?, q: Query): Boolean =
        if (q.isEmpty) true else PersonSearch.matches(name, phone, q.text.ifEmpty { q.digits })
}
