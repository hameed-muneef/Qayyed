package app.qayyid.domain

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

/** Ledger math the shop owner relies on: balances per currency, cancelling, rounding, very large YER amounts. Plain JVM, no Android. */
class LedgerMathTest {
    private val yer = AccountKey("ali", Side.RECEIVABLE, "YER")
    private val sar = AccountKey("ali", Side.RECEIVABLE, "SAR")
    private val supplierYer = AccountKey("ali", Side.PAYABLE, "YER")
    private fun ledger() = Ledger(setOf("YER", "SAR", "EGP"))
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.err(): LedgerError = (this as Result.Err).error

    // ---- balances per currency ----
    @Test fun eachCurrencyKeepsItsOwnBalance() {
        val l = ledger()
        l.recordDebt(yer, Minor(1_000_00), "2026-11-01").ok()
        l.recordDebt(sar, Minor(50_00), "2026-11-01").ok()
        l.recordPayment(yer, Minor(250_00), "2026-11-02").ok()
        assertEquals(750_00L, l.balance(yer))
        assertEquals(50_00L, l.balance(sar))
        assertEquals(0L, l.balance(AccountKey("ali", Side.RECEIVABLE, "EGP")))
    }

    @Test fun customerAndSupplierSidesOfOnePersonAreNeverNetted() {
        val l = ledger()
        l.recordDebt(yer, Minor(100_00), "2026-11-01").ok()
        l.recordDebt(supplierYer, Minor(300_00), "2026-11-01").ok()
        assertEquals(100_00L, l.balance(yer))
        assertEquals(300_00L, l.balance(supplierYer))
    }

    @Test fun overpaymentGivesANegativeBalance() {
        val l = ledger()
        l.recordDebt(yer, Minor(100_00), "2026-11-01").ok()
        l.recordPayment(yer, Minor(130_00), "2026-11-02").ok()
        assertEquals(-30_00L, l.balance(yer))
    }

    // ---- cancel / reversal ----
    @Test fun cancellingADebtRemovesItFromTheBalanceButKeepsBothEntries() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(500_00), "2026-11-01").ok()
        l.recordDebt(yer, Minor(100_00), "2026-11-02").ok()
        val r = l.reverse(d.id, "2026-11-03").ok()
        assertEquals(100_00L, l.balance(yer))
        assertEquals(3, l.entries.size)
        assertEquals(EntryType.REVERSAL, r.type)
        assertEquals(d.id, r.reversesId)
        assertEquals(-d.effect, r.effect)
        assertTrue(l.isReversed(d.id))
    }

    @Test fun cancellingAPaymentRestoresTheDebt() {
        val l = ledger()
        l.recordDebt(yer, Minor(500_00), "2026-11-01").ok()
        val p = l.recordPayment(yer, Minor(500_00), "2026-11-02").ok()
        assertEquals(0L, l.balance(yer))
        l.reverse(p.id, "2026-11-03").ok()
        assertEquals(500_00L, l.balance(yer))
    }

    @Test fun anEntryCanBeCancelledOnlyOnceAndACancellationCannotBeCancelled() {
        val l = ledger()
        val d = l.recordDebt(yer, Minor(10_00), "2026-11-01").ok()
        val r = l.reverse(d.id, "2026-11-02").ok()
        assertEquals(LedgerError.AlreadyReversed, l.reverse(d.id, "2026-11-03").err())
        assertEquals(LedgerError.CannotReverseReversal, l.reverse(r.id, "2026-11-03").err())
        assertEquals(0L, l.balance(yer))
    }

    @Test fun balanceIdentityHoldsAfterMixedOperations() {
        val l = ledger()
        val d1 = l.recordDebt(yer, Minor(300_00), "2026-10-01").ok()
        val d2 = l.recordDebt(yer, Minor(200_00), "2026-10-05").ok()
        l.recordPayment(yer, Minor(350_00), "2026-10-10", mapOf(d1.id to Minor(300_00), d2.id to Minor(50_00))).ok()
        val d3 = l.recordDebt(yer, Minor(40_00), "2026-10-12").ok()
        l.reverse(d3.id, "2026-10-13").ok()
        assertEquals(150_00L, l.balance(yer))
        assertTrue(l.identityHolds(yer))
    }

    // ---- rounding: amounts are exact integers, never floating point ----
    @Test fun amountsParseExactlyAndNeverRound() {
        assertEquals(1050L, Minor.parse("10.5", Currencies.DEFAULT_EXPONENT)!!.units)
        assertEquals(5L, Minor.parse("0.05", Currencies.DEFAULT_EXPONENT)!!.units)
        assertEquals(1L, Minor.parse("0.01", Currencies.DEFAULT_EXPONENT)!!.units)
        assertEquals(10L, Minor.parse("0.1", Currencies.DEFAULT_EXPONENT)!!.units)
        assertNull(Minor.parse("1.005", Currencies.DEFAULT_EXPONENT)) // a third decimal is refused, not rounded
        assertNull(Minor.parse("0.001", Currencies.DEFAULT_EXPONENT))
        assertNull(Minor.parse("-5", Currencies.DEFAULT_EXPONENT))
        assertNull(Minor.parse("", Currencies.DEFAULT_EXPONENT))
        assertNull(Minor.parse("1,000", Currencies.DEFAULT_EXPONENT))
    }

    @Test fun manyTinyAmountsAddUpExactly() {
        val l = ledger()
        repeat(1000) { l.recordDebt(yer, Minor(1), "2026-11-01").ok() } // 1000 x 0.01
        assertEquals(1000L, l.balance(yer))
        assertEquals("10", Minor(l.balance(yer)).display(Currencies.DEFAULT_EXPONENT))
    }

    @Test fun zeroAndNegativeAmountsAreRefused() {
        val l = ledger()
        assertEquals(LedgerError.AmountNotPositive, l.recordDebt(yer, Minor(0), "2026-11-01").err())
        assertEquals(LedgerError.AmountNotPositive, l.recordPayment(yer, Minor(-1), "2026-11-01").err())
    }

    // ---- big YER amounts ----
    @Test fun hundredBillionYerIsAccepted() {
        val l = ledger()
        val cap = Ledger.MAX_UNITS // 10^13 minor units = 100,000,000,000.00
        l.recordDebt(yer, Minor(cap), "2026-11-01").ok()
        assertEquals(cap, l.balance(yer))
        assertEquals("100000000000", Minor(cap).display(Currencies.DEFAULT_EXPONENT))
    }

    @Test fun oneUnitAboveTheCapIsRefused() {
        val l = ledger()
        assertEquals(LedgerError.AmountTooLarge, l.recordDebt(yer, Minor(Ledger.MAX_UNITS + 1), "2026-11-01").err())
        assertEquals(0, l.entries.size)
    }

    @Test fun manyLargeDebtsSumWithoutOverflow() {
        val l = ledger()
        repeat(1000) { l.recordDebt(yer, Minor(Ledger.MAX_UNITS), "2026-11-01").ok() } // 10^16, far below Long.MAX
        assertEquals(1000L * Ledger.MAX_UNITS, l.balance(yer))
    }

    @Test fun parseOfAVeryLongNumberDoesNotCrash() {
        assertNull(Minor.parse("9".repeat(16), Currencies.DEFAULT_EXPONENT))
        assertEquals(99_999_999_999_999_999L, Minor.parse("999999999999999.99", Currencies.DEFAULT_EXPONENT)!!.units)
    }
}
