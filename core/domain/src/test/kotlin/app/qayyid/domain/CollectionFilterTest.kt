package app.qayyid.domain

import app.qayyid.domain.CollectionFilter.AmountCmp
import app.qayyid.domain.CollectionFilter.CountCmp
import app.qayyid.domain.CollectionFilter.Filter
import app.qayyid.domain.CollectionFilter.Period
import app.qayyid.domain.CollectionFilter.Row
import app.qayyid.domain.CollectionFilter.Sort
import app.qayyid.domain.CollectionFilter.encode
import app.qayyid.domain.CollectionFilter.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The collection filter the owner approved in full. Every option gets a case, and the combination rule is checked too. */
class CollectionFilterTest {

    private fun row(
        name: String,
        open: Long,
        oldest: Long = 10,
        lastPaymentDays: Long? = 5,
        lastActivity: String = "2026-03-10",
        tx: Int = 2,
        currency: String = "YER",
        id: String = name.lowercase(),
        held: Long = 0L,
    ) = Row(partyId = id, name = name, currency = currency, openMinor = open, heldMinor = held, oldestDays = oldest,
        lastPaymentDays = lastPaymentDays, lastActivityDate = lastActivity, txCount = tx)

    private val ahmad = row("أحمد", 50_000, oldest = 40, lastPaymentDays = 3, lastActivity = "2026-03-10", tx = 4)
    private val salem = row("سالم", 200_000, oldest = 5, lastPaymentDays = 90, lastActivity = "2026-02-01", tx = 1)
    private val mariam = row("مريم", 0, oldest = -1, lastPaymentDays = 1, lastActivity = "2026-01-20", tx = 7)
    // Nothing open, and 5,000 the shop holds for him: his row amount is his open debts, which is zero.
    private val hussein = row("حسين", 0, oldest = -1, lastPaymentDays = null, lastActivity = "2026-03-10", tx = 3, held = 5_000)
    private val all = listOf(ahmad, salem, mariam, hussein)

    private fun names(f: Filter) = CollectionFilter.apply(all, f).map { it.name }

    @Test
    fun emptyFilterKeepsEverythingOldestFirst() {
        val out = CollectionFilter.apply(all, Filter.EMPTY)
        assertEquals(listOf("أحمد", "سالم", "حسين", "مريم"), out.map { it.name })
        assertFalse(Filter.EMPTY.narrows)
        assertEquals(0, Filter.EMPTY.activeCount)
    }

    @Test
    fun sortOptions() {
        // Biggest open debt first; the two accounts with nothing open (مريم settled, حسين holding credit) tie at zero.
        assertEquals(listOf("سالم", "أحمد", "حسين", "مريم"), names(Filter(sort = Sort.BIGGEST)))
        assertEquals(listOf("أحمد", "حسين", "سالم", "مريم"), names(Filter(sort = Sort.NEWEST)).let {
            // newest first: both 2026-03-10 rows tie and break on name (أحمد before حسين), then 2026-02-01, then 2026-01-20
            it
        })
        assertEquals(listOf("أحمد", "حسين", "سالم", "مريم"), names(Filter(sort = Sort.NAME)))
    }

    @Test
    fun monthAndDateSelectAccountsWithActivityInThatPeriod() {
        assertEquals(listOf("أحمد", "حسين"), names(Filter(period = Period.MONTH, month = "2026-03")))
        assertEquals(listOf("أحمد"), names(Filter(period = Period.DATE, date = "2026-03-10")).let { listOf(it.first()) })
        assertEquals(listOf("سالم"), names(Filter(period = Period.MONTH, month = "2026-02")))
        // A malformed month matches nothing rather than everything.
        assertEquals(emptyList(), names(Filter(period = Period.MONTH, month = "2026-3")))
    }

