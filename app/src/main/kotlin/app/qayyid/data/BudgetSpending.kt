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

/**
 * What came in during a budget's own period, in its own currency, from the same rows the spending side reads.
 *
 * The mirror of [spentInCategory], deliberately: kind INCOME instead of EXPENSE, and the same three other conditions - not cancelled, the
 * budget's currency, inside the budget's own period. The rows are the cashbook's unified list, so both kinds of income the app records are
 * here and neither is a second rule: what he typed into the till as income, and the customers' payments that the cashbook already counts as
 * cash (CashbookAggregator.unifiedItems, kind INCOME, the reserved «تحصيل» category). A supplier payment is EXPENSE and never lands here, and
 * a payment the merchant marked as not cash is not in the list at all.
 *
 * No conversion and no cross-currency total: a budget in USD reads the income recorded in USD, because the app has no rates and will not
 * invent one (Budgets.kt's own rule). The period is the budget's, not the calendar month, so a term or a season measures its own income.
 */
internal fun incomeInPeriod(items: List<CashItem>, currency: String, period: Budgets.Period, today: String): Long =
    items.filter {
        it.kind == CashKind.INCOME && !it.cancelled && it.currency == currency && period.contains(it.dateIso) &&
            // Income is what came in, and every other cash surface in this app stops at today: the cashbox card, Home Stats and
            // the export all cap their windows there (CashbookScreens.kt:425-444, 2561-2565; HomeStats.kt:37-43). Without this a
            // future-dated row that already exists on disk - restored from a backup, or written before the future-date guard -
            // counted as budget income and could suppress the over-income warning, while every other surface refused to count it
            // (Fateh's income sweep, 22 Dec 2026). The spend side needs nothing: a future-dated expense cannot be entered.
            it.dateIso <= today
    }.sumOf { it.amountMinor }
