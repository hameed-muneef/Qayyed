package app.qayyid.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * Display-only exchange-rate estimate (owner; spec SCREEN_SPECS section 8).
 * It never touches the ledger. Rates are integers scaled by 10^6 and are per whole unit: "1 USD = 500 YER" is stored as
 * 500_000_000. Amounts are integer minor units of their own currency, and currencies do not share an exponent ([Currencies]),
 * so a conversion carries both sides' exponents: the amount is scaled up to whole units of its own currency and down to
 * minor units of the target. Rounding: half away from zero, once per conversion, at the target's smallest unit.
 */
object FxEstimate {
    const val SCALE = 1_000_000L
    /**
     * Upper bound: 1,000,000,000 base per 1 foreign unit. Wide enough for a currency whose unit is worth very little
     * (the merchant types the number of base units one foreign unit buys), and still bounded so a typo cannot plant an
     * absurd rate. Raising it cannot produce a wrong number: [convert] multiplies in BigInteger and refuses a product
     * that does not fit a Long, and callers treat that as "no equivalent", the same as a missing rate.
     */
    const val MAX_RATE_SCALED = 1_000_000_000L * SCALE

    /** What a typed rate turned out to be. A number above the ceiling is not the same message as "not a number". */
    sealed interface Parsed {
        data class Ok(val scaled: Long) : Parsed
        data object Invalid : Parsed
        data object TooHigh : Parsed
    }

    /** "500" -> 500_000_000, "0.0001" -> 100. At most 18 digits before the point and 6 after, positive; checked against the ceiling. */
    fun parseRateChecked(text: String): Parsed {
        // Arabic-Indic and Persian digits, the same mapping the cash amount field uses: the rate field used to refuse what the
        // field two rows above accepted, which is inconsistent behaviour rather than a preference.
        val t = Digits.toAscii(text.trim())
        // The digit bound must not be tighter than MAX_RATE_SCALED, or the ceiling is unreachable and does nothing.
        Regex("""^(\d{1,18})(?:\.(\d{1,6}))?$""").matchEntire(t) ?: return Parsed.Invalid
        val v = try { BigDecimal(t).movePointRight(6).setScale(0, RoundingMode.UNNECESSARY).toBigInteger() } catch (_: ArithmeticException) { return Parsed.Invalid }
        if (v.signum() <= 0) return Parsed.Invalid
        if (v > BigInteger.valueOf(MAX_RATE_SCALED)) return Parsed.TooHigh
        return Parsed.Ok(v.toLong())
    }

    fun parseRate(text: String): Long? = (parseRateChecked(text) as? Parsed.Ok)?.scaled

    /**
     * Converts minor units of a foreign currency into minor units of the base currency. Half away from zero.
     *
     * [fromExponent] and [toExponent] are the two currencies' decimal places ([Currencies.exponent]). The rate is per whole
     * unit, so the amount leaves its own minor unit before the rate is applied and lands in the target's:
     * result = amount * rate * 10^to / (10^6 * 10^from), rounded once at the end. With two 2-decimal currencies the two
     * powers cancel and this is the arithmetic the app has always done.
     */
    fun convert(amountMinor: Long, rateScaled: Long, fromExponent: Int, toExponent: Int): Long {
        require(rateScaled > 0)
        val from = fromExponent.coerceIn(0, Currencies.MAX_EXPONENT)
        val to = toExponent.coerceIn(0, Currencies.MAX_EXPONENT)
        var num = BigInteger.valueOf(amountMinor).multiply(BigInteger.valueOf(rateScaled))
        var den = BigInteger.valueOf(SCALE)
        if (to > 0) num = num.multiply(BigInteger.TEN.pow(to))
        if (from > 0) den = den.multiply(BigInteger.TEN.pow(from))
        val qr = num.abs().divideAndRemainder(den)
        var q = qr[0]
        if (qr[1].shiftLeft(1) >= den) q = q.add(BigInteger.ONE)
        if (num.signum() < 0) q = q.negate()
        if (q.bitLength() > 63) throw ArithmeticException("overflow")
        return q.toLong()
    }

    /** The same conversion between two currencies that share an exponent, which is every conversion the app made before
     *  the per-currency table existed. Kept for callers that already know both sides are two-decimal (and for the tests that
     *  pin the rounding rule); a real money path passes both exponents explicitly. */
    fun convertSameExponent(amountMinor: Long, rateScaled: Long): Long =
        convert(amountMinor, rateScaled, Currencies.DEFAULT_EXPONENT, Currencies.DEFAULT_EXPONENT)

    /**
     * [missing] holds currencies with no rate typed; [unrepresentable] holds the ones whose conversion, or whose addition to the running
     * total, does not fit a Long. They are kept apart because they are different facts with different words: a missing rate is the
     * person's to type, an amount too large to represent is not, and reporting the second as the first sends him to type a rate that
     * changes nothing. The one-currency view already separates them (BaseTotal); this is the same split, so both screens can say the
     * same thing about the same money.
     */
    class Result(val totalMinor: Long, val missing: List<String>, val unrepresentable: List<String> = emptyList())

    /**
     * Total in the base currency of per-currency amounts. The base currency counts at rate 1.
     * A currency with no rate is left out and listed in [Result.missing].
     */
    fun total(base: String, amounts: List<Pair<String, Long>>, rates: Map<String, Long>): Result {
        var sum = 0L
        val missing = ArrayList<String>()
        val unrepresentable = ArrayList<String>()
        for ((cur, v) in amounts) {
            if (v == 0L) continue
            val r = if (cur == base) SCALE else rates[cur]
            if (r == null) { missing += cur; continue }
            // An estimate that cannot be represented in a Long is not clamped to a made-up number, and it is not called a missing
            // rate either: it is left out of the total and named as too large, which is a fact about the amount and not about a rate.
            sum = try {
                Math.addExact(sum, if (cur == base) v else convert(v, r, Currencies.exponent(cur), Currencies.exponent(base)))
            } catch (_: ArithmeticException) {
                unrepresentable += cur
                continue
            }
        }
        return Result(sum, missing, unrepresentable)
    }
}
