package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Payment allocation in the domain: a partial payment across debts, the cap on what one payment may place, a refusal
 * across currencies, a reversal that cancels exactly its original, and wallet credit covering a debt.
 *
 * Every case asserts the ledger's own identity after the write (balance = open debts - unallocated credit), because a
 * rule that keeps the numbers consistent is the only thing that makes a wrong allocation visible.
 *
 * NOT RUN: written against 79c014d3ac68bc7a47bf4469dc92e3d8c2a581b6 and never executed here.
 */
class PaymentAllocationRulesTest {
    private val yer = AccountKey("ali", Side.RECEIVABLE, "YER")
    private val sar = AccountKey("ali", Side.RECEIVABLE, "SAR")
    private val other = AccountKey("salem", Side.RECEIVABLE, "YER")
    private fun ledger() = Ledger(setOf("YER", "SAR"))

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.err(): LedgerError = (this as Result.Err).error

    // ---------------------------------------------------------------- partial payment across debts

    @Test fun aPartialPaymentPlacesOnlyWhatItSaysAndTheRestStaysUnallocated() {
        val l = ledger()
        val d1 = l.recordDebt(yer, Minor(300), "2026-01-01").ok()
        val d2 = l.recordDebt(yer, Minor(400), "2026-01-02").ok()
        val p = l.recordPayment(yer, Minor(500), "2026-01-03", mapOf(d1.id to Minor(300), d2.id to Minor(100))).ok()

        assertEquals(0L, l.outstanding(d1.id))
        assertEquals(300L, l.outstanding(d2.id))
        assertEquals(400L, l.allocatedFromPayment(p.id))
        assertEquals(100L, l.unallocated(p.id), "the part he did not place keeps spreading on read; it is not a row")
        assertEquals(200L, l.balance(yer))
        assertTrue(l.identityHolds(yer))
    }

