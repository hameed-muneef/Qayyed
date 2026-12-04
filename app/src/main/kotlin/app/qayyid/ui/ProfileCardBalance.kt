package app.qayyid.ui

/**
 * What the collapsed balance card shows for a party's per-currency balances (already sorted by currency code).
 *
 * Nothing is owed only when every currency is at zero. Deciding it from the first currency alone muted the card, and
 * showed a zero, over a real balance in a later currency (AED net zero sorting ahead of SAR 300).
 * The collapsed figure is the first currency that has a balance; when all are zero it is the first one.
 */
internal data class BalanceCardState(val nothingOwed: Boolean, val primary: Pair<String, Long>?)

internal fun balanceCardState(bal: List<Pair<String, Long>>): BalanceCardState =
    BalanceCardState(
        nothingOwed = bal.all { it.second == 0L },
        primary = bal.firstOrNull { it.second != 0L } ?: bal.firstOrNull(),
    )
