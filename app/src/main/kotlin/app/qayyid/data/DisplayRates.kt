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
     * is already in it, the amount is zero, or that currency has no rate. A null renders as no equivalent at all.
     */
    fun equivalentMinor(amountMinor: Long, currency: String): Long? {
        val b = baseCode
        if (b.isEmpty() || amountMinor == 0L || currency.trim().uppercase() == b) return null
        val r = ratesByCode[currency.trim().uppercase()] ?: return null
        return runCatching { FxEstimate.convert(amountMinor, r) }.getOrNull()
    }
}