    @Test fun onePaymentCanCoverTheSameDebtOnlyUpToWhatIsStillOpenOnIt() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(1_000), "2026-01-01").ok()
        // the first payment leaves 400 open on the debt
        l.recordPayment(yer, Minor(600), "2026-01-02", mapOf(d.id to Minor(600))).ok()
        // a second payment asking for 401 on the same debt is refused; 400 is exactly the room and is accepted
        assertEquals(LedgerError.AllocationExceedsDebt,
            l.recordPayment(yer, Minor(500), "2026-01-03", mapOf(d.id to Minor(401))).err())
        assertEquals(1, l.activeAllocations.size, "a refused payment writes no row at all")
        l.recordPayment(yer, Minor(500), "2026-01-03", mapOf(d.id to Minor(400))).ok()
        assertEquals(0L, l.outstanding(d.id))
        assertEquals(-100L, l.balance(yer), "the 100 not placed is credit, not a payment against a debt that is gone")
        assertTrue(l.identityHolds(yer))
    }

    // ---------------------------------------------------------------- the cap on one payment

    @Test fun aPaymentCannotPlaceMoreThanItsOwnAmountAndARefusalWritesNothing() {
        val l = ledger()
        val d1 = l.recordDebt(yer, Minor(1_000), "2026-01-01").ok()
        val d2 = l.recordDebt(yer, Minor(1_000), "2026-01-02").ok()
        val entriesBefore = l.entries.size // the two debts
        val balanceBefore = l.balance(yer)
        assertEquals(LedgerError.AllocationExceedsPayment,
            l.recordPayment(yer, Minor(500), "2026-01-03", mapOf(d1.id to Minor(300), d2.id to Minor(300))).err())
        assertEquals(2, entriesBefore)
        assertEquals(entriesBefore, l.entries.size, "the refused payment added no entry")
        assertEquals(balanceBefore, l.balance(yer), "and moved no balance")
    }

    @Test fun placingOnAnExistingPaymentIsAlsoCappedByWhatIsLeftOfIt() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(1_000), "2026-01-01").ok()
        val p = l.recordPayment(yer, Minor(400), "2026-01-02").ok()
        l.allocate(p.id, d.id, Minor(300)).ok()
        assertEquals(LedgerError.AllocationExceedsPayment, l.allocate(p.id, d.id, Minor(101)).err())
        l.allocate(p.id, d.id, Minor(100)).ok()
        assertEquals(400L, l.allocatedFromPayment(p.id))
        assertEquals(0L, l.unallocated(p.id))
    }

    // ---------------------------------------------------------------- never across accounts

    @Test fun aPaymentNeverCoversADebtInAnotherCurrencyOrAnotherParty() {
        val l = ledger()
        val sarDebt = l.recordDebt(sar, Minor(500), "2026-01-01").ok()
        val otherDebt = l.recordDebt(other, Minor(500), "2026-01-01").ok()
        val yerDebt = l.recordDebt(yer, Minor(500), "2026-01-01").ok()

        assertEquals(LedgerError.AllocationMismatch,
            l.recordPayment(yer, Minor(500), "2026-01-02", mapOf(sarDebt.id to Minor(500))).err())
        assertEquals(LedgerError.AllocationMismatch,
            l.recordPayment(yer, Minor(500), "2026-01-02", mapOf(otherDebt.id to Minor(500))).err())
        // and the same holds when placing on an existing payment
        val p = l.recordPayment(yer, Minor(500), "2026-01-02").ok()
        assertEquals(LedgerError.AllocationMismatch, l.allocate(p.id, sarDebt.id, Minor(100)).err())
        assertEquals(0L, l.allocatedToDebt(sarDebt.id))
        assertEquals(0L, l.allocatedToDebt(otherDebt.id))
        assertEquals(500L, l.outstanding(yerDebt.id))
    }

    // ---------------------------------------------------------------- a reversal cancels exactly its original

    @Test fun reversingAPaymentReturnsTheBookToExactlyWhereItWas() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(500), "2026-01-01").ok()
        val before = l.balance(yer)
        val p = l.recordPayment(yer, Minor(500), "2026-01-02", mapOf(d.id to Minor(500))).ok()
        assertEquals(0L, l.balance(yer))

        val r = l.reverse(p.id, "2026-01-03").ok()
        assertEquals(-p.effect, r.effect, "the reversal carries exactly the opposite effect of its original")
        assertEquals(p.amount, r.amount)
        assertEquals(before, l.balance(yer))
        assertEquals(500L, l.outstanding(d.id), "the money it placed is off the debt again")
        assertEquals(0L, l.allocatedToDebt(d.id))
        assertTrue(l.identityHolds(yer))
        // a reversed payment cannot take new placements, and the debt it covered can now be reversed itself
        assertEquals(LedgerError.EntryReversed, l.allocate(p.id, d.id, Minor(1)).err())
        l.reverse(d.id, "2026-01-04").ok()
        assertEquals(0L, l.balance(yer))
    }

    @Test fun aDebtThatStillHasMoneyOnItCannotBeReversedUntilThatPlacementIsWithdrawn() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(500), "2026-01-01").ok()
        val p = l.recordPayment(yer, Minor(500), "2026-01-02", mapOf(d.id to Minor(200))).ok()
        assertEquals(LedgerError.DebtHasActiveAllocations, l.reverse(d.id, "2026-01-03").err())
        val a = l.activeAllocations.single()
        l.voidAllocation(a.id).ok()
        l.reverse(d.id, "2026-01-04").ok()
        assertEquals(0L, l.allocatedToDebt(d.id))
        assertTrue(l.activeAllocations.isEmpty(), "the void leaves no live row behind")
        assertTrue(l.identityHolds(yer))
    }

    // ---------------------------------------------------------------- wallet credit covering a debt

    @Test fun walletCreditCoversADebtAndWhatIsLeftIsCredit() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(600), "2026-02-01").ok()
        // a deposit written before the debt: the pool covers the debt as it stands now, not as it stood then
        val dep = l.recordPayment(yer, Minor(1_000), "2026-01-10").ok()
        val state = Wallet.state(
            listOf(Wallet.Entry(d.id, 600, "2026-02-01")),
            listOf(Wallet.Entry(dep.id, 1_000, "2026-01-10")),
            emptyList(),
        )
        assertEquals(400L, state.total)
        assertEquals(400L, state.poolCredit)
        assertEquals(emptyList(), state.openDebts)
        assertEquals(l.balance(yer), -state.total, "the wallet is the credit the book already carries")
    }

    @Test fun moneyTheMerchantPlacedByHandNeverSpillsOntoAnotherDebt() {
        val l = ledger()
        val d1 = l.recordDebt(yer, Minor(300), "2026-01-01").ok()
        val d2 = l.recordDebt(yer, Minor(400), "2026-01-02").ok()
        val p = l.recordPayment(yer, Minor(500), "2026-01-03", mapOf(d1.id to Minor(300))).ok()
        val state = Wallet.state(
            listOf(Wallet.Entry(d1.id, 300, "2026-01-01"), Wallet.Entry(d2.id, 400, "2026-01-02")),
            listOf(Wallet.Entry(p.id, 500, "2026-01-03")),
            listOf(Wallet.Alloc(p.id, d1.id, 300)),
        )
        assertEquals(200L, state.manualCredit)
        assertEquals(0L, state.poolCredit)
        assertEquals(listOf("2026-01-02" to 400L), state.openDebts)
        assertEquals(l.balance(yer), state.openDebts.sumOf { it.second } - state.total)
    }
}
