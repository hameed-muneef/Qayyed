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
            return Minor(Math.addExact(Math.multiplyExact(whole, MINOR_SCALE), frac))
        }
    }

    /** The same rule as [amountText], without grouping: 1250 -> "12.50", 1200 -> "12", 5 -> "0.05". */
    fun display(): String = amountText(units, grouped = false)
}

/**
 * The amount rule, written once: grouped thousands, and a fraction only when it is real — two decimals when the
 * fraction is not zero, nothing when it is all zeros. 1234575 -> "12,345.75", 1200000 -> "12,000", 5 -> "0.05",
 * 1250 -> "12.50". Exponent is 2 for every currency (owner decision D-1), so there is no per-currency minor-unit
 * count to consult.
 *
 * Amounts only. A rate is a value the person typed: it keeps its exact precision and never goes through here.
 * [grouped] false is the machine shape for the CSV and the sheet cells, which carry no thousands separators.
 */
fun amountText(minor: Long, grouped: Boolean = true): String {
    val neg = minor < 0
    // Negate the small quotient and remainder, not the whole value, so Long.MIN_VALUE cannot overflow.
    val whole = if (neg) -(minor / MINOR_SCALE) else minor / MINOR_SCALE
    val frac = if (neg) -(minor % MINOR_SCALE) else minor % MINOR_SCALE
    val body = if (grouped) whole.toString().reversed().chunked(3).joinToString(",").reversed() else whole.toString()
    val sign = if (neg) "-" else ""
    return sign + body + (if (frac == 0L) "" else "." + frac.toString().padStart(MINOR_DIGITS, '0'))
}

/** Whether an amount carries a real fraction, so a caller that shows or formats it can pick the shape without knowing
 *  how many minor digits there are. */
fun hasFraction(minor: Long): Boolean = minor % MINOR_SCALE != 0L

/**
 * The one place the number of minor digits lives: owner decision D-1 fixes the exponent at two for every currency, so
 * there is no per-currency table to consult. A future change lands here and nowhere else.
 */
private const val MINOR_DIGITS = 2
private const val MINOR_SCALE = 100L