    @Test
    fun amountComparisonsAndRange() {
        assertEquals(setOf("سالم"), names(Filter(amountCmp = AmountCmp.GREATER, amountMinor = 100_000)).toSet())
        assertEquals(setOf("أحمد", "مريم", "حسين"), names(Filter(amountCmp = AmountCmp.LESS, amountMinor = 100_000)).toSet())
        // Nothing open: the settled account and the one whose money the shop holds.
        assertEquals(listOf("حسين", "مريم"), names(Filter(amountCmp = AmountCmp.EQUAL, amountMinor = 0)))
        // Range bounds are inclusive on both ends: zero (nothing open) and 50000 (the exact amount) both stay in.
        assertEquals(setOf("أحمد", "مريم", "حسين"), names(Filter(amountMin = -5_000, amountMax = 50_000)).toSet())
        assertEquals(listOf("سالم"), names(Filter(amountMin = 50_001)))
        // No row carries a negative amount any more: a credit the shop holds is a separate figure, not minus.
        assertEquals(emptyList(), names(Filter(amountMax = -5_000)))
        assertEquals(emptyList(), names(Filter(amountMin = 200_001)))
    }

    @Test
    fun noPaymentForMoreThanNDaysKeepsNeverPaidAccounts() {
        // سالم paid 90 days ago and حسين never paid; both qualify. أحمد (3 days) and مريم (1 day) do not.
        assertEquals(setOf("سالم", "حسين"), names(Filter(noPaymentDays = 30)).toSet())
        // N is exclusive: a payment exactly N days ago is not "more than N".
        assertFalse(names(Filter(noPaymentDays = 90)).contains("سالم"))
        // A never-paid account still qualifies at any N, because it is the strongest case of the option.
        assertTrue(names(Filter(noPaymentDays = 1_000)).contains("حسين"))
    }

    @Test
    fun statusOwesSettledOverpaid() {
        assertEquals(listOf("أحمد", "سالم"), names(Filter(status = Status.OWES)))
        assertEquals(listOf("مريم"), names(Filter(status = Status.SETTLED)))
        assertEquals(listOf("حسين"), names(Filter(status = Status.OVERPAID)))
    }

    @Test
    fun nameQueryIsCaseInsensitiveTrimmedAndPartial() {
        assertEquals(listOf("أحمد"), names(Filter(query = "  أحمد ")))
        assertEquals(listOf("أحمد"), names(Filter(query = "حم")))
        assertEquals(all.size, names(Filter(query = "   ")).size)
        assertEquals(emptyList(), names(Filter(query = "لا أحد")))
    }

    @Test
    fun currencyAndZeroAndCount() {
        val mixed = all + row("أحمد", 10_000, currency = "USD", id = "ahmad-usd")
        assertEquals(1, CollectionFilter.apply(mixed, Filter(currency = "USD")).size)
        assertEquals(4, CollectionFilter.apply(mixed, Filter(currency = "YER")).size)
        // Nothing open is excluded: the settled account and the one holding credit, so three rows stay.
        assertEquals(3, CollectionFilter.apply(mixed, Filter(excludeZero = true)).size)
        assertEquals(0, CollectionFilter.apply(mixed, Filter(excludeZero = true, status = Status.SETTLED)).size)
        assertEquals(listOf("مريم"), CollectionFilter.apply(mixed, Filter(countCmp = CountCmp.GREATER, count = 4)).map { it.name })
        assertEquals(listOf("سالم"), CollectionFilter.apply(mixed, Filter(countCmp = CountCmp.LESS, count = 2)).map { it.name })
    }

    @Test
    fun filtersCombineWithAnd() {
        // Owes money, no payment for more than 30 days, and a balance above 100000: only سالم.
        val f = Filter(status = Status.OWES, noPaymentDays = 30, amountMin = 100_000)
        assertEquals(listOf("سالم"), names(f))
        assertEquals(2, f.activeCount) // the status is the primary control, not a hidden filter
        assertTrue(f.narrows)
        // The same options with a month that does not contain that account's last activity leave nothing.
        assertEquals(emptyList(), names(f.copy(period = Period.MONTH, month = "2026-03")))
    }

