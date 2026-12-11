package app.qayyid.domain

/**
 * Which currencies a plan may use, and which may be switched off. One place, because three surfaces asked the question
 * (the transaction chips, the cashbook bar, the currencies screen) and a rule written three times drifts three ways.
 *
 * No plan rule is applied now. The owner lifted the D-11 split on 11 Dec 2026: every feature is free until the 300-entry
 * counter is built, so every currency the app knows can be chosen, added and written on a book with no token. The
 * question keeps its one home, so the 300 model puts its rule back here and every caller follows without a change.
 */
object CurrencyPolicy {
    /** The one foreign currency the old free tier allowed. Dormant: [allowed] applies no rule at all now. */
    const val FREE_FOREIGN = "USD"

    /**
     * The D-11 free rule, kept for the 300 model: the country currency, USD, and anything the books already hold entries
     * in. "Already used" is deliberately the data, not the enabled list: a currency the merchant has entries in must keep
     * working whatever happens to his licence, and a lapsed plan must never make his own records unreachable.
     */
    fun freeAllowed(code: String, countryCurrency: String, inUse: Set<String>): Boolean {
        val c = code.trim().uppercase()
        return c.isNotEmpty() && (c == countryCurrency.trim().uppercase() || c == FREE_FOREIGN || c in inUse.map { it.trim().uppercase() })
    }

    /**
     * True for every code, whatever the country, the data or the plan. The arguments stay in the signature so the 300
     * model can read them again without touching a caller; until then nothing is refused here.
     */
    @Suppress("UNUSED_PARAMETER")
    fun allowed(code: String, countryCurrency: String, inUse: Set<String>, pro: Boolean): Boolean = true

    /** Why a currency may not be switched off. */
    sealed interface Disable {
        data object Ok : Disable
        /** The country currency anchors the free tier and the default. */
        data object Country : Disable
        /** New entries would start in a currency the database refuses to write. */
        data object Default : Disable
        /** Every amount is also shown in it: switching it off would leave the equivalents with nothing to convert to. */
        data object Display : Disable
        /** It holds records: debts, payments, reversals or cashbook entries. */
        data class InUse(val records: Int) : Disable
    }

    /**
     * A currency holding anything is never switched off. Every money surface reads the currencies that have data, so a
     * disabled one would leave its debts in the table but gone from aging, reminders and the collection screen: money
     * that still exists and cannot be seen. There is no override.
     */
    fun canDisable(code: String, countryCurrency: String, defaultCurrency: String, displayCurrency: String, records: Int): Disable {
        val c = code.trim().uppercase()
        if (c == countryCurrency.trim().uppercase()) return Disable.Country
        if (c == defaultCurrency.trim().uppercase()) return Disable.Default
        if (c == displayCurrency.trim().uppercase()) return Disable.Display
        if (records > 0) return Disable.InUse(records)
        return Disable.Ok
    }
}
