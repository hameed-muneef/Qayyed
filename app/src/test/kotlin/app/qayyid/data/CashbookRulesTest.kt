package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CashbookRulesTest {
    private fun item(
        id: String,
        kind: CashKind,
        source: CashSource,
        amount: Long,
        date: String,
        currency: String = "YER",
        cancelled: Boolean = false,
        category: String = "عام",
        name: String? = null,
        note: String? = null,
        reference: String? = null,
    ) = CashItem(id, kind, source, category, currency, amount, date, note, name, cancelled = cancelled, reference = reference)

    @Test fun closeSnapshotCountsCumulativeLiveCashAndSeparatesDailyAutomaticFlows() {
        val items = listOf(
            item("old-in", CashKind.INCOME, CashSource.MANUAL, 1_000, "2026-03-01"),
            item("customer", CashKind.INCOME, CashSource.AUTO_CUSTOMER, 500, "2026-03-02"),
            item("manual-in", CashKind.INCOME, CashSource.MANUAL, 200, "2026-03-02"),
            item("supplier", CashKind.EXPENSE, CashSource.AUTO_SUPPLIER, 100, "2026-03-02"),
            item("cancelled", CashKind.INCOME, CashSource.AUTO_CUSTOMER, 900, "2026-03-02", cancelled = true),
            item("other-currency", CashKind.INCOME, CashSource.MANUAL, 50_000, "2026-03-02", currency = "SAR"),
            item("future", CashKind.INCOME, CashSource.MANUAL, 3_000, "2026-03-03"),
        )
        val close = CashbookClosingRules.snapshot(items, "2026-03-02", "YER", 1_550, " close ", 1L, 1)
        assertEquals(1_600L, close.expectedBalanceMinor)
        assertEquals(700L, close.incomeMinor)
        assertEquals(100L, close.expenseMinor)
        assertEquals(500L, close.customerCollectionsMinor)
        assertEquals(100L, close.supplierPaymentsMinor)
        assertEquals(-50L, close.differenceMinor)
        assertEquals(CashCloseStatus.SHORTAGE, close.status)
        assertEquals("close", close.note)
    }

    @Test fun emptyDayAndSurplusAreHandledAndCurrenciesRemainIndependent() {
        val empty = CashbookClosingRules.snapshot(emptyList(), "2026-03-02", "YER", 0L, null, 2L, 1)
        assertEquals(0L, empty.expectedBalanceMinor)
        assertEquals(CashCloseStatus.BALANCED, empty.status)
        val items = listOf(item("sar", CashKind.INCOME, CashSource.MANUAL, 400, "2026-03-02", currency = "SAR"))
        val sar = CashbookClosingRules.snapshot(items, "2026-03-02", "SAR", 500L, null, 3L, 1)
        val yer = CashbookClosingRules.snapshot(items, "2026-03-02", "YER", 0L, null, 3L, 1)
        assertEquals(400L, sar.expectedBalanceMinor)
        assertEquals(100L, sar.differenceMinor)
        assertEquals(CashCloseStatus.SURPLUS, sar.status)
        assertEquals(0L, yer.expectedBalanceMinor)
    }

    @Test fun closingFingerprintDetectsBackdatedAndCancelledChangesWithoutRewritingHistory() {
        val original = item("a", CashKind.INCOME, CashSource.MANUAL, 500, "2026-03-02")
        val rev = CashbookClosingRules.snapshot(listOf(original), "2026-03-02", "YER", 500, null, 1L, 1)
        val record = CashbookClosing("2026-03-02", "YER", listOf(rev))
        assertFalse(CashbookClosingRules.isStale(record, listOf(original)))
        assertTrue(CashbookClosingRules.isStale(record, listOf(original.copy(cancelled = true))))
        assertTrue(CashbookClosingRules.isStale(record, listOf(original, item("late", CashKind.EXPENSE, CashSource.MANUAL, 20, "2026-03-02"))))
        assertFalse(CashbookClosingRules.isStale(record, listOf(original, item("next", CashKind.INCOME, CashSource.MANUAL, 20, "2026-03-03"))))
    }

    @Test fun combinedCashFiltersUseArabicNormalizationAndStatus() {
        val rows = listOf(
            item("active", CashKind.INCOME, CashSource.AUTO_CUSTOMER, 1_250, "2026-03-02", name = "عبدالله", note = "فاتورة", reference = "P-001"),
            item("cancelled", CashKind.INCOME, CashSource.AUTO_CUSTOMER, 1_250, "2026-03-02", cancelled = true, name = "عبد الله"),
            item("other", CashKind.EXPENSE, CashSource.MANUAL, 1_250, "2026-03-03", category = "نقل"),
        )
        val result = CashbookFiltering.apply(
            rows,
            CashbookFilter(
                kind = CashKind.INCOME,
                source = CashSource.AUTO_CUSTOMER,
                status = CashItemStatus.ACTIVE,
                fromIso = "2026-03-01",
                toIso = "2026-03-02",
                query = "عبد الله",
                amountMinor = 1_250,
            ),
        )
        assertEquals(listOf("active"), result.map { it.id })
        assertEquals(listOf("cancelled"), CashbookFiltering.apply(rows, CashbookFilter(status = CashItemStatus.CANCELLED)).map { it.id })
    }

    @Test fun ledgerSearchMatchesArabicNamesReferencesAndKeepsCancellationVisible() {
        val party = PartyEntity("p", "أحمد", null, true, false, null, 1L)
        val payment = LedgerEntryEntity("pay", "P-0007", "PAYMENT", "p", "RECEIVABLE", "YER", 2_500, -2_500, "2026-03-02", null, "ملاحظة", 2L, null, null, "t")
        val reversal = LedgerEntryEntity("rev", "X-0008", "REVERSAL", "p", "RECEIVABLE", "YER", 2_500, 2_500, "2026-03-03", null, null, 3L, "pay", null, "t")
        val debt = LedgerEntryEntity("debt", "D-0001", "DEBT", "p", "RECEIVABLE", "YER", 1_000, 1_000, "2026-03-01", null, null, 1L, null, null, "t")
        val snapshot = Snapshot(null, listOf("YER"), listOf(party), listOf(payment, reversal, debt))
        // An exact amount needs a currency: the same raw integer is a different amount in every currency (the owner's decision, 12 Dec
        // 2026). With a currency it finds the row; without one the search refuses instead of matching across currencies or ignoring it.
        val results = AdvancedTransactionSearch.ledger(snapshot, CashbookFilter(query = "احمد", amountMinor = 2_500, currency = "YER"))
        assertTrue(
            "an amount with no currency must not be matched across currencies",
            AdvancedTransactionSearch.ledger(snapshot, CashbookFilter(query = "احمد", amountMinor = 2_500)).isEmpty(),
        )
        assertEquals(1, results.size)
        assertEquals("P-0007", results.single().reference)
        assertTrue(results.single().cancelled)
        assertEquals("pay", AdvancedTransactionSearch.ledger(snapshot, CashbookFilter(query = "P-0007")).single().id)
        assertEquals(listOf("debt"), AdvancedTransactionSearch.ledger(snapshot, CashbookFilter(transactionType = "DEBT")).map { it.id })
        assertEquals(listOf("debt"), AdvancedTransactionSearch.ledger(snapshot, CashbookFilter(status = CashItemStatus.ACTIVE)).map { it.id })
        assertEquals(listOf("pay"), AdvancedTransactionSearch.ledger(snapshot, CashbookFilter(status = CashItemStatus.CANCELLED)).map { it.id })
    }

    @Test fun ledgerSearchReturnsOnlyTheNewestRequestedResults() {
        val party = PartyEntity("p", "عميل", null, true, false, null, 1L)
        val entries = (1..20).map { day ->
            LedgerEntryEntity(
                "e$day", "R-$day", "DEBT", "p", "RECEIVABLE", "YER", day.toLong(), day.toLong(),
                "2026-03-%02d".format(day), null, "مطابقة", day.toLong(), null, null, "t",
            )
        }
        val results = AdvancedTransactionSearch.ledger(
            Snapshot(null, listOf("YER"), listOf(party), entries),
            CashbookFilter(query = "مطابقة"),
            limit = 3,
        )
        assertEquals(listOf("e20", "e19", "e18"), results.map { it.id })
    }
}
