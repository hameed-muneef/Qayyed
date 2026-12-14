package app.qayyid.domain

/**
 * Collection-list filtering and ordering, the specification the owner approved in full.
 * Pure Kotlin: no Android, no database, no clock.
 *
 * The list is one row per (customer, currency) account, so a customer who owes in two currencies is two rows and is
 * filtered and sorted on each account separately. Nothing here sums across currencies (NFR-1).
 *
 * Readings taken while implementing, where the approved spec names an option but not its exact meaning:
 * - "a specific month" and "a specific date" select accounts that have at least one live entry dated in that month or on
 *   that day, debt or payment. The collection list is about who owes now, so the alternative reading (the oldest open debt
 *   falls in that month) would hide accounts whose balance is old but whose last movement was recent, which is the opposite
 *   of what a merchant chasing money wants. [Row.lastActivityDate] is the newest live entry of the account.
 * - "amount greater / less / equal" and the amount range compare the open balance of the account, the same number the row
 *   shows: positive when the customer owes, zero when settled, negative when the customer has paid more than they owe.
 * - "no payment for more than N days" also keeps accounts that never paid at all, because they are the strongest case of it.
 * - "transaction count greater / less than N" counts live entries (debts and payments, cancellations excluded).
 * - Filters combine with AND. [Filter.sort] is not a filter; it always applies.
 */
object CollectionFilter {

    /** One customer account as the collection list sees it. */
    data class Row(
        val partyId: String,
        val name: String,
        val currency: String,
        /**
         * What he still owes: the sum of his OPEN debts, in minor units. It is not his net, because his unallocated
         * credit is not a payment against a debt that was never made: that money sits beside this figure in [heldMinor].
         */
        val openMinor: Long,
        /** Credit the shop holds for him (a wallet balance or an unallocated payment), never folded into [openMinor]. */
        val heldMinor: Long = 0L,
        /** Age in days of the oldest open debt; -1 when nothing is open. */
        val oldestDays: Long,
        /** Days since the newest live payment, or null when this account has no payment at all. */
        val lastPaymentDays: Long?,
        /** ISO date of the newest live entry (debt or payment), or "" when the account has none. */
        val lastActivityDate: String,
        /** Live entries in this account (debts and payments, cancellations excluded). */
        val txCount: Int,
        /**
         * The account's open debts, oldest first, each with its own dates. [oldestDays] answers "how old is this money"; this answers
         * "is any of it late", which is a different question and takes the due date when the debt carries one (CollectionRule).
         */
        val openDebts: List<OpenDebt> = emptyList(),
    ) {
        /** One open debt as the late rule needs it: the day it was written, and its due date when the merchant set one. */
        class OpenDebt(val date: String, val due: String?)
    }

    enum class AmountCmp { GREATER, LESS, EQUAL }
    enum class CountCmp { GREATER, LESS }
    enum class Status { OWES, SETTLED, OVERPAID }
    enum class Period { ANY, MONTH, DATE }
    enum class Sort { OLDEST, BIGGEST, NEWEST, NAME }

    /** A filter with every option unset is [Filter.EMPTY] and changes nothing but the sort. */
    data class Filter(
        val period: Period = Period.ANY,
        /** "yyyy-MM", read only when [period] is [Period.MONTH]. */
        val month: String = "",
        /** "yyyy-MM-dd", read only when [period] is [Period.DATE]. */
        val date: String = "",
        val amountCmp: AmountCmp? = null,
        val amountMinor: Long = 0L,
        /** Inclusive lower bound of the amount range, null = unbounded. */
        val amountMin: Long? = null,
        /** Inclusive upper bound of the amount range, null = unbounded. */
        val amountMax: Long? = null,
        /** Keep accounts with no payment for more than this many days (and accounts that never paid). */
        val noPaymentDays: Int? = null,
        val status: Status? = null,
        /** Customer name or part of it, case-insensitive, trimmed. */
        val query: String = "",
        /** Exact currency code; blank = every currency. */
        val currency: String = "",
        val excludeZero: Boolean = false,
        val countCmp: CountCmp? = null,
        val count: Int = 0,
        val sort: Sort = Sort.OLDEST,
    ) {
        /** True when any option that hides rows is set; the sort alone does not count. */
        val narrows: Boolean
            get() = period != Period.ANY || amountCmp != null || amountMin != null || amountMax != null ||
                noPaymentDays != null || status != null || query.isNotBlank() || currency.isNotBlank() ||
                excludeZero || countCmp != null

        /**
         * How many options narrow the list, for the badge on the filter button. [status] is not counted: it is the
         * primary control on the screen, always visible as its own row of choices, so it is never a hidden filter.
         */
        val activeCount: Int
            get() = (if (period != Period.ANY) 1 else 0) + (if (amountCmp != null) 1 else 0) +
                (if (amountMin != null || amountMax != null) 1 else 0) + (if (noPaymentDays != null) 1 else 0) +
                (if (query.isNotBlank()) 1 else 0) + (if (currency.isNotBlank()) 1 else 0) +
                (if (excludeZero) 1 else 0) + (if (countCmp != null) 1 else 0)

        companion object { val EMPTY = Filter() }
    }

