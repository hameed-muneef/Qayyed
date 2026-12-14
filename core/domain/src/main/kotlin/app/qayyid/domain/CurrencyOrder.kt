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
    /**
     * The four the owner named, in his order. 14 Dec 2026: «ترتيب ظهور العملات، المفروض اول 5 هم السعودية واليمن والدولار واليورو».
     * The country currency no longer jumps to the front: the head is fixed, so two books holding the same currencies list them the
     * same way whatever country they are set to.
     */
    private val head = listOf("SAR", "YER", "USD", "EUR")

    /**
     * [codes] in the app's one order: the four named codes, then the book's most-used currency, then the rest by ISO code.
     *
     * [usage] is a record count per currency - the same count the currencies screen shows, ledger rows plus cashbook rows. The
     * most-used slot is empty when nothing has a count, and the list then reads exactly as the remainder always has: stable and
     * alphabetical. The tie-break is the ISO code and never the amount: amounts in different currencies and different minor-unit
     * scales are not comparable without a rate, so a movement-based tie-break would be arbitrary.
     *
     * The remainder is left as it was - by code - because the owner named the fifth slot and nothing else about the rest.
     */
    fun of(codes: List<String>, usage: Map<String, Long> = emptyMap()): List<String> {
        val list = codes.distinct()
        val inHead = head.filter { it in list }
        val rest = list.filter { it !in inHead }
        val mostUsed = rest.filter { (usage[it] ?: 0L) > 0L }
            .sortedWith(compareByDescending<String> { usage[it] ?: 0L }.thenBy { it })
            .firstOrNull()
        val tail = rest.filter { it != mostUsed }.sorted()
        return inHead + listOfNotNull(mostUsed) + tail
    }
}
