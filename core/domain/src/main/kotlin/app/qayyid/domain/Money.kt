package app.qayyid.domain

/**
 * Amount in integer minor units of its own currency. The number of minor units in a whole unit is the currency's exponent
 * in [Currencies] (2 for the dinar and riyal currencies, 3 for KWD/BHD/OMR/JOD/TND/IQD/LYD, 0 for JPY and KRW), so the same
 * integer means different things in different currencies and every conversion to or from text has to be told which.
 *
 * No floating point anywhere. An amount only ever meets amounts of its own currency; nothing here adds two currencies.
 */
@JvmInline
value class Minor(val units: Long) {
    operator fun plus(o: Minor) = Minor(Math.addExact(units, o.units))
    operator fun minus(o: Minor) = Minor(Math.subtractExact(units, o.units))

    /**
     * "12.5" -> 1250 at exponent 2, "12.345" -> 12345 at exponent 3, "500" -> 500 at exponent 0. More decimals than the
     * currency has is a refusal, never a rounding: a third decimal in a two-decimal currency is a typed mistake, not a
     * value to drop quietly. No sign, no grouping.
     *
     * [exponent] has no default on purpose. A default of 2 would let a caller parse a Kuwaiti amount as hundredths and
     * never notice, which is the whole defect this table exists to remove; every caller now has to say which currency's
     * smallest unit it is reading.
     */
    companion object {
        fun parse(text: String, exponent: Int): Minor? {
            val e = exponent.coerceIn(0, Currencies.MAX_EXPONENT)
            val pattern = if (e == 0) Regex("""^(\d{1,15})$""") else Regex("""^(\d{1,15})(?:\.(\d{1,$e}))?$""")
            val m = pattern.matchEntire(text.trim()) ?: return null
            val whole = m.groupValues[1].toLong()
            // No fraction group at all pads to zeros, which is what a whole amount is: "12" at exponent 3 -> 12000.
            val frac = if (e == 0) 0L else m.groupValues[2].padEnd(e, '0').toLong()
            return Minor(Math.addExact(Math.multiplyExact(whole, Currencies.scale(e)), frac))
        }
    }

    /** The same rule as [amountText], without grouping: 1250 -> "12.50", 1200 -> "12", 5 -> "0.05" (exponent 2). */
    fun display(exponent: Int): String = amountText(units, exponent, grouped = false)
}

/**
 * The amount rule, written once: grouped thousands, and a fraction only when it is real — as many decimals as the currency
 * has when the fraction is not zero, nothing when it is all zeros. At exponent 2: 1234575 -> "12,345.75", 1200000 ->
 * "12,000", 5 -> "0.05", 1250 -> "12.50". At exponent 3: 12345 -> "12.345", 12000 -> "12". At exponent 0: 12345 ->
 * "12,345", and there is no fraction to show at all.
 *
 * Amounts only. A rate is a value the person typed: it keeps its exact precision and never goes through here.
 * [grouped] false is the machine shape for the CSV and the sheet cells, which carry no thousands separators.
 */
fun amountText(minor: Long, exponent: Int, grouped: Boolean = true): String {
    val scale = Currencies.scale(exponent)
    val digits = exponent.coerceIn(0, Currencies.MAX_EXPONENT)
    val neg = minor < 0
    // Negate the small quotient and remainder, not the whole value, so Long.MIN_VALUE cannot overflow.
    val whole = if (neg) -(minor / scale) else minor / scale
    val frac = if (neg) -(minor % scale) else minor % scale
    val body = if (grouped) whole.toString().reversed().chunked(3).joinToString(",").reversed() else whole.toString()
    val sign = if (neg) "-" else ""
    return sign + body + (if (frac == 0L) "" else "." + frac.toString().padStart(digits, '0'))
}

/** The same rule, for a caller that holds the currency code rather than the exponent. */
fun amountText(minor: Long, currency: String, grouped: Boolean = true): String =
    amountText(minor, Currencies.exponent(currency), grouped)

/** Whether an amount carries a real fraction, so a caller that shows or formats it can pick the shape without knowing how
 *  many minor digits the currency has. */
fun hasFraction(minor: Long, exponent: Int): Boolean = minor % Currencies.scale(exponent) != 0L

fun hasFraction(minor: Long, currency: String): Boolean = hasFraction(minor, Currencies.exponent(currency))