    /**
     * A filter as one plain string, so a saved preset is a single stored value with no schema of its own.
     * Format: `key=value` pairs joined by `;`, only set options written, values percent-free but never containing `;` or `=`
     * (dates, month, numbers, a name query that is escaped). [decode] of anything it does not understand gives [Filter.EMPTY]
     * for that one option, so a preset written by an older build still opens.
     */
    fun Filter.encode(): String {
        val parts = ArrayList<String>()
        fun put(k: String, v: String) { if (v.isNotEmpty()) parts += k + "=" + v }
        put("period", period.name)
        put("month", month)
        put("date", date)
        put("acmp", amountCmp?.name ?: "")
        put("amt", if (amountCmp != null) amountMinor.toString() else "")
        put("amin", amountMin?.toString() ?: "")
        put("amax", amountMax?.toString() ?: "")
        put("nopay", noPaymentDays?.toString() ?: "")
        put("status", status?.name ?: "")
        put("q", query.replace(";", " ").replace("=", " "))
        put("cur", currency)
        put("nz", if (excludeZero) "1" else "")
        put("ccmp", countCmp?.name ?: "")
        put("cnt", if (countCmp != null) count.toString() else "")
        put("sort", sort.name)
        return parts.joinToString(";")
    }

    /** Reads [Filter.encode]. Unknown keys and unreadable values are ignored rather than failing the whole preset. */
    fun decode(text: String): Filter {
        val m = HashMap<String, String>()
        for (part in text.split(';')) {
            val i = part.indexOf('=')
            if (i > 0) m[part.substring(0, i)] = part.substring(i + 1)
        }
        val base = Filter()
        return base.copy(
            period = m["period"]?.let { n -> Period.values().firstOrNull { it.name == n } } ?: Period.ANY,
            month = m["month"].orEmpty(),
            date = m["date"].orEmpty(),
            amountCmp = m["acmp"]?.let { n -> AmountCmp.values().firstOrNull { it.name == n } },
            amountMinor = m["amt"]?.toLongOrNull() ?: 0L,
            amountMin = m["amin"]?.toLongOrNull(),
            amountMax = m["amax"]?.toLongOrNull(),
            noPaymentDays = m["nopay"]?.toIntOrNull(),
            status = m["status"]?.let { n -> Status.values().firstOrNull { it.name == n } },
            query = m["q"].orEmpty(),
            currency = m["cur"].orEmpty(),
            excludeZero = m["nz"] == "1",
            countCmp = m["ccmp"]?.let { n -> CountCmp.values().firstOrNull { it.name == n } },
            count = m["cnt"]?.toIntOrNull() ?: 0,
            sort = m["sort"]?.let { n -> Sort.values().firstOrNull { it.name == n } } ?: Sort.OLDEST,
        )
    }

    /** Rows that pass every set option, ordered by [Filter.sort]. Deterministic: ties break on name, then currency, then id. */
    fun apply(rows: List<Row>, f: Filter): List<Row> {
        val q = f.query.trim()
        val kept = rows.filter { r ->
            matchesPeriod(r, f) && matchesAmount(r, f) && matchesPayment(r, f) && matchesStatus(r, f) &&
                matchesQuery(r, q) && matchesCurrency(r, f) && matchesZero(r, f) && matchesCount(r, f)
        }
        val byName = compareBy<Row>({ it.name.lowercase() }, { it.currency }, { it.partyId })
        return when (f.sort) {
            Sort.OLDEST -> kept.sortedWith(compareByDescending<Row> { it.oldestDays }.then(byName))
            Sort.BIGGEST -> kept.sortedWith(compareByDescending<Row> { it.openMinor }.then(byName))
            Sort.NEWEST -> kept.sortedWith(compareByDescending<Row> { it.lastActivityDate }.then(byName))
            Sort.NAME -> kept.sortedWith(byName)
        }
    }

    private fun matchesPeriod(r: Row, f: Filter): Boolean = when (f.period) {
        Period.ANY -> true
        Period.MONTH -> f.month.length == 7 && r.lastActivityDate.startsWith(f.month)
        Period.DATE -> f.date.length == 10 && r.lastActivityDate == f.date
    }

    private fun matchesAmount(r: Row, f: Filter): Boolean {
        val cmp = f.amountCmp
        if (cmp != null) {
            val ok = when (cmp) {
                AmountCmp.GREATER -> r.openMinor > f.amountMinor
                AmountCmp.LESS -> r.openMinor < f.amountMinor
                AmountCmp.EQUAL -> r.openMinor == f.amountMinor
            }
            if (!ok) return false
        }
        f.amountMin?.let { if (r.openMinor < it) return false }
        f.amountMax?.let { if (r.openMinor > it) return false }
        return true
    }

    private fun matchesPayment(r: Row, f: Filter): Boolean {
        val n = f.noPaymentDays ?: return true
        val days = r.lastPaymentDays ?: return true // never paid: the strongest case of "no payment for N days"
        return days > n
    }

    private fun matchesStatus(r: Row, f: Filter): Boolean = when (f.status) {
        null -> true
        Status.OWES -> r.openMinor > 0
        Status.SETTLED -> r.openMinor == 0L && r.heldMinor == 0L
        // He owes nothing and the shop is holding money for him: the old reading of a negative net.
        Status.OVERPAID -> r.openMinor == 0L && r.heldMinor > 0L
    }

    private fun matchesQuery(r: Row, q: String): Boolean = q.isEmpty() || r.name.contains(q, ignoreCase = true)

    private fun matchesCurrency(r: Row, f: Filter): Boolean = f.currency.isBlank() || r.currency == f.currency

    private fun matchesZero(r: Row, f: Filter): Boolean = !f.excludeZero || r.openMinor != 0L

    private fun matchesCount(r: Row, f: Filter): Boolean = when (f.countCmp) {
        null -> true
        CountCmp.GREATER -> r.txCount > f.count
        CountCmp.LESS -> r.txCount < f.count
    }
}
