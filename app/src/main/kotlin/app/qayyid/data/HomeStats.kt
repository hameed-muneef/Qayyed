package app.qayyid.data

import app.qayyid.domain.Side
import java.time.LocalDate

/**
 * The personal Home's statistics block: four figures per currency, in the owner's words (19 Dec 2026).
 *
 * His structure, exactly: «المصروف» and «المدخولات» for the cash box, then «ديون لي» and «ديون علي» for the debts. And his rule on
 * currencies: no conversion at all - «لو في أكثر من اعمله احصائيات على كل عملة» - so each currency is summed only in itself and gets its
 * own group, the display currency's group first; the display currency is always drawn and the others only when they have a figure in the
 * period. A merchant with one currency sees one group and no currency chrome.
 *
 * All four figures belong to the chosen period (the owner's answer of 19 Dec 2026: «ايوة» - the debts are period-based too):
 * - «المصروف» and «المدخولات» are cash flows over the period;
 * - «ديون لي» and «ديون علي» are the debts RAISED inside it, in [debtsRaisedIn], so week, month and year are three different sets of all
 *   four numbers and not three labels over one month.
 */
data class HomeStatsGroup(
    val currency: String,
    val cashOutMinor: Long,
    val cashInMinor: Long,
    val debtMineMinor: Long,
    val debtOnMeMinor: Long,
)

/** The period the block is showing. The owner's default is the month. */
enum class HomeStatsPeriod { WEEK, MONTH, YEAR }

/**
 * The range a period covers, ending today.
 *
 * Week is the app's own week, [CashbookWeek]: Saturday through Friday, so «هذا الأسبوع» starts on the Saturday it falls in - the same
 * first day every cashbook period that says "this week" uses. Month is the first of the month. Year is 1 January, which is what the word
 * means to him (the parent's decision of 19 Dec 2026, not a rolling twelve months).
 */
fun homeStatsRange(period: HomeStatsPeriod, today: LocalDate): Pair<String, String> {
    val from = when (period) {
        HomeStatsPeriod.WEEK -> CashbookWeek.startOf(today)
        HomeStatsPeriod.MONTH -> today.withDayOfMonth(1)
        HomeStatsPeriod.YEAR -> today.withDayOfYear(1)
    }
    return from.toString() to today.toString()
}

/**
 * The groups the block draws, in the order it draws them: the display currency first when the book holds it, then the rest in the order
 * the book already uses.
 *
 * The book's own display currency always gets its group, even when all four figures are zero: a quiet week shows his own currency at zero
 * rather than an empty block. Every other currency gets a group only when one of its four figures is non-zero, so a currency he has
 * switched on and has not touched this week is not a row of zeros under a currency name. A currency whose only figure is a debt raised in
 * the period still counts, so a debt in USD does not vanish because nothing was spent in USD.
 */
fun homeStatsGroups(
    cashItems: List<CashItem>,
    receivable: Map<String, Long>,
    payable: Map<String, Long>,
    usageOrder: List<String>,
    displayCurrency: String?,
    from: String,
    to: String,
): List<HomeStatsGroup> {
    val currencies = LinkedHashSet<String>()
    cashItems.forEach { currencies.add(it.currency) }
    // The book's own display currency gets its group whether or not a row mentions it: a book with no enabled currency row and no
    // entries drew its three chips with nothing underneath them (audit, 20 Dec 2026). The filter below already keeps that group at
    // zero on purpose; it could not, because the group was never built.
    displayCurrency?.let { currencies.add(it) }
    receivable.keys.forEach { currencies.add(it) }
    payable.keys.forEach { currencies.add(it) }
    val ordered = currencies.sortedWith(
        compareBy({ it != displayCurrency }, { usageOrder.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it })
    )
    return ordered.map { cur ->
        val summary = CashbookAggregator.summarize(cashItems, cur, from, to)
        HomeStatsGroup(
            currency = cur,
            cashOutMinor = summary.expenseMinor,
            cashInMinor = summary.incomeMinor,
            debtMineMinor = receivable[cur] ?: 0L,
            debtOnMeMinor = payable[cur] ?: 0L,
        )
    }.filter { g ->
        // The book's own display currency always keeps its group, zero or not: an empty block under the title reads as broken on a quiet
        // week, and the merchant should see his own currency at zero rather than nothing (decision of 19 Dec 2026). Every other currency
        // appears only when one of its four figures is non-zero - the clutter was three unused currencies beside the real one.
        g.currency == displayCurrency ||
            g.cashOutMinor != 0L || g.cashInMinor != 0L || g.debtMineMinor != 0L || g.debtOnMeMinor != 0L
    }
}

/**
 * The debts raised inside a period, per currency, in one direction.
 *
 * The sum itself is [Snapshot.flow] - the one debt calculation the app already has - so this is only the per-currency shape the block
 * draws. The date that decides the period is the entry's own date, LedgerEntryEntity.entryDate: the date the debts screen prints on the
 * row and the date the merchant typed when he recorded the debt. Not the party's first line and not an allocation's date, which would
 * move a debt into a week it was not raised in.
 *
 * Payments never subtract here: this is what was lent in the period, not what is still owed on it. A cancelled debt is not a debt that
 * was raised, so flow leaves the rows a REVERSAL points at out.
 */
fun debtsRaisedIn(snapshot: Snapshot, side: Side, from: String, to: String): Map<String, Long> =
    (snapshot.currencies + snapshot.inUseCurrencies).distinct()
        .associateWith { snapshot.flow("DEBT", side, it, from, to) }
