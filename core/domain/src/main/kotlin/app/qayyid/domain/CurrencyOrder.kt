package app.qayyid.domain

/**
 * The order every currency list in the app reads in: the display currency first, then SAR, then USD, then EUR, then the
 * rest by ISO code. The owner set this order on 11 Dec 2026.
 *
 * It lives in the domain so every list can use the same rule, including the ones the data layer builds: the cashbook
 * strip and the cashbook export used insertion order and the estimate card used code order, which is how one screen ends
 * up disagreeing with the next.
 *
 * The display currency leads because it is the book's own state: it is the currency the figures are read in. A currency
 * the book does not have is never put in front, because only [codes] is ordered here. The tiebreak among the rest is the
 * ISO code rather than the order the shop happened to enable them, so two phones holding the same currencies list them
 * the same way.
 */
object CurrencyOrder {
    /** The three the owner named, in his order. */
    private val named = listOf("SAR", "USD", "EUR")

    fun of(display: String, codes: List<String>): List<String> {
        val head = if (display.isNotBlank() && display in codes) listOf(display) else emptyList()
        val rest = codes.filter { it != display }
            .sortedWith(compareBy({ named.indexOf(it).let { i -> if (i < 0) named.size else i } }, { it }))
        return head + rest
    }
}
