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
