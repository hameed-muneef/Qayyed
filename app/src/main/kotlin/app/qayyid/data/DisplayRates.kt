package app.qayyid.data

import app.qayyid.domain.FxEstimate

/**
 * The display currency and its rates, readable from anywhere a money string is built.
 *
 * One place resolves a rate, so the "no rate means no equivalent, never a guess" rule cannot be implemented three
 * different ways. Set from the snapshot load ([set]); read synchronously by the formatting wrapper in the UI layer.
 * Display only: nothing here ever writes an entry, and nothing here reaches a statement or an export.
 */
object DisplayRates {
    @Volatile private var baseCode: String = ""
    @Volatile private var ratesByCode: Map<String, Long> = emptyMap()

    val base: String get() = baseCode
    val rates: Map<String, Long> get() = ratesByCode

    fun set(base: String, rates: Map<String, Long>) {
        baseCode = base.trim().uppercase()
        ratesByCode = rates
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
        val b = baseCode
        if (b.isEmpty() || amountMinor == 0L || currency.trim().uppercase() == b) return null
        val r = ratesByCode[currency.trim().uppercase()] ?: return null
        val converted = runCatching { FxEstimate.convert(amountMinor, r) }.getOrNull() ?: return null
        return if (converted == 0L) null else converted
    }
}