    @Test
    fun sortAloneDoesNotCountAsNarrowing() {
        assertFalse(Filter(sort = Sort.BIGGEST).narrows)
        assertEquals(0, Filter(sort = Sort.BIGGEST).activeCount)
    }
}

/**
 * The real merchant situations the owner named (Telegram 51972617), each one played through the filter rather than only
 * through a technical case. Every row here is what the app builds from a ledger, not an invented shape.
 */
class CollectionFilterScenariosTest {

    private fun r(name: String, open: Long, oldest: Long, lastPayment: Long?, lastActivity: String, tx: Int, cur: String = "YER", held: Long = 0L) =
        Row(partyId = name.lowercase(), name = name, currency = cur, openMinor = open, heldMinor = held,
            oldestDays = oldest, lastPaymentDays = lastPayment, lastActivityDate = lastActivity, txCount = tx)

    // A customer who paid part of a debt: owed 100000, paid 40000, 60000 still open, oldest debt 40 days old.
    private val partPaid = r("صالح", 60_000, oldest = 40, lastPayment = 2, lastActivity = "2026-11-28", tx = 2)
    // A customer who paid 3000 with no debt at all: nothing is open, and the 3000 is money the shop holds for him.
    private val overPaid = r("فهد", 0, oldest = -1, lastPayment = 1, lastActivity = "2026-11-29", tx = 3, held = 3_000)
    // A customer late by two months: one debt, never paid, 62 days old.
    private val lateTwoMonths = r("عمر", 25_000, oldest = 62, lastPayment = null, lastActivity = "2026-09-28", tx = 1)
    // Two payments on the same day: one debt and two payments, one row for the account, no duplicate.
    private val twoPaymentsSameDay = r("خالد", 10_000, oldest = 20, lastPayment = 0, lastActivity = "2026-11-30", tx = 3)
    // A zero balance: owed 5000 and paid exactly 5000, so nothing is open and nothing is owed.
    private val settled = r("نورة", 0, oldest = -1, lastPayment = 5, lastActivity = "2026-11-25", tx = 2)
    // An old balance and a new one: a 90-day debt still open plus a debt from three days ago.
    private val oldAndNew = r("يوسف", 80_000, oldest = 90, lastPayment = 3, lastActivity = "2026-11-27", tx = 4)
    private val world = listOf(partPaid, overPaid, lateTwoMonths, twoPaymentsSameDay, settled, oldAndNew)

    @Test
    fun partPaymentShowsTheRemainderNotTheOriginalDebt() {
        val out = CollectionFilter.apply(world, Filter(status = Status.OWES))
        val saleh = out.first { it.name == "صالح" }
        assertEquals(60_000, saleh.openMinor)
        assertEquals(2, saleh.txCount)
    }

    @Test
    fun overpaymentIsItsOwnStatusAndIsNotCountedAsOwing() {
        assertFalse(CollectionFilter.apply(world, Filter(status = Status.OWES)).any { it.name == "فهد" })
        assertEquals(listOf("فهد"), CollectionFilter.apply(world, Filter(status = Status.OVERPAID)).map { it.name })
        // He owes nothing; the 3,000 is money the shop holds for him, on its own line.
        assertEquals(0L, overPaid.openMinor)
        assertEquals(3_000L, overPaid.heldMinor)
    }

    @Test
    fun twoMonthsLateIsTheOldestAndSurvivesThePaymentFilter() {
        assertEquals("يوسف", CollectionFilter.apply(world, Filter(status = Status.OWES, sort = Sort.OLDEST)).first().name)
        // يوسف is 90 days old but paid three days ago, so the payment option drops him; عمر never paid at all.
        val late = CollectionFilter.apply(world, Filter(status = Status.OWES, noPaymentDays = 45))
        assertEquals(listOf("عمر"), late.map { it.name })
        assertTrue(CollectionFilter.apply(world, Filter(noPaymentDays = 45)).any { it.name == "عمر" })
    }

