package app.qayyid.data

import app.qayyid.domain.Budgets

/**
 * What was actually spent in one category, in one currency, inside one period, from the cashbook's own rows.
 *
 * Cancelled rows count nothing (the cashbook already shows them marked and excludes them from its totals, and a budget that counted
 * them would disagree with the screen beside it). Only expenses count: a budget is about money going out.
 *
 * This lives in the data layer, beside the cashbook, because two surfaces depend on it and they must not each carry their own copy:
 * the budget screen draws the figure and the list behind it from here, and the warning that reaches him on the phone counts with the
 * same function. A second copy in the notification is how a phone ends up telling a merchant a number the screen beside him does not
 * show - identical today, drifting the moment anyone changes what counts as spending.
 */
internal fun spentInCategory(items: List<CashItem>, currency: String, period: Budgets.Period, category: String): Long =
    itemsInCategory(items, currency, period, category).sumOf { it.amountMinor }

/**
 * The rows behind a line, in the order the cashbook holds them. The figure and the list it opens come from this one function, so a
 * line can never show a total that the rows under it do not add up to.
 */
internal fun itemsInCategory(items: List<CashItem>, currency: String, period: Budgets.Period, category: String): List<CashItem> =
    items.filter {
        it.kind == CashKind.EXPENSE && !it.cancelled && it.currency == currency &&
            it.category == category && period.contains(it.dateIso)
    }
