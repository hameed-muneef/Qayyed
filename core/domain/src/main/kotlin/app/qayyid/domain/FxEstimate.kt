package app.qayyid.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * Display-only exchange-rate estimate (owner, Telegram 33014479; spec SCREEN_SPECS section 8).
 * It never touches the ledger. Rates are integers scaled by 10^6: "1 USD = 500 YER" is stored as 500_000_000.
 * Amounts are integer minor units, the same exponent for every currency (D-1). Rounding: half away from zero, once per currency.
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

    /** Converts minor units of a foreign currency into minor units of the base currency. Half away from zero. */
    fun convert(amountMinor: Long, rateScaled: Long): Long {
        require(rateScaled > 0)
        val num = BigInteger.valueOf(amountMinor).multiply(BigInteger.valueOf(rateScaled))
        val den = BigInteger.valueOf(SCALE)
        val qr = num.abs().divideAndRemainder(den)
        var q = qr[0]
        if (qr[1].shiftLeft(1) >= den) q = q.add(BigInteger.ONE)
        if (num.signum() < 0) q = q.negate()
        if (q.bitLength() > 63) throw ArithmeticException("overflow")
        return q.toLong()
    }

    class Result(val totalMinor: Long, val missing: List<String>)

    /**
     * Total in the base currency of per-currency amounts. The base currency counts at rate 1.
     * A currency with no rate is left out and listed in [Result.missing].
     */
    fun total(base: String, amounts: List<Pair<String, Long>>, rates: Map<String, Long>): Result {
        var sum = 0L
        val missing = ArrayList<String>()
        for ((cur, v) in amounts) {
            if (v == 0L) continue
            val r = if (cur == base) SCALE else rates[cur]
            if (r == null) { missing += cur; continue }
            // An estimate that cannot be represented in a Long is not clamped to a made-up number:
            // that currency degrades to the same unavailable state a missing rate produces.
            sum = try {
                Math.addExact(sum, if (cur == base) v else convert(v, r))
            } catch (_: ArithmeticException) {
                missing += cur
                continue
            }
        }
        return Result(sum, missing)
    }
}
