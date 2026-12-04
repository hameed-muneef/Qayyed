package app.qayyid.ui

/**
 * What the collapsed balance card shows for a party's per-currency balances (already sorted by currency code).
 *
 * Nothing is owed only when every currency is at zero. Deciding it from the first currency alone muted the card, and
 * showed a zero, over a real balance in a later currency (AED net zero sorting ahead of SAR 300).
 * The collapsed figure is the currency whose amount is the largest by magnitude: the card has room for one figure, and
 * the one that matters is the biggest, whichever way it stands. The word drawn beside it says which way that is, so a
 * credit named ahead of a smaller debt cannot be read as money owed. Equal magnitudes keep the earlier currency in the
 * list (maxByOrNull returns the first maximum), so the shop's currency order is the tie-break and the choice is
 * deterministic. When every currency is zero the figure is the first currency.
 */
internal data class BalanceCardState(val nothingOwed: Boolean, val primary: Pair<String, Long>?)

internal fun balanceCardState(bal: List<Pair<String, Long>>): BalanceCardState =
    BalanceCardState(
        nothingOwed = bal.all { it.second == 0L },
        primary = bal.filter { it.second != 0L }
            .maxByOrNull { app.qayyid.export.Unsigned.magnitude(it.second) }
            ?: bal.firstOrNull(),
    )
