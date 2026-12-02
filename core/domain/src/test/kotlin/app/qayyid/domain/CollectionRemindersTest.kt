package app.qayyid.domain

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import app.qayyid.domain.CollectionReminders.AgeBucket
import app.qayyid.domain.CollectionReminders.OpenItem
import app.qayyid.domain.CollectionReminders.ReminderState

/** Test fixture: (date, amount) pairs become FifoDebts with a deterministic content id, so shuffling the input changes nothing.
 *  File-level so both test classes in this file use one definition. */
private fun fd(debts: List<Pair<String, Long>>): List<CollectionReminders.FifoDebt> {
    val seen = HashMap<Pair<String, Long>, Int>()
    return debts.map { p ->
        val n = (seen[p] ?: 0).also { seen[p] = it + 1 }
        CollectionReminders.FifoDebt("${p.first}#${p.second}#$n", p.first, p.second)
    }
}

class CollectionRemindersTest {
    private fun item(date: String, minor: Long, currency: String = "YER", party: String = "p1", side: Side = Side.RECEIVABLE) =
        OpenItem(party, side, currency, date, minor)

    private fun assess(items: List<OpenItem>, state: ReminderState = ReminderState(), today: String) =
        CollectionReminders.assess("p1", Side.RECEIVABLE, "YER", items, state, today)

    // ---- bucket boundaries (D-27: 0-30, 31-60, 61-90, 90+ read as 91+) ----

    @Test fun bucketBoundaries() {
        assertEquals(AgeBucket.FRESH, CollectionReminders.bucketOf(0))
        assertEquals(AgeBucket.FRESH, CollectionReminders.bucketOf(30))
        assertEquals(AgeBucket.DUE, CollectionReminders.bucketOf(31))
        assertEquals(AgeBucket.DUE, CollectionReminders.bucketOf(60))
        assertEquals(AgeBucket.OVERDUE, CollectionReminders.bucketOf(61))
        assertEquals(AgeBucket.OVERDUE, CollectionReminders.bucketOf(90))
        assertEquals(AgeBucket.SEVERELY_OVERDUE, CollectionReminders.bucketOf(91))
        assertEquals(AgeBucket.SEVERELY_OVERDUE, CollectionReminders.bucketOf(10_000))
    }

    @Test fun ageInDaysBetweenIsoDates() {
        assertEquals(31, CollectionReminders.ageInDays("2026-01-01", "2026-02-01"))
        assertEquals(-1, CollectionReminders.ageInDays("2026-02-01", "2026-01-31"))
        assertEquals(29, CollectionReminders.ageInDays("2026-12-03", "2027-01-01")) // across year end
    }


    // ---- FIFO aging estimate (D-27: payments off the oldest debts first) ----

    @Test fun fifoTakesPaymentsOffOldestFirst() {
        val debts = listOf("2026-01-01" to 1_000L, "2026-02-01" to 2_000L, "2026-03-01" to 3_000L)
        assertEquals(
            listOf("2026-02-01" to 500L, "2026-03-01" to 3_000L),
            CollectionReminders.fifoOpen(fd(debts), 2_500),
        )
        assertEquals(debts, CollectionReminders.fifoOpen(fd(debts), 0))
        assertEquals(emptyList(), CollectionReminders.fifoOpen(fd(debts), 6_000))
        assertEquals(emptyList(), CollectionReminders.fifoOpen(fd(debts), 9_999)) // overpayment opens nothing
    }

    @Test fun fifoSortsUnsortedInputByDate() {
        val debts = listOf("2026-03-01" to 3_000L, "2026-01-01" to 1_000L)
        assertEquals(listOf("2026-03-01" to 3_000L), CollectionReminders.fifoOpen(fd(debts), 1_000))
    }

