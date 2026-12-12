package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CashbookExportFilterTest {
    @Test fun csvExportUsesTheSelectedDateCurrencyAndCategory() {
        val ledger = Snapshot(null, listOf("YER", "SAR"), emptyList(), emptyList())
        val cash = CashbookSnapshot(
            entries = listOf(
                CashEntry("match", CashKind.INCOME, "دخل-محدد", "YER", 500, "2026-03-02"),
                CashEntry("wrong-date", CashKind.INCOME, "دخل-محدد", "YER", 900, "2026-03-03"),
                CashEntry("wrong-currency", CashKind.INCOME, "دخل-محدد", "SAR", 1_000, "2026-03-02"),
                CashEntry("wrong-category", CashKind.EXPENSE, "مصروف-آخر", "YER", 200, "2026-03-02"),
            ),
            mode = Mode.BUSINESS,
        )
        val csv = String(CashbookExport.csv(
            ledger = ledger,
            cash = cash,
            currencyOrAll = "YER",
            periodLabel = "custom",
            fromIso = "2026-03-02",
            toIso = "2026-03-02",
            today = "2026-03-04",
            filter = CashbookFilter(category = "دخل-محدد"),
        ).bytes, Charsets.UTF_8)

        assertTrue(csv.contains("دخل-محدد"))
        assertTrue(csv.contains("2/3/2026"))
        assertTrue(csv.contains(CashbookExport.plainDecimal(500, "YER")))
        assertFalse(csv.contains("3/3/2026"))
        assertFalse(csv.contains("10.00"))
        assertFalse(csv.contains("مصروف-آخر"))
    }

    @Test fun allCurrencyExportIncludesLedgerOnlyCurrencies() {
        val party = PartyEntity("p", "عميل", null, true, false, null, 1L)
        val payment = LedgerEntryEntity(
            "pay", "P-1", "PAYMENT", "p", "RECEIVABLE", "SAR", 1_000, -1_000,
            "2026-03-02", null, null, 2L, null, null, "t",
        )
        val ledger = Snapshot(null, listOf("YER", "SAR"), listOf(party), listOf(payment))
        val cash = CashbookSnapshot(
            entries = listOf(CashEntry("manual", CashKind.INCOME, "دخل", "YER", 500, "2026-03-02")),
            mode = Mode.BUSINESS,
        )

        val csv = String(CashbookExport.csv(
            ledger, cash, "ALL", "all", null, null, "2026-03-04",
        ).bytes, Charsets.UTF_8)

        assertTrue(csv.contains("YER,"))
        assertTrue(csv.contains("SAR,"))
        assertTrue(csv.contains(ReservedCategories.CUSTOMER_PAYMENTS))
    }
}
