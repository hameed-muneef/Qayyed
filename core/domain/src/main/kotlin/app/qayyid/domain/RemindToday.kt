package app.qayyid.domain

/**
 * "Who do I remind today": customers whose oldest open debt in a currency is older than [thresholdDays] (owner: 30 days by default,
 * changeable in settings). One row per customer and currency. Per currency, the largest open amount first, then the oldest debt.
 * Amounts in different currencies are never compared, so the rows are grouped by currency (groups in the order the currency first appears
 * in the input, which is the app's currency order). No due dates exist: the age is the estimate the collection screen already uses.
 */
object RemindToday {
    const val DEFAULT_DAYS = 30
    const val MIN_DAYS = 5
    const val MAX_DAYS = 365
    const val STEP_DAYS = 5
    /** Reminding again within this many days asks for a confirmation first (owner's choice, 3 days). */
    const val RECENT_DAYS = 3L

    class Row(val partyId: String, val name: String, val phone: String?, val currency: String, val openMinor: Long, val oldestDays: Long)
    class Group(val currency: String, val rows: List<Row>)

    fun clampDays(v: Int) = v.coerceIn(MIN_DAYS, MAX_DAYS)

    /** Strictly older than the threshold counts as late. Zero or negative balances are never listed. */
    fun groups(rows: List<Row>, thresholdDays: Int): List<Group> =
        rows.filter { it.openMinor > 0L && it.oldestDays > thresholdDays }
            .groupBy { it.currency }
            .map { (cur, rs) -> Group(cur, rs.sortedWith(compareByDescending<Row> { it.openMinor }.thenByDescending { it.oldestDays }.thenBy { it.name })) }

    /** True when the last "opened WhatsApp" date (ISO yyyy-MM-dd) is within [RECENT_DAYS] of [today]. A date in the future counts as recent. */
    fun remindedRecently(lastIso: String?, today: java.time.LocalDate): Boolean {
        val d = lastIso?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return false
        return java.time.temporal.ChronoUnit.DAYS.between(d, today) <= RECENT_DAYS
    }

    fun daysSince(lastIso: String?, today: java.time.LocalDate): Long? {
        val d = lastIso?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return null
        return java.time.temporal.ChronoUnit.DAYS.between(d, today).coerceAtLeast(0L)
    }
}
