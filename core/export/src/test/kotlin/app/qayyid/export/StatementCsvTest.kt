package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatementCsvTest {
    private val customerYer = AccountKey("p1", Side.RECEIVABLE, "YER")
    private val customerSar = AccountKey("p1", Side.RECEIVABLE, "SAR")
    private val supplierYer = AccountKey("s1", Side.PAYABLE, "YER")

    private fun ledger() = Ledger(setOf("YER", "SAR", "USD"))
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun ByteArray.text(): String = String(this, Charsets.UTF_8)
    private fun ByteArray.rows(): List<List<String>> =
        text().removePrefix("\uFEFF").trimEnd().split("\r\n").map { line ->
            val out = mutableListOf<String>(); val cur = StringBuilder(); var q = false; var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    q && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                    c == '"' -> q = !q
                    c == ',' && !q -> { out += cur.toString(); cur.clear() }
                    else -> cur.append(c)
                }
                i++
            }
            out += cur.toString(); out
        }

    @Test fun startsWithUtf8BomSoExcelReadsArabic() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        val csv = StatementCsv.exportAccount(l, customerYer)
        assertEquals(listOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), csv.take(3))
        // The bytes after the BOM decode as real UTF-8 Arabic.
        assertTrue(csv.text().startsWith("\uFEFF"))
        assertTrue(csv.text().contains("التاريخ"))
    }

    @Test fun customerHeadersUseTheAgreedWording() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        val header = StatementCsv.exportAccount(l, customerYer).rows().first()
        assertEquals(listOf("التاريخ", "البيان", "العملة", "المبلغ", "الدين باقي عنده"), header)
        val body = StatementCsv.exportAccount(l, customerYer).text()
        assertTrue(body.contains("دين عنده"))
        assertFalse(body.contains("دين له عندي"))
        assertFalse(body.contains("ما دفعته له"))
        assertFalse(body.contains("الدين باقي له عندي"))
    }

    @Test fun supplierHeadersUseTheAgreedWording() {
        val l = ledger()
        l.recordDebt(supplierYer, Minor(10_000), "2026-01-01")
        val header = StatementCsv.exportAccount(l, supplierYer).rows().first()
        assertEquals(listOf("التاريخ", "البيان", "العملة", "المبلغ", "الدين باقي له عندي"), header)
        val body = StatementCsv.exportAccount(l, supplierYer).text()
        assertTrue(body.contains("دين له عندي"))
        assertFalse(body.contains("دين عنده"))
        assertFalse(body.contains("دفع لي"))
    }

    @Test fun oneFilePerCurrencyNeverMixed() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        l.recordDebt(customerSar, Minor(5_000), "2026-01-02")
        val files = StatementCsv.exportParty(l, "p1", Side.RECEIVABLE)
        assertEquals(setOf("YER", "SAR"), files.keys)
        val yer = files.getValue("YER").text()
        val sar = files.getValue("SAR").text()
        assertTrue(yer.contains("YER"))
        assertFalse(yer.contains("SAR"))
        assertTrue(sar.contains("SAR"))
        assertFalse(sar.contains("YER"))
    }

    @Test fun rowsCarryAgreedLabelsAndRunningBalance() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        l.recordPayment(customerYer, Minor(2_500), "2026-01-02")
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals(listOf("2026-01-01", "دين عنده", "YER", "100.00", "100.00"), rows[1])
        assertEquals(listOf("2026-01-02", "دفع لي", "YER", "-25.00", "75.00"), rows[2])
        assertEquals("75", Minor(l.balance(customerYer)).display())
    }

    @Test fun supplierRowsMirrorTheCustomerSide() {
        val l = ledger()
        l.recordDebt(supplierYer, Minor(10_000), "2026-01-01")
        l.recordPayment(supplierYer, Minor(4_000), "2026-01-02")
        val rows = StatementCsv.exportAccount(l, supplierYer).rows()
        assertEquals(listOf("2026-01-01", "دين له عندي", "YER", "100.00", "100.00"), rows[1])
        assertEquals(listOf("2026-01-02", "ما دفعته له", "YER", "-40.00", "60.00"), rows[2])
    }

    @Test fun reversalReadsTasheehAndReversedEntryReadsMulgha() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        val p = l.recordPayment(customerYer, Minor(2_500), "2026-01-02").ok()
        l.reverse(p.id, "2026-01-03")
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals("دفع لي - ملغى", rows[2][1])
        assertEquals("تصحيح", rows[3][1])
        assertEquals("25.00", rows[3][3]) // the reversal puts the payment's effect back
        assertEquals("100.00", rows[3][4])
    }

    @Test fun escapesCommasQuotesAndNewlines() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(100), "2026-01-01")
        val text = StatementCsv.exportAccount(l, customerYer, currencyLabel = { "a,b\"c\nd" }).text()
        assertTrue(text.contains("\"a,b\"\"c\nd\""))
        val guarded = StatementCsv.exportAccount(l, customerYer, currencyLabel = { "=cmd" }).text()
        assertTrue(guarded.contains("'=cmd"))
    }

    @Test fun periodStatementStartsWithOpeningBalance() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        l.recordPayment(customerYer, Minor(2_500), "2026-01-05")
        l.recordDebt(customerYer, Minor(1_000), "2026-02-01")
        val csv = StatementCsv.exportAccount(l, customerYer, from = "2026-01-01", to = "2026-01-31")
        val rows = csv.rows()
        assertEquals(listOf("2026-01-01", "الدين باقي عنده", "YER", "", "0.00"), rows[1]) // opening
        assertEquals(4, rows.size) // header + opening + the two entries in range
        assertEquals("75.00", rows.last()[4])
        val (opening, closing) = l.statement(customerYer, "2026-01-01", "2026-01-31")
        assertEquals(StatementCsv.amount(opening), rows[1][4])
        assertEquals(StatementCsv.amount(closing), rows.last()[4])
    }

    @Test fun emptyAccountExportsHeadersOnly() {
        val l = ledger()
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals(1, rows.size)
    }

    @Test fun thousandsSeparatorsAndFormulaGuard() {
        assertEquals("1,234,567.89", StatementCsv.amount(123_456_789))
        assertEquals("-1,000.05", StatementCsv.amount(-100_005))
        assertEquals("0.05", StatementCsv.amount(5))
        val l = ledger()
        l.recordDebt(customerYer, Minor(123_456_789), "2026-01-01")
        assertTrue(StatementCsv.exportAccount(l, customerYer).text().contains("\"1,234,567.89\""))
        val labelled = StatementCsv.exportAccount(l, customerYer, currencyLabel = { "ريال يمني" }).text()
        assertTrue(labelled.contains("ريال يمني"))
        assertFalse(labelled.contains("YER"))
    }
}
