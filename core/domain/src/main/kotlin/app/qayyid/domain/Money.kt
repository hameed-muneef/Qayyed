package app.qayyid.domain

/**
 * Amount in integer minor units. Exponent is 2 for every currency (owner decision D-1).
 * No floating point anywhere. Placeholder for Stage D; the full ledger rules come later.
 */
@JvmInline
value class Minor(val units: Long) {
    operator fun plus(o: Minor) = Minor(Math.addExact(units, o.units))
    operator fun minus(o: Minor) = Minor(Math.subtractExact(units, o.units))

    /** "12.5" -> 1250. At most 2 decimals, otherwise null. No sign, no grouping. */
    companion object {
        fun parse(text: String): Minor? {
            val m = Regex("""^(\d{1,15})(?:\.(\d{1,2}))?$""").matchEntire(text.trim()) ?: return null
            val whole = m.groupValues[1].toLong()
            val frac = m.groupValues[2].padEnd(2, '0').ifEmpty { "00" }.toLong()
            return Minor(Math.addExact(Math.multiplyExact(whole, 100L), frac))
        }
    }

    /** Shows ".00" hidden (owner decision D-1): 1250 -> "12.5", 1200 -> "12", 5 -> "0.05". */
    fun display(): String {
        val whole = units / 100
        val frac = (units % 100).let { if (it < 0) -it else it }
        return when {
            frac == 0L -> "$whole"
            frac % 10 == 0L -> "$whole.${frac / 10}"
            else -> "$whole.${frac.toString().padStart(2, '0')}"
        }
    }
}
