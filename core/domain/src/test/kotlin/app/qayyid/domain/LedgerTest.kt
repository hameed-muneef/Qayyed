package app.qayyid.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LedgerTest {
    private val acc = AccountKey("p1", Side.RECEIVABLE, "YER")
    private fun ledger() = Ledger(setOf("YER", "SAR", "USD"))
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.error(): LedgerError = (this as Result.Err).error

    @Test fun debtAndPaymentGiveBalance() {
        val l = ledger()
        l.recordDebt(acc, Minor(10_000), "2026-01-01").ok()
        l.recordPayment(acc, Minor(2_500), "2026-01-02").ok()
        assertEquals(7_500, l.balance(acc))
        assertTrue(l.identityHolds(acc))
    }

    @Test fun rejectsBadAmountsAndCurrency() {
        val l = ledger()
        assertEquals(LedgerError.AmountNotPositive, l.recordDebt(acc, Minor(0), "2026-01-01").error())
        assertEquals(LedgerError.AmountNotPositive, l.recordPayment(acc, Minor(-5), "2026-01-01").error())
        assertEquals(LedgerError.AmountTooLarge, l.recordDebt(acc, Minor(Ledger.MAX_UNITS + 1), "2026-01-01").error())
        assertEquals(LedgerError.CurrencyDisabled, l.recordDebt(acc.copy(currency = "EUR"), Minor(1), "2026-01-01").error())
        assertEquals(0, l.entries.size)
    }

    @Test fun allocationRulesAndAtomicity() {
        val l = ledger()
        val d = l.recordDebt(acc, Minor(1000), "2026-01-01").ok()
        assertEquals(LedgerError.AllocationExceedsPayment, l.recordPayment(acc, Minor(500), "2026-01-01", mapOf(d.id to Minor(600))).error())
        assertEquals(LedgerError.AllocationExceedsDebt, l.recordPayment(acc, Minor(2000), "2026-01-01", mapOf(d.id to Minor(1500))).error())
        assertEquals(LedgerError.AllocationMismatch,
            l.recordPayment(acc.copy(currency = "SAR"), Minor(100), "2026-01-01", mapOf(d.id to Minor(100))).error())
        assertEquals(1, l.entries.size) // failed payments left nothing behind
        val p = l.recordPayment(acc, Minor(1500), "2026-01-01", mapOf(d.id to Minor(1000))).ok()
        assertEquals(0, l.outstanding(d.id))
        assertEquals(500, l.unallocated(p.id))
        assertEquals(-500, l.balance(acc)) // credit in the customer's favour, never auto-converted
        assertTrue(l.identityHolds(acc))
    }

    @Test fun reversalOnceOnlyAndVoidsAllocations() {
        val l = ledger()
        val d = l.recordDebt(acc, Minor(1000), "2026-01-01").ok()
        val p = l.recordPayment(acc, Minor(1000), "2026-01-01", mapOf(d.id to Minor(1000))).ok()
        assertEquals(LedgerError.DebtHasActiveAllocations, l.reverse(d.id, "2026-01-01").error())
        l.reverse(p.id, "2026-01-01").ok()
        assertEquals(LedgerError.AlreadyReversed, l.reverse(p.id, "2026-01-01").error())
        assertEquals(1000, l.outstanding(d.id)) // allocation voided with the payment
        l.reverse(d.id, "2026-01-01").ok()
        assertEquals(0, l.balance(acc))
        assertTrue(l.identityHolds(acc))
        val r = l.entries.last()
        assertEquals(LedgerError.CannotReverseReversal, l.reverse(r.id, "2026-01-01").error())
        assertEquals(LedgerError.UnknownEntry, l.reverse("nope", "2026-01-01").error())
    }

    @Test fun cannotAllocateToReversedDebtOrNonDebt() {
        val l = ledger()
        val d = l.recordDebt(acc, Minor(1000), "2026-01-01").ok()
        val p = l.recordPayment(acc, Minor(1000), "2026-01-01").ok()
        assertEquals(LedgerError.NotADebt, l.allocate(p.id, p.id, Minor(1)).error())
        assertEquals(LedgerError.NotAPayment, l.allocate(d.id, d.id, Minor(1)).error())
        l.reverse(d.id, "2026-01-01").ok()
        assertEquals(LedgerError.EntryReversed, l.allocate(p.id, d.id, Minor(1)).error())
    }

    @Test fun statementOpeningAndClosing() {
        val l = ledger()
        l.recordDebt(acc, Minor(1000), "2026-01-10").ok()
        l.recordPayment(acc, Minor(300), "2026-02-05").ok()
        l.recordDebt(acc, Minor(50), "2026-02-20").ok()
        assertEquals(1000L to 750L, l.statement(acc, "2026-02-01", "2026-02-28"))
    }

    @Test fun partyWithBothRolesIsNeverNetted() {
        val l = ledger()
        val rec = AccountKey("p1", Side.RECEIVABLE, "YER")
        val pay = AccountKey("p1", Side.PAYABLE, "YER")
        l.recordDebt(rec, Minor(1000), "2026-01-01").ok()
        l.recordDebt(pay, Minor(400), "2026-01-01").ok()
        assertEquals(1000, l.balance(rec))
        assertEquals(400, l.balance(pay))
    }

    /** Randomised model test: an independent oracle (plain maps) is compared after every step. */
    @Test fun randomOperationsMatchOracle() {
        for (seed in 1..20) {
            val rnd = Random(seed)
            val l = ledger()
            val accounts = listOf(
                AccountKey("a", Side.RECEIVABLE, "YER"), AccountKey("a", Side.PAYABLE, "YER"),
                AccountKey("b", Side.RECEIVABLE, "SAR"), AccountKey("c", Side.RECEIVABLE, "USD"),
            )
            // oracle state
            val debtAmt = HashMap<String, Long>(); val payAmt = HashMap<String, Long>()
            val acctOf = HashMap<String, AccountKey>(); val reversed = HashSet<String>()
            val alloc = ArrayList<Triple<String, String, Long>>() // payment, debt, amount (active only)
            repeat(400) {
                val a = accounts[rnd.nextInt(accounts.size)]
                when (rnd.nextInt(5)) {
                    0 -> { val amt = rnd.nextLong(1, 5000); val e = l.recordDebt(a, Minor(amt), "2026-01-01").ok()
                        debtAmt[e.id] = amt; acctOf[e.id] = a }
                    1 -> { // payment, with allocations to some open debts of the same account
                        val amt = rnd.nextLong(1, 5000)
                        var left = amt; val plan = LinkedHashMap<String, Minor>()
                        for (id in debtAmt.keys.filter { acctOf[it] == a && it !in reversed }) {
                            val out = debtAmt.getValue(id) - alloc.filter { it.second == id }.sumOf { it.third }
                            val take = minOf(out, left, rnd.nextLong(0, 3000))
                            if (take > 0) { plan[id] = Minor(take); left -= take }
                        }
                        val e = l.recordPayment(a, Minor(amt), "2026-01-02", plan).ok()
                        payAmt[e.id] = amt; acctOf[e.id] = a
                        plan.forEach { (d, m) -> alloc += Triple(e.id, d, m.units) }
                    }
                    2 -> { val ids = (debtAmt.keys + payAmt.keys).filter { it !in reversed }
                        if (ids.isNotEmpty()) { val id = ids[rnd.nextInt(ids.size)]
                            val r = l.reverse(id, "2026-01-03")
                            val hasAlloc = id in debtAmt && alloc.any { it.second == id }
                            if (hasAlloc) assertIs<Result.Err>(r) else { r.ok(); reversed += id; alloc.removeAll { it.first == id } } } }
                    3 -> { // allocate from an existing payment if possible
                        val p = payAmt.keys.filter { it !in reversed && acctOf[it] == a }.randomOrNull(rnd)
                        val d = debtAmt.keys.filter { it !in reversed && acctOf[it] == a }.randomOrNull(rnd)
                        if (p != null && d != null) {
                            val pu = payAmt.getValue(p) - alloc.filter { it.first == p }.sumOf { it.third }
                            val du = debtAmt.getValue(d) - alloc.filter { it.second == d }.sumOf { it.third }
                            val x = minOf(pu, du)
                            if (x > 0) { l.allocate(p, d, Minor(x)).ok(); alloc += Triple(p, d, x) }
                        }
                    }
                    else -> { // an invalid operation must be refused and change nothing
                        val before = l.entries.size
                        assertIs<Result.Err>(l.recordPayment(a, Minor(rnd.nextLong(-100, 1)), "2026-01-01"))
                        assertEquals(before, l.entries.size)
                    }
                }
                for (acct in accounts) {
                    val expected = debtAmt.filter { acctOf[it.key] == acct && it.key !in reversed }.values.sum() -
                        payAmt.filter { acctOf[it.key] == acct && it.key !in reversed }.values.sum()
                    assertEquals(expected, l.balance(acct), "seed $seed balance")
                    assertTrue(l.identityHolds(acct), "seed $seed identity")
                }
                for ((id, amt) in debtAmt) if (id !in reversed)
                    assertEquals(amt - alloc.filter { it.second == id }.sumOf { it.third }, l.outstanding(id))
            }
        }
    }

    @Test fun badDatesAreRefused() {
        val l = Ledger(setOf("YER")); val a = AccountKey("p", Side.RECEIVABLE, "YER")
        for (bad in listOf("", "d", "2026-1-1", "2026-02-30", "2026-13-01", "=1+1", "2026-01-01 ", "26-01-01"))
            assertEquals(LedgerError.InvalidDate, (l.recordDebt(a, Minor(100), bad) as Result.Err).error, bad)
        assertEquals(LedgerError.InvalidDate, (l.recordPayment(a, Minor(100), "x") as Result.Err).error)
        val d = (l.recordDebt(a, Minor(100), "2026-01-01") as Result.Ok).value
        assertEquals(LedgerError.InvalidDate, (l.reverse(d.id, "x") as Result.Err).error)
        assertEquals(1, l.entries.size)
    }

    @Test fun correctionMustPointAtAnEntryOfTheSameAccount() {
        val l = Ledger(setOf("YER", "SAR")); val a = AccountKey("p", Side.RECEIVABLE, "YER"); val b = AccountKey("p", Side.RECEIVABLE, "SAR")
        val d = (l.recordDebt(a, Minor(100), "2026-01-01") as Result.Ok).value
        val r = (l.reverse(d.id, "2026-01-02") as Result.Ok).value
        assertEquals(LedgerError.InvalidCorrection, (l.recordDebt(a, Minor(100), "2026-01-03", correctionOf = "nope") as Result.Err).error)
        assertEquals(LedgerError.InvalidCorrection, (l.recordDebt(a, Minor(100), "2026-01-03", correctionOf = r.id) as Result.Err).error)
        assertEquals(LedgerError.InvalidCorrection, (l.recordDebt(b, Minor(100), "2026-01-03", correctionOf = d.id) as Result.Err).error)
        assertIs<Result.Ok<Entry>>(l.recordDebt(a, Minor(100), "2026-01-03", correctionOf = d.id))
    }

    @Test fun hugeAllocationAmountsCannotOverflowTheSum() {
        val l = Ledger(setOf("YER")); val a = AccountKey("p", Side.RECEIVABLE, "YER")
        val d = (l.recordDebt(a, Minor(100), "2026-01-01") as Result.Ok).value
        val r = l.recordPayment(a, Minor(100), "2026-01-02", mapOf(d.id to Minor(Long.MAX_VALUE), "x" to Minor(Long.MAX_VALUE)))
        assertIs<Result.Err>(r)
        assertEquals(1, l.entries.size)
    }
}
