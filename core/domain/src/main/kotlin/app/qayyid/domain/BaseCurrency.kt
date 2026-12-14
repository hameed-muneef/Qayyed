package app.qayyid.domain

/**
 * Base-currency selection and estimate rules for the display-only exchange-rate estimate (SCREEN_SPECS section 8).
 * Pure logic, no UI, no labels. It never touches the ledger.
 *
 * Rules:
 *  - The base currency defaults to the shop's country currency until the user picks one.
 *  - A pick must be a currency that is in use in the books or the country currency (a currency is listed once it appears in the books).
 *  - Non-base currencies in use need a rate; the base itself counts at rate 1 and needs none.
 *  - The estimate is shown only when two or more currencies are in use.
 *  - A currency with no rate is left out of the total and listed as missing (see [FxEstimate.total]).
 */
object BaseCurrency {
    /** Chosen base, or the country currency when nothing was chosen (or the stored choice is blank). */
    fun effective(chosen: String?, countryCurrency: String): String =
        chosen?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: countryCurrency.trim().uppercase()

    /** Currencies that can be picked as base: those in use plus the country currency, sorted, distinct. */
    fun candidates(inUse: Collection<String>, countryCurrency: String): List<String> =
        (inUse.map { it.trim().uppercase() } + countryCurrency.trim().uppercase()).filter { it.isNotEmpty() }.distinct().sorted()

    /** Returns the normalised code when [pick] is a valid base choice, else null. */
    fun validate(pick: String, inUse: Collection<String>, countryCurrency: String): String? {
        val code = pick.trim().uppercase()
        return code.takeIf { it in candidates(inUse, countryCurrency) }
    }

    /** Non-base currencies in use, sorted: the ones listed on the rates screen. */
    fun needingRates(base: String, inUse: Collection<String>): List<String> =
        inUse.map { it.trim().uppercase() }.filter { it.isNotEmpty() && it != base }.distinct().sorted()

    /** Estimate is shown only when two or more distinct currencies are in use. */
    fun showEstimate(inUse: Collection<String>): Boolean =
        inUse.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().size >= 2

    /**
     * Rates after the base changes. Rates are stored as "1 <cur> = x <base>" (scaled 10^6).
     * Rule given in the parent's patch-4 message: do not drop everything. If the new base had a stored rate rN
     * (1 new = rN old), a rate rX becomes rX / rN, and the old base becomes 1 / rN. Rates that cannot be derived
     * (no rN, no rX, or a result outside 1..MAX_RATE_SCALED) are dropped and show as missing. The new base never has a rate.
     */
    fun ratesAfterBaseChange(oldBase: String, newBase: String, rates: Map<String, Long>): Map<String, Long> {
        if (oldBase == newBase) return rates.filterKeys { it != newBase }
        val rn = rates[newBase]?.takeIf { it > 0 } ?: return emptyMap()
        val s = FxEstimate.SCALE
        val out = HashMap<String, Long>()
        fun put(cur: String, num: java.math.BigInteger) {
            val q = num.multiply(java.math.BigInteger.valueOf(s)).add(java.math.BigInteger.valueOf(rn / 2)).divide(java.math.BigInteger.valueOf(rn))
            if (q.signum() > 0 && q <= java.math.BigInteger.valueOf(FxEstimate.MAX_RATE_SCALED)) out[cur] = q.toLong()
        }
        for ((c, r) in rates) if (c != newBase && c != oldBase && r > 0) put(c, java.math.BigInteger.valueOf(r))
        put(oldBase, java.math.BigInteger.valueOf(s))
        return out
    }

    /**
     * [missing] is currencies with no rate typed; [unrepresentable] is currencies whose conversion cannot be represented at all. They are two
     * different facts with two different words, and this class used to keep only the first: the total was computed correctly but the reason a
     * currency was left out was thrown away before any surface could say it. Carried through now, so a caller cannot inherit the loss by
     * accident. (The Home card does not use this function - it converts through totalInBase and already renders both notes - so this is a
     * correctness fix to the model, not a change to what a merchant sees today.)
     */
    class Estimate(val base: String, val totalMinor: Long, val missing: List<String>, val unrepresentable: List<String> = emptyList())

    /** Estimate for the home card, or null when it must not be shown. Amounts of zero do not count as "in use". */
    fun estimate(base: String, amounts: List<Pair<String, Long>>, rates: Map<String, Long>): Estimate? {
        val inUse = amounts.filter { it.second != 0L }.map { it.first }
        if (!showEstimate(inUse)) return null
        val r = FxEstimate.total(base, amounts, rates)
        return Estimate(base, r.totalMinor, r.missing.distinct(), r.unrepresentable.distinct())
    }
}