    @Test fun fifoTieBreaksSameDateDebtsById() {
        // Two debts on one date, passed newest-id first: the id decides which the payment covers first,
        // the same order the write path allocates by (entryDate, id). 150 off leaves 50 of debt "a", all 300 of debt "b".
        val debts = listOf(
            CollectionReminders.FifoDebt("b", "2026-03-01", 300),
            CollectionReminders.FifoDebt("a", "2026-03-01", 200),
        )
        assertEquals(listOf("2026-03-01" to 50L, "2026-03-01" to 300L), CollectionReminders.fifoOpen(debts, 150))
    }

    // ---- assessment rules ----

    @Test fun noOpenItemsMeansNoReminder() {
        val a = assess(emptyList(), today = "2026-06-01")
        assertFalse(a.due)
        assertNull(a.nextReminderDate)
        assertNull(a.bucket)
        assertEquals(0, a.outstandingMinor)
    }

    @Test fun freshDebtWaitsUntilItTurns31() {
        val a = assess(listOf(item("2026-05-10", 5_000)), today = "2026-06-01")
        assertEquals(AgeBucket.FRESH, a.bucket)
        assertFalse(a.due)
        assertEquals("2026-06-10", a.nextReminderDate) // oldest date + 31 days
        assertEquals(CollectionReminders.REMAINING_CUSTOMER, a.remainingWording)
    }

    @Test fun freshNextReminderIsEarliestCrossingOfAnyItem() {
        val a = assess(listOf(item("2026-05-20", 1_000), item("2026-05-05", 1_000)), today = "2026-06-01")
        assertEquals("2026-06-05", a.nextReminderDate)
    }

    @Test fun dueTierRemindsImmediatelyWhenNeverReminded() {
        val a = assess(listOf(item("2026-04-15", 5_000)), today = "2026-06-01") // 47 days old
        assertEquals(AgeBucket.DUE, a.bucket)
        assertTrue(a.due)
        assertEquals("2026-06-01", a.nextReminderDate)
    }

    @Test fun weeklyCadenceAfterLastReminder() {
        val items = listOf(item("2026-04-15", 5_000))
        val reminded = ReminderState(lastRemindedAt = "2026-05-28")
        assertFalse(assess(items, reminded, "2026-06-03").due) // 6 days later
        val due = assess(items, reminded, "2026-06-04") // exactly 7 days later
        assertTrue(due.due)
        assertEquals("2026-06-04", due.nextReminderDate)
    }

    @Test fun perCustomerIntervalOverridesDefault() {
        val items = listOf(item("2026-04-15", 5_000))
        val state = ReminderState(lastRemindedAt = "2026-05-28", intervalDays = 3)
        assertTrue(assess(items, state, "2026-06-01").due) // 4 days later, interval 3
        assertFalse(assess(items, state, "2026-05-30").due)
    }

    @Test fun snoozeSuppressesUntilItsDate() {
        val items = listOf(item("2026-04-15", 5_000))
        val state = ReminderState(snoozedUntil = "2026-06-10")
        val before = assess(items, state, "2026-06-01")
        assertFalse(before.due)
        assertEquals("2026-06-10", before.nextReminderDate)
        // On the snooze date itself the snooze is over and no lastRemindedAt exists, so it is due.
        assertTrue(assess(items, state, "2026-06-10").due)
    }

    @Test fun dismissedAccountsNeverRemind() {
        val a = assess(listOf(item("2026-01-01", 5_000)), ReminderState(dismissed = true), "2026-06-01")
        assertFalse(a.due)
        assertNull(a.nextReminderDate)
        assertEquals(AgeBucket.SEVERELY_OVERDUE, a.bucket) // bucket still reported for the collection list
    }

    @Test fun stateHelpers() {
        val s = ReminderState()
        val snoozed = CollectionReminders.snooze(s, "2026-06-10")
        assertEquals("2026-06-10", snoozed.snoozedUntil)
        val fired = CollectionReminders.recordFired(snoozed, "2026-06-01")
        assertEquals("2026-06-01", fired.lastRemindedAt)
        assertNull(fired.snoozedUntil) // firing clears the snooze
        val dismissed = CollectionReminders.dismiss(fired)
        assertTrue(dismissed.dismissed)
        assertNull(dismissed.snoozedUntil)
        assertFalse(CollectionReminders.resume(dismissed).dismissed)
    }

