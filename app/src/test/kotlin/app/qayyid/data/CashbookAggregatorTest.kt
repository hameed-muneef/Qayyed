package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the cashbook feed and totals (no Android). */
class CashbookAggregatorTest {
    private fun manual(id: String, kind: CashKind, cur: String, minor: Long, date: String, cat: String = "x") =
        CashEntry(id, kind, cat, cur, minor, date)

    private val parties = listOf(
        PartyEntity("c1", "عميل", null, true, false, null, 1L),
        PartyEntity("s1", "مورد", null, false, true, null, 1L),
    )

    private fun payment(id: String, party: String, side: String, cur: String, amt: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", "PAYMENT", party, side, cur, amt, -amt, date, null, null, 1L, null, null, "t")

    private fun reversal(id: String, of: LedgerEntryEntity) =
        LedgerEntryEntity(id, "X-$id", "REVERSAL", of.partyId, of.side, of.currency, of.amountMinor, -of.effectMinor, "2026-11-20", null, null, 2L, of.id, null, "t")

    private fun debt(id: String, party: String, side: String, cur: String, amt: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", "DEBT", party, side, cur, amt, amt, date, null, null, 1L, null, null, "t")

    /** The opening balance is gone: a row written in that category before the rule is ignored by the feed and by every total. */
    @Test fun anOpeningBalanceRowIsIgnoredByTheFeedAndTheTotals() {
        val cash = CashbookSnapshot(
            listOf(
                manual("o1", CashKind.INCOME, "YER", 100_000, "2026-11-01", CashbookSnapshot.OPENING_BALANCE_CAT),
                manual("m1", CashKind.INCOME, "YER", 3_000, "2026-11-02", "مبيعات نقدية"),
            ),
            mode = Mode.BUSINESS,
        )
        val snap = Snapshot(null, listOf("YER"), parties, emptyList())
        val items = CashbookAggregator.unifiedItems(snap, cash)
        assertEquals("an opening-balance row is still in the feed", listOf("m1"), items.map { it.id })
        assertEquals("the opening balance still counts as income", 3_000L, items.filter { it.kind == CashKind.INCOME }.sumOf { it.amountMinor })
    }

    /** An advance carries the ledger's own purpose onto the cashbox row, so it cannot read as a payment of a bill. */
    @Test fun anAdvanceKeepsItsPurposeOnTheCashboxRow() {
        val deposit = LedgerEntryEntity("w1", "R-w1", "PAYMENT", "s1", "PAYABLE", "YER", 5_000, -5_000,
            "2026-11-12", null, null, 1L, null, null, "t", LedgerEntryEntity.PURPOSE_WALLET_DEPOSIT)
        val snap = Snapshot(null, listOf("YER"), parties, listOf(deposit))
        val item = CashbookAggregator.unifiedItems(snap, CashbookSnapshot.EMPTY).single()
        assertEquals("the advance lost its purpose on the way into the cashbox", LedgerEntryEntity.PURPOSE_WALLET_DEPOSIT, item.purpose)
        assertEquals("an advance must not change the cash direction", CashKind.EXPENSE, item.kind)
        assertEquals(5_000L, item.amountMinor)
    }

    @Test fun reversedPaymentStaysInTheFeedMarkedCancelled_andDebtsAreNever() {
        val p1 = payment("p1", "c1", "RECEIVABLE", "YER", 500, "2026-11-10")
        val p2 = payment("p2", "c1", "RECEIVABLE", "YER", 700, "2026-11-11")
        val snap = app.qayyid.data.Snapshot(null, listOf("YER"), parties, listOf(debt("d1", "c1", "RECEIVABLE", "YER", 5000, "2026-11-01"), p1, p2, reversal("r1", p1)))
        val items = CashbookAggregator.unifiedItems(snap, CashbookSnapshot.EMPTY)
        // The cancelled payment is not dropped: the person sees that something was cancelled, on its own date.
        assertEquals(listOf("auto_p2", "auto_p1"), items.map { it.id })
        assertEquals(CashKind.INCOME, items[0].kind)
        assertFalse(items[0].cancelled)
        assertTrue(items[1].cancelled)
        assertEquals("p1", items[1].linkedEntryId)
    }

    @Test fun cancelledPaymentCountsNothingInTotalsButStaysInItems() {
        val p1 = payment("p1", "c1", "RECEIVABLE", "YER", 500, "2026-11-10")
        val p2 = payment("p2", "c1", "RECEIVABLE", "YER", 700, "2026-11-11")
        val snap = app.qayyid.data.Snapshot(null, listOf("YER"), parties, listOf(p1, p2, reversal("r1", p1)))
        val items = CashbookAggregator.unifiedItems(snap, CashbookSnapshot.EMPTY)
        val sum = CashbookAggregator.summarize(items, "YER")
        assertEquals(2, sum.items.size) // both rows are shown
        assertEquals(700L, sum.incomeMinor) // only the live payment counts
        assertEquals(0L, sum.expenseMinor)
        assertEquals(700L, sum.netMinor)
        assertEquals(700L, sum.incomeBreakdown.single().amountMinor) // the breakdown skips the cancelled row too
    }

    @Test fun supplierPaymentIsExpense() {
        val snap = app.qayyid.data.Snapshot(null, listOf("YER"), parties, listOf(payment("p1", "s1", "PAYABLE", "YER", 900, "2026-11-10")))
        val it = CashbookAggregator.unifiedItems(snap, CashbookSnapshot.EMPTY).single()
        assertEquals(CashKind.EXPENSE, it.kind)
        assertEquals(CashSource.AUTO_SUPPLIER, it.source)
    }

    @Test fun totalsAreExactPerCurrencyAndNeverMixed() {
        val items = listOf(
            CashItem("a", CashKind.INCOME, CashSource.MANUAL, "c", "YER", 1005, "2026-11-10"),
            CashItem("b", CashKind.EXPENSE, CashSource.MANUAL, "c", "YER", 5, "2026-11-10"),
            CashItem("c", CashKind.INCOME, CashSource.MANUAL, "c", "SAR", 99999, "2026-11-10"),
        )
        val s = CashbookAggregator.summarize(items, "YER")
        assertEquals(1005L, s.incomeMinor); assertEquals(5L, s.expenseMinor); assertEquals(1000L, s.netMinor)
    }

    @Test fun periodBoundsAreInclusiveOnBothEnds() {
        val items = listOf("2026-11-09", "2026-11-10", "2026-11-16", "2026-11-17").mapIndexed { i, d ->
            CashItem("i$i", CashKind.INCOME, CashSource.MANUAL, "c", "YER", 100, d)
        }
        val s = CashbookAggregator.summarize(items, "YER", "2026-11-10", "2026-11-16")
        assertEquals(listOf("2026-11-16", "2026-11-10"), s.items.map { it.dateIso }.sortedDescending())
        assertEquals(200L, s.incomeMinor)
    }

    @Test fun netCanBeNegative_andFractionsStayInRange() {
        val items = listOf(CashItem("a", CashKind.EXPENSE, CashSource.MANUAL, "c", "YER", 300, "2026-11-10"))
        val s = CashbookAggregator.summarize(items, "YER")
        assertEquals(-300L, s.netMinor)
        assertTrue(s.expenseBreakdown.all { it.fraction in 0f..1f })
        assertTrue(CashbookAggregator.summarize(emptyList(), "YER").incomeBreakdown.isEmpty())
    }

    @Test fun manualCategoryWithAnAutoCategoryNameMergesIntoOneRow_knownLimit() {
        // Documents the review finding: a user category named like an automatic one is merged, and isAuto comes from the first item.
        val items = listOf(
            CashItem("a", CashKind.INCOME, CashSource.AUTO_CUSTOMER, "تحصيل عملاء", "YER", 100, "2026-11-10"),
            CashItem("b", CashKind.INCOME, CashSource.MANUAL, "تحصيل عملاء", "YER", 100, "2026-11-10"),
        )
        val s = CashbookAggregator.summarize(items, "YER")
        assertEquals(1, s.incomeBreakdown.size)
        assertEquals(200L, s.incomeBreakdown[0].amountMinor)
    }

    @Test fun sameDayOrderIsStableAndManualSortsAboveAuto() {
        val snap = app.qayyid.data.Snapshot(null, listOf("YER"), parties, listOf(payment("p1", "c1", "RECEIVABLE", "YER", 500, "2026-11-10")))
        val items = CashbookAggregator.unifiedItems(snap, CashbookSnapshot(listOf(manual("c_1_a", CashKind.INCOME, "YER", 1, "2026-11-10")), mode = Mode.BUSINESS))
        assertEquals(listOf("c_1_a", "auto_p1"), items.map { it.id })
        assertFalse(items.isEmpty())
    }
}
