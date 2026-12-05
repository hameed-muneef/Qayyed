package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The wallet acceptance bar from the phase-3 plan: no phantom balance in any of these cases - an overpayment,
 * a reversed debt, an automatic payment, a negative balance - plus the conservation identity the ledger lives by:
 * balance = sum(open debts) - unallocated credit.
 */
class WalletTest {
    private fun debt(id: String, amount: Long, date: String = "2026-01-01") = Wallet.Entry(id, amount, date)
    private fun pay(id: String, amount: Long, date: String = "2026-01-01") = Wallet.Entry(id, amount, date)

    @Test fun depositWithNoDebtsIsWholeBalance() {
        val s = Wallet.state(emptyList(), listOf(pay("p1", 1000)), emptyList())
        assertEquals(1000, s.total)
        assertEquals(1000, s.poolCredit)
        assertEquals(0, s.manualCredit)
        assertEquals(emptyList(), s.openDebts)
    }

    @Test fun depositAutoCoversALaterPurchase() {
        // The merchant's flow: deposit first, purchases after. The pool covers the debt as the debts stand now.
        val s = Wallet.state(listOf(debt("d1", 600, "2026-02-01")), listOf(pay("p1", 1000, "2026-01-10")), emptyList())
        assertEquals(400, s.total)
        assertEquals(emptyList(), s.openDebts)
    }

    @Test fun overpaymentLeavesOnlyTheExcess() {
        val s = Wallet.state(listOf(debt("d1", 600)), listOf(pay("p1", 1000)), emptyList())
        assertEquals(400, s.total)
        assertEquals(emptyList(), s.openDebts)
    }

    @Test fun reversedDebtReturnsItsMoneyToTheWallet() {
        // A reversal removes the debt from the active set (the repository reads active entries only): the money
        // the pool had spent on it comes back, it does not vanish with the debt.
        val before = Wallet.state(listOf(debt("d1", 600)), listOf(pay("p1", 1000)), emptyList())
        assertEquals(400, before.total)
        val afterReversal = Wallet.state(emptyList(), listOf(pay("p1", 1000)), emptyList())
        assertEquals(1000, afterReversal.total)
    }

    @Test fun manualLeftoverIsCreditAndNeverSpills() {
        // Manual payment 500 with 300 placed on debt A; debt B must NOT see the 200 leftover.
        val s = Wallet.state(
            listOf(debt("dA", 300), debt("dB", 400, "2026-01-02")),
            listOf(pay("p1", 500)),
            listOf(Wallet.Alloc("p1", "dA", 300)),
        )
        assertEquals(0, s.poolCredit)
        assertEquals(200, s.manualCredit)
        assertEquals(listOf("2026-01-02" to 400L), s.openDebts)
    }

    @Test fun walletNeverGoesNegative() {
        val s = Wallet.state(listOf(debt("d1", 500)), listOf(pay("p1", 100)), emptyList())
        assertEquals(0, s.total)
        assertEquals(listOf("2026-01-01" to 400L), s.openDebts)
    }

    @Test fun poolCoversOldestFirstWithIdTieBreak() {
        val s = Wallet.state(
            listOf(debt("b", 200, "2026-01-02"), debt("a", 200, "2026-01-01"), debt("c", 200, "2026-01-01")),
            listOf(pay("p1", 250)),
            emptyList(),
        )
        // a (oldest, lower id) covered fully, c (same date, higher id) gets the remaining 50.
        assertEquals(listOf("2026-01-01" to 150L, "2026-01-02" to 200L), s.openDebts)
        assertEquals(0, s.total)
    }

    @Test fun poolFollowsDebtsAsTheyStandNowNotAsWritten() {
        // A debt dated earlier but entered after the deposit still takes its place in the order.
        val s = Wallet.state(listOf(debt("d1", 500, "2026-01-01")), listOf(pay("p1", 1000, "2026-01-10")), emptyList())
        assertEquals(500, s.total)
        assertEquals(emptyList(), s.openDebts)
    }

    @Test fun conservationIdentityHoldsInAMixedAccount() {
        // Debt A 300 covered manually by payment 500; debt B 400 meets a 100 deposit.
        val s = Wallet.state(
            listOf(debt("dA", 300), debt("dB", 400, "2026-01-02")),
            listOf(pay("pManual", 500), pay("pDeposit", 100, "2026-01-03")),
            listOf(Wallet.Alloc("pManual", "dA", 300)),
        )
        assertEquals(200L, s.manualCredit)
        assertEquals(0L, s.poolCredit)
        assertEquals(listOf("2026-01-02" to 300L), s.openDebts)
        val ledgerBalance = (300L + 400L) - (500L + 100L) // sum of effects: debts positive, payments negative
        assertEquals(ledgerBalance, s.openDebts.sumOf { it.second } - s.total)
    }

    @Test fun fullyAllocatedPaymentHasNoLeftover() {
        val s = Wallet.state(
            listOf(debt("dA", 500)),
            listOf(pay("p1", 500)),
            listOf(Wallet.Alloc("p1", "dA", 500)),
        )
        assertEquals(0, s.total)
        assertEquals(emptyList(), s.openDebts)
    }
}
