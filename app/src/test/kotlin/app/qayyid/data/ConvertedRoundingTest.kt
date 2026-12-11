package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A rate with a long fraction, the case where rounding per row and rounding the raw total give different answers.
 *
 * 1 USD is typed as 530.005 YER, so 1.00 USD converts to exactly 53,000.5 minor units of YER and has to be rounded
 * somewhere. It is rounded once, per row, at conversion time: each row prints 53,001 and the two of them print a total of
 * 106,002. Rounding the raw sum instead would print 106,001, a figure the two rows above it do not add up to, and that is
 * the number this test refuses.
 */
class ConvertedRoundingTest {
    private val party = PartyEntity("p", "عميل", null, true, false, null, 1L)

    private fun entry(id: String, amountMinor: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", "DEBT", "p", Side.RECEIVABLE.name, "USD", amountMinor, amountMinor,
            date, null, null, 1L, null, null, "t", "")

    private val snap = Snapshot(
        null, listOf("YER", "USD"), listOf(party),
        listOf(entry("d1", 100, "2026-11-01"), entry("d2", 100, "2026-11-02")),
    )

    private val doc = StatementExport.convertedDocument(
        snap, "p", Side.RECEIVABLE, listOf("YER", "USD"), "YER",
        mapOf("USD" to 530_005_000L), "2026-12-08", null,
    )!!

    private val debtTotal = "إجمالي " + StatementCsv.wording(Side.RECEIVABLE).debt

    @Test fun thePrintedTotalIsTheSumOfThePrintedRows() {
        val content = app.qayyid.export.StatementConverted.pdfCells(doc) { minor, currency -> StatementPdf.money(minor, currency) }
        val data = content.convertedRows.filter { !it.total }
        assertEquals("two converted rows", 2, data.size)
        assertEquals("each 1.00 USD row rounds to 53,001 minor", 53_001L, ConvertedStatementFixture.minor(data[0].cells[4]))
        val debts = data.sumOf { ConvertedStatementFixture.minor(it.cells[4]) }
        assertEquals("the column is the sum of the rounded rows", 106_002L, debts)
        assertEquals("and the printed total is that column", debts,
            ConvertedStatementFixture.minor(content.convertedRows.single { it.total && it.cells[2] == debtTotal }.cells[4]))
        assertEquals("the closing line agrees", debts,
            ConvertedStatementFixture.minor(content.convertedRows.last().cells[5]))
        assertEquals("the rounded-sum-of-raw-values answer never reaches the page", 0,
            content.convertedRows.count { row -> row.cells.any { it.replace(",", "") == "1060.01" } })
    }
}
