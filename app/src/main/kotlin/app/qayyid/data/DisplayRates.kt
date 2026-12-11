package app.qayyid.data

import app.qayyid.domain.FxEstimate

/**
 * The display currency and the rates a money string converts with, readable from anywhere a money string is built.
 *
 * One place resolves a rate, so the "no rate means no equivalent, never a guess" rule cannot be implemented three
 * different ways. The currency name comes from the book ([set]); the rates come only from [SessionRates], which holds
 * what the person typed in this session - a stored rate cannot reach a number here, because there is none to read.
 */
object DisplayRates {
    @Volatile private var storedBase: String = ""

    /** The session's choice when the one-currency view is on, the book's own currency otherwise. */
    val base: String get() = SessionRates.base ?: storedBase
    val rates: Map<String, Long> get() = SessionRates.rates

    fun set(base: String) {
        storedBase = base.trim().uppercase()
    }

    /**
     * The amount in the display currency, or null when there is nothing honest to show: no display currency, the amount
     * is already in it, the amount is zero, that currency has no rate, or the conversion rounds to zero. A null renders
     * as no equivalent at all.
     *
     * The zero check is here, not in a formatting wrapper, so every caller inherits it: a nonzero amount that converts
     * below the smallest unit of the display currency would otherwise show "≈ 0.00", which reads as worth nothing.
     */
    fun equivalentMinor(amountMinor: Long, currency: String): Long? {
        val b = base
        if (b.isEmpty() || amountMinor == 0L || currency.trim().uppercase() == b) return null
        val r = SessionRates.rates[currency.trim().uppercase()] ?: return null
        val converted = runCatching {
            FxEstimate.convert(amountMinor, r, app.qayyid.domain.Currencies.exponent(currency), app.qayyid.domain.Currencies.exponent(b))
        }.getOrNull() ?: return null
        return if (converted == 0L) null else converted
    }
}