    // ---- per-currency separation (FR-7) ----

    @Test fun assessAllSeparatesCurrenciesAndSides() {
        val items = listOf(
            OpenItem("p1", Side.RECEIVABLE, "YER", "2026-04-01", 1_000),
            OpenItem("p1", Side.RECEIVABLE, "SAR", "2026-01-01", 2_000),
            OpenItem("p1", Side.PAYABLE, "YER", "2026-05-20", 3_000),
            OpenItem("p2", Side.RECEIVABLE, "YER", "2026-03-01", 4_000),
        )
        val states = mapOf(CollectionReminders.stateKey("p2", Side.RECEIVABLE, "YER") to ReminderState(dismissed = true))
        val out = CollectionReminders.assessAll(items, states, "2026-06-01")
        assertEquals(4, out.size)
        val byKey = out.associateBy { Triple(it.partyId, it.side, it.currency) }
        assertEquals(AgeBucket.OVERDUE, byKey[Triple("p1", Side.RECEIVABLE, "YER")]!!.bucket)
        assertEquals(AgeBucket.SEVERELY_OVERDUE, byKey[Triple("p1", Side.RECEIVABLE, "SAR")]!!.bucket)
        assertEquals(AgeBucket.FRESH, byKey[Triple("p1", Side.PAYABLE, "YER")]!!.bucket)
        assertFalse(byKey[Triple("p2", Side.RECEIVABLE, "YER")]!!.due)
        // Amounts stay inside their own currency and side.
        assertEquals(1_000, byKey[Triple("p1", Side.RECEIVABLE, "YER")]!!.outstandingMinor)
        assertEquals(2_000, byKey[Triple("p1", Side.RECEIVABLE, "SAR")]!!.outstandingMinor)
        // Supplier side carries the supplier wording.
        assertEquals(CollectionReminders.REMAINING_SUPPLIER, byKey[Triple("p1", Side.PAYABLE, "YER")]!!.remainingWording)
    }

    @Test fun deterministicForSameInputs() {
        val items = listOf(item("2026-04-15", 5_000), item("2026-05-01", 1_500))
        val state = ReminderState(lastRemindedAt = "2026-05-20")
        assertEquals(assess(items, state, "2026-06-01"), assess(items, state, "2026-06-01"))
    }

    // ---- agreed wording, verbatim (D-23) ----

    @Test fun agreedWordingIsVerbatim() {
        assertEquals("دين عنده", CollectionReminders.DEBT_CUSTOMER)
        assertEquals("دفع لي", CollectionReminders.PAYMENT_CUSTOMER)
        assertEquals("دين له عندي", CollectionReminders.DEBT_SUPPLIER)
        assertEquals("ما دفعته له", CollectionReminders.PAYMENT_SUPPLIER)
        assertEquals("الدين باقي عنده", CollectionReminders.REMAINING_CUSTOMER)
        assertEquals("الدين باقي له عندي", CollectionReminders.REMAINING_SUPPLIER)
    }
}

/**
 * Edge-case and stress coverage: boundary fuzzing, FIFO aging stress, snooze/fire/dismiss/resume
 * cycles, invalid persisted state, and large multi-party/multi-currency ledgers.
 */
class CollectionRemindersEdgeTest {
    private fun item(date: String, minor: Long, currency: String = "YER", party: String = "p1", side: Side = Side.RECEIVABLE) =
        OpenItem(party, side, currency, date, minor)

    private fun assess(items: List<OpenItem>, state: ReminderState = ReminderState(), today: String) =
        CollectionReminders.assess("p1", Side.RECEIVABLE, "YER", items, state, today)

