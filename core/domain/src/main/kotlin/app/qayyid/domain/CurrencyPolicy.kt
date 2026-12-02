package app.qayyid.domain

/**
 * Which currencies a plan may use, and which may be switched off. One place, because three surfaces ask the question
 * (the transaction chips, the cashbook bar, the currencies screen) and a rule written three times drifts three ways.
 *
 * Free tier, the owner's own rule: the country currency, USD, and anything the books already use. Everything else needs
 * Pro. "Already used" is deliberately the data, not the enabled list: a currency the merchant has entries in must keep
 * working whatever happens to his licence, and a Pro lapse must never make his own records unreachable.
 */
object CurrencyPolicy {
    /** The one foreign currency the free tier always allows. */
    const val FREE_FOREIGN = "USD"

    fun freeAllowed(code: String, countryCurrency: String, inUse: Set<String>): Boolean {
        val c = code.trim().uppercase()
        return c.isNotEmpty() && (c == countryCurrency.trim().uppercase() || c == FREE_FOREIGN || c in inUse.map { it.trim().uppercase() })
    }

    fun allowed(code: String, countryCurrency: String, inUse: Set<String>, pro: Boolean): Boolean =
        pro || freeAllowed(code, countryCurrency, inUse)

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