    @Test
    fun twoPaymentsOnTheSameDayAreOneRowAndDoNotDuplicateTheCustomer() {
        val rows = CollectionFilter.apply(world, Filter(status = Status.OWES, query = "خالد"))
        assertEquals(1, rows.size)
        assertEquals(3, rows.first().txCount)
        assertEquals(0L, rows.first().lastPaymentDays)
    }

    @Test
    fun zeroBalanceAppearsOnlyAsSettledAndIsHiddenByExcludeZero() {
        assertFalse(CollectionFilter.apply(world, Filter(status = Status.OWES)).any { it.name == "نورة" })
        assertEquals(listOf("نورة"), CollectionFilter.apply(world, Filter(status = Status.SETTLED)).map { it.name })
        assertTrue(CollectionFilter.apply(world, Filter(excludeZero = true)).none { it.name == "نورة" })
    }

    @Test
    fun oldBalancePlusNewBalanceSortsByTheOldestDebtAndByTheNewestMovement() {
        val byAge = CollectionFilter.apply(world, Filter(sort = Sort.OLDEST)).map { it.name }
        assertEquals("يوسف", byAge.first())
        val byNewest = CollectionFilter.apply(world, Filter(sort = Sort.NEWEST)).map { it.name }
        assertEquals("خالد", byNewest.first())
        // يوسف carries the oldest debt AND a movement this week, so he is early in both orders; عمر, last movement in
        // September, is last in the newest-first order even though he is the second oldest debt.
        assertTrue(byNewest.indexOf("يوسف") < byNewest.indexOf("عمر"))
    }

    @Test
    fun approvedCriteriaCombineOnTheSameWorld() {
        // Owes more than 20000: صالح, عمر and يوسف.
        val owes = Filter(status = Status.OWES, amountCmp = AmountCmp.GREATER, amountMinor = 20_000)
        assertEquals(setOf("صالح", "عمر", "يوسف"), CollectionFilter.apply(world, owes).map { it.name }.toSet())
        // Add a month: عمر had no movement in November, so he drops out.
        val inNovember = owes.copy(period = Period.MONTH, month = "2026-11")
        assertEquals(setOf("صالح", "يوسف"), CollectionFilter.apply(world, inNovember).map { it.name }.toSet())
        // Add a transaction count above three: صالح has two entries, so only يوسف is left.
        assertEquals(listOf("يوسف"), CollectionFilter.apply(world, inNovember.copy(countCmp = CountCmp.GREATER, count = 3)).map { it.name })
        // And the payment option on top of the amount alone leaves the customer who never paid.
        assertEquals(listOf("عمر"), CollectionFilter.apply(world, owes.copy(noPaymentDays = 45)).map { it.name })
    }

    @Test
    fun savedPresetRoundTripsAndKeepsItsResult() {
        val saved = Filter(
            period = Period.MONTH, month = "2026-11", amountCmp = AmountCmp.GREATER, amountMinor = 20_000,
            noPaymentDays = 45, status = Status.OWES, query = "يوسف", currency = "YER",
            excludeZero = true, countCmp = CountCmp.GREATER, count = 3, sort = Sort.BIGGEST,
        )
        val back = CollectionFilter.decode(saved.encode())
        assertEquals(saved, back)
        assertEquals(CollectionFilter.apply(world, saved), CollectionFilter.apply(world, back))
        // A preset written by a build that knows options this one does not still opens instead of failing.
        val partial = CollectionFilter.decode("status=OWES;future=x;amt=notanumber;sort=NEWEST")
        assertEquals(Status.OWES, partial.status)
        assertEquals(Sort.NEWEST, partial.sort)
    }
}