    // ---- boundary fuzzing around the 30/60/90-day cutoffs ----

    @Test fun bucketBoundariesFuzzedAcrossRealDates() {
        val debtDate = "2026-01-15"
        val debt = LocalDate.parse(debtDate)
        for (age in 0L..400L) {
            val today = debt.plusDays(age).toString()
            val expected = when {
                age <= 30 -> AgeBucket.FRESH
                age <= 60 -> AgeBucket.DUE
                age <= 90 -> AgeBucket.OVERDUE
                else -> AgeBucket.SEVERELY_OVERDUE
            }
            val a = assess(listOf(item(debtDate, 1_000)), today = today)
            assertEquals(expected, a.bucket, "age $age (today $today)")
        }
    }

    @Test fun bucketBoundariesAcrossLeapDayAndYearEnd() {
        // 2028 is a leap year: 2028-02-10 + 30 days crosses Feb 29; year-end crossings too.
        assertEquals(AgeBucket.FRESH, assess(listOf(item("2028-02-10", 100)), today = "2028-03-11").bucket) // 30 days
        assertEquals(AgeBucket.DUE, assess(listOf(item("2028-02-10", 100)), today = "2028-03-12").bucket) // 31 days
        assertEquals(AgeBucket.DUE, assess(listOf(item("2026-12-15", 100)), today = "2027-02-13").bucket) // 60 days
        assertEquals(AgeBucket.OVERDUE, assess(listOf(item("2026-12-15", 100)), today = "2027-02-14").bucket) // 61 days
    }

    // ---- weekly cadence fuzzing ----

    @Test fun cadenceFuzzedAroundEveryInterval() {
        val items = listOf(item("2026-01-01", 5_000)) // SEVERELY_OVERDUE by May
        val last = LocalDate.parse("2026-05-01")
        for (interval in listOf(1, 2, 3, 7, 14, 30, 90)) {
            val state = ReminderState(lastRemindedAt = last.toString(), intervalDays = interval)
            for (offset in 0L..interval + 2L) {
                val today = last.plusDays(offset).toString()
                val a = assess(items, state, today)
                assertEquals(offset >= interval, a.due, "interval $interval offset $offset")
                if (a.due) {
                    assertEquals(today, a.nextReminderDate, "due implies next date is today")
                } else {
                    assertEquals(last.plusDays(interval.toLong()).toString(), a.nextReminderDate)
                }
            }
        }
    }

    @Test fun invalidPersistedIntervalIsClampedToOneDay() {
        val items = listOf(item("2026-01-01", 5_000))
        for (bad in listOf(0, -1, -30, Int.MIN_VALUE)) {
            val state = ReminderState(lastRemindedAt = "2026-05-01", intervalDays = bad)
            assertFalse(assess(items, state, "2026-05-01").due, "interval $bad must not fire on the same day")
            assertTrue(assess(items, state, "2026-05-02").due, "interval $bad must behave as 1 day")
        }
    }

    @Test fun missedCadenceFiresTodayNotAPastDate() {
        val items = listOf(item("2026-01-01", 5_000))
        val state = ReminderState(lastRemindedAt = "2026-04-01") // weekly; many intervals missed
        val a = assess(items, state, "2026-06-01")
        assertTrue(a.due)
        assertEquals("2026-06-01", a.nextReminderDate)
    }

    // ---- snooze accuracy ----

    @Test fun snoozeIntoFreshAccountReportsTheRealCrossingDate() {
        val items = listOf(item("2026-05-25", 5_000)) // turns DUE on 2026-06-25
        val state = ReminderState(snoozedUntil = "2026-06-20")
        val a = assess(items, state, "2026-06-01")
        assertFalse(a.due)
        assertEquals(AgeBucket.FRESH, a.bucket) // bucket still describes today
        assertEquals("2026-06-25", a.nextReminderDate) // not the snooze date: nothing can fire on 06-20
    }

    @Test fun snoozeExpiringIntoDueTierFiresOnSnoozeDate() {
        val items = listOf(item("2026-04-01", 5_000))
        val state = ReminderState(snoozedUntil = "2026-06-10")
        val during = assess(items, state, "2026-06-01")
        assertFalse(during.due)
        assertEquals(AgeBucket.OVERDUE, during.bucket) // age 61 today, reported even while snoozed
        assertEquals("2026-06-10", during.nextReminderDate)
        assertTrue(assess(items, state, "2026-06-10").due)
    }

    @Test fun snoozeCoveringMissedCadenceFiresAtSnoozeEnd() {
        val items = listOf(item("2026-04-01", 5_000))
        val state = ReminderState(lastRemindedAt = "2026-06-01", snoozedUntil = "2026-06-20")
        val during = assess(items, state, "2026-06-10")
        assertFalse(during.due)
        assertEquals("2026-06-20", during.nextReminderDate) // cadence date 06-08 passed inside the snooze
        assertTrue(assess(items, state, "2026-06-20").due)
    }

    @Test fun snoozeShorterThanRemainingCadenceKeepsCadenceDate() {
        val items = listOf(item("2026-04-01", 5_000))
        val state = ReminderState(lastRemindedAt = "2026-06-10", snoozedUntil = "2026-06-12")
        val during = assess(items, state, "2026-06-11")
        assertFalse(during.due)
        assertEquals("2026-06-17", during.nextReminderDate) // the weekly interval wins after a short snooze
        assertFalse(assess(items, state, "2026-06-16").due)
        assertTrue(assess(items, state, "2026-06-17").due)
    }

    // ---- FIFO aging: overpayment, unsorted input, stress ----

    @Test fun overpaymentAndExactPaymentPaths() {
        val debts = listOf("2026-01-01" to 100L, "2026-02-01" to 200L)
        assertEquals(emptyList(), CollectionReminders.fifoOpen(fd(debts), 300)) // exact
        assertEquals(emptyList(), CollectionReminders.fifoOpen(fd(debts), 301)) // over by one minor unit
        assertEquals(emptyList(), CollectionReminders.fifoOpen(fd(debts), Long.MAX_VALUE)) // absurd overpayment
        assertEquals(listOf("2026-02-01" to 1L), CollectionReminders.fifoOpen(fd(debts), 299))
    }

    @Test fun fifoIgnoresNonPositiveDebtAmounts() {
        val debts = listOf("2026-01-01" to 0L, "2026-02-01" to -50L, "2026-03-01" to 100L)
        assertEquals(listOf("2026-03-01" to 100L), CollectionReminders.fifoOpen(fd(debts), 0))
        assertEquals(emptyList(), CollectionReminders.fifoOpen(fd(debts), 100))
    }

    @Test fun fifoStressMatchesReferenceOnThousandsOfDebts() {
        val rnd = kotlin.random.Random(20261129)
        val debts = (1..2_000).map {
            LocalDate.parse("2025-01-01").plusDays(rnd.nextLong(0, 700)).toString() to rnd.nextLong(1, 1_000_000)
        }
        val total = debts.sumOf { it.second }
        repeat(50) { round ->
            val payments = rnd.nextLong(0, total * 2)
            val actual = CollectionReminders.fifoOpen(fd(debts), payments)
            // Independent reference: aggregate debts per date, then walk the dates with one running balance.
            var left = payments
            val expectedOpenByDate = debts.groupBy({ it.first }, { it.second })
                .mapValues { (_, v) -> v.sum() }
                .toSortedMap()
                .mapNotNull { (d, amt) ->
                    val applied = minOf(left, amt)
                    left -= applied
                    if (amt - applied > 0) d to (amt - applied) else null
                }.toMap()
            val actualOpenByDate = actual.groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.sum() }
            assertEquals(expectedOpenByDate, actualOpenByDate, "round $round payments $payments")
            assertEquals(maxOf(0L, total - payments), actual.sumOf { it.second }, "round $round conserves minor units")
            // Open items stay date-ordered: nothing newer is paid before something older stays fully open.
            val openDates = actual.map { it.first }
            assertEquals(openDates.sorted(), openDates, "round $round open items stay date-ordered")
        }
    }

    @Test fun fifoIsOrderIndependent() {
        val rnd = kotlin.random.Random(7)
        val debts = (1..500).map {
            LocalDate.parse("2025-06-01").plusDays(rnd.nextLong(0, 365)).toString() to rnd.nextLong(1, 100_000)
        }
        val payments = debts.sumOf { it.second } / 3
        assertEquals(CollectionReminders.fifoOpen(fd(debts), payments), CollectionReminders.fifoOpen(fd(debts.shuffled(rnd)), payments))
    }

    // ---- degenerate open items ----

    @Test fun nonPositiveOpenItemsAreIgnored() {
        val a = assess(listOf(item("2026-04-01", 0), item("2026-04-02", -300)), today = "2026-06-01")
        assertNull(a.bucket)
        assertFalse(a.due)
        assertEquals(0, a.outstandingMinor)
        val b = assess(listOf(item("2026-04-01", 0), item("2026-04-02", 700)), today = "2026-06-01")
        assertEquals("2026-04-02", b.oldestOpenDate)
        assertEquals(700, b.outstandingMinor)
    }

    @Test fun futureDatedDebtIsFreshAndCountsOutstanding() {
        val a = assess(listOf(item("2026-07-01", 5_000)), today = "2026-06-01")
        assertEquals(AgeBucket.FRESH, a.bucket)
        assertFalse(a.due)
        assertEquals("2026-08-01", a.nextReminderDate)
        assertEquals(5_000, a.outstandingMinor)
    }

    @Test fun largeMinorUnitAmountsSumSafely() {
        val a = assess(listOf(item("2026-01-01", 999_999_999_999L), item("2026-02-01", 999_999_999_999L)), today = "2026-06-01")
        assertEquals(1_999_999_999_998L, a.outstandingMinor)
    }

    // ---- snooze/fire/dismiss/resume cycles ----

    @Test fun manySnoozeFireDismissResumeCyclesKeepInvariants() {
        val rnd = kotlin.random.Random(2026)
        var state = ReminderState()
        val debtDate = "2026-01-01"
        val items = listOf(item(debtDate, 50_000))
        var day = LocalDate.parse(debtDate)
        repeat(400) { step ->
            val today = day.toString()
            val a = assess(items, state, today)
            val bucket = CollectionReminders.bucketOf(CollectionReminders.ageInDays(debtDate, today))
            when {
                state.dismissed -> {
                    assertFalse(a.due, "dismissed must never fire (day $step)")
                    assertNull(a.nextReminderDate)
                }
                state.snoozedUntil != null && today < state.snoozedUntil!! -> {
                    assertFalse(a.due, "snoozed must not fire (day $step)")
                    assertTrue(a.nextReminderDate!! >= state.snoozedUntil!!, "snoozed next date at/after snooze end (day $step)")
                }
                bucket == AgeBucket.FRESH -> assertFalse(a.due, "fresh must not fire (day $step)")
                else -> {
                    val interval = (state.intervalDays ?: 7).coerceAtLeast(1).toLong()
                    val expectedDue = state.lastRemindedAt == null ||
                        today >= LocalDate.parse(state.lastRemindedAt).plusDays(interval).toString()
                    assertEquals(expectedDue, a.due, "cadence invariant (day $step, state $state)")
                }
            }
            if (a.due) assertEquals(today, a.nextReminderDate, "due implies next date is today (day $step)")
            if (!a.due && !state.dismissed) {
                assertNotNull(a.nextReminderDate, "an open, undismissed account always names its next date (day $step)")
                assertTrue(a.nextReminderDate!! > today, "next date never in the past (day $step, state $state)")
            }
            when (rnd.nextInt(6)) {
                0 -> state = CollectionReminders.snooze(state, day.plusDays(rnd.nextLong(1, 30)).toString())
                1 -> if (a.due) state = CollectionReminders.recordFired(state, today)
                2 -> state = CollectionReminders.dismiss(state)
                3 -> state = CollectionReminders.resume(state)
                4 -> state = state.copy(intervalDays = rnd.nextInt(1, 30))
                else -> {}
            }
            day = day.plusDays(1)
        }
    }

    // ---- large multi-party, multi-currency ledger ----

    @Test fun largeLedgerAcrossManyPartiesAndCurrencies() {
        val rnd = kotlin.random.Random(99)
        val parties = (1..300).map { "party-$it" }
        val currencies = listOf("YER", "SAR", "USD")
        val items = ArrayList<OpenItem>()
        for (p in parties) for (side in Side.entries) for (c in currencies) {
            repeat(rnd.nextInt(1, 40)) {
                items += OpenItem(
                    p, side, c,
                    LocalDate.parse("2025-01-01").plusDays(rnd.nextLong(0, 500)).toString(),
                    rnd.nextLong(1, 500_000),
                )
            }
        }
        val states = HashMap<String, ReminderState>()
        parties.forEachIndexed { i, p ->
            when (i % 4) {
                0 -> states[CollectionReminders.stateKey(p, Side.RECEIVABLE, "YER")] = ReminderState(dismissed = true)
                1 -> states[CollectionReminders.stateKey(p, Side.RECEIVABLE, "YER")] = ReminderState(snoozedUntil = "2026-12-01")
                2 -> states[CollectionReminders.stateKey(p, Side.PAYABLE, "SAR")] = ReminderState(lastRemindedAt = "2026-06-01", intervalDays = 3)
                else -> {}
            }
        }
        val today = "2026-06-15"
        val out = CollectionReminders.assessAll(items, states, today)
        assertEquals(300 * 2 * 3, out.size)
        val expectedByKey = items.groupBy { Triple(it.partyId, it.side, it.currency) }
            .mapValues { (_, v) -> v.sumOf { it.outstandingMinor } }
        for (a in out) {
            // FR-7: balances never mix parties, sides or currencies.
            assertEquals(expectedByKey[Triple(a.partyId, a.side, a.currency)], a.outstandingMinor, "${a.partyId}/${a.side}/${a.currency}")
            when {
                states[CollectionReminders.stateKey(a.partyId, a.side, a.currency)]?.dismissed == true -> {
                    assertFalse(a.due, "${a.partyId} dismissed")
                    assertNull(a.nextReminderDate)
                }
                states[CollectionReminders.stateKey(a.partyId, a.side, a.currency)]?.snoozedUntil != null ->
                    assertFalse(a.due, "${a.partyId} snoozed past $today")
                states[CollectionReminders.stateKey(a.partyId, a.side, a.currency)]?.intervalDays == 3 ->
                    assertTrue(a.due, "${a.partyId} 3-day interval long past")
            }
        }
        // Deterministic and independent of input order.
        assertEquals(out, CollectionReminders.assessAll(items.shuffled(rnd), states, today))
        // FIFO aging also runs at this scale per account, conserving minor units.
        for (p in parties.take(20)) {
            val debts = items.filter { it.partyId == p && it.currency == "YER" && it.side == Side.RECEIVABLE }.map { it.date to it.outstandingMinor }
            val paid = debts.sumOf { it.second } / 2
            val open = CollectionReminders.fifoOpen(fd(debts), paid)
            assertEquals(debts.sumOf { it.second } - paid, open.sumOf { it.second })
        }
    }

    @Test fun assessAllEmptyInput() {
        assertEquals(emptyList(), CollectionReminders.assessAll(emptyList(), emptyMap(), "2026-06-01"))
    }
}
