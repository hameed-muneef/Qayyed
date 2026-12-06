package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.domain.StatementPeriod
import app.qayyid.export.StatementCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One date shape everywhere: day/month/year, Western digits, the year always there. A statement that spans two years
 * has to say which year each row is in, and the stored ISO form never reaches a page or a file.
 *
 * The CSV and the text file carry these dates as text; Excel reads a text cell like that in the reader's own locale or
 * as text, which is the price of choosing d/m/yyyy over ISO. The Excel file itself carries a real date cell, so it is
 * not exposed to that.
 */
class StatementDateShapeTest {
    private val party = PartyEntity("ali", "علي محمد", null, true, false, null, 1L)

    private fun entry(id: String, type: String, amount: Long, effect: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", type, "ali", Side.RECEIVABLE.name, "YER", amount, effect, date, null, null, 1L, null, null, "t", "")

    /** One debt in December 2026 and one payment in January 2027: a period that crosses the year. */
    private val snap = Snapshot(null, listOf("YER"), listOf(party), listOf(
        entry("d1", "DEBT", 100_000, 100_000, "2026-12-20"),
        entry("p1", "PAYMENT", 40_000, -40_000, "2027-01-05"),
    ))
    private val period = StatementPeriod.Period("2026-12-01", "2027-01-31")
    private val today = "2027-02-01"

    private fun text(f: StatementFile?) = f!!.bytes.toString(Charsets.UTF_8)

    @Test fun theOneDateShapeIsDayMonthYear() {
        assertEquals("9/3/2026", StatementCsv.dateText("2026-03-09"))
        assertEquals("20/12/2026", StatementCsv.dateText("2026-12-20"))
        assertEquals("5/1/2027", StatementCsv.dateText("2027-01-05"))
        // Anything that is not an ISO date is left alone, so a label can never turn into a wrong date.
        assertEquals("الرصيد السابق", StatementCsv.dateText("الرصيد السابق"))
        assertEquals("", StatementCsv.dateText(""))
    }

    @Test fun aStatementThatCrossesAYearSaysBothYears() {
        val files = listOf(
            "csv" to text(StatementExport.csv(snap, "ali", Side.RECEIVABLE, "YER", today, period)),
            "text" to text(StatementExport.txt(snap, "ali", Side.RECEIVABLE, "YER", today, period)),
            "combined csv" to text(StatementExport.csvCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), today, period)),
            "combined text" to text(StatementExport.txtCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), today, period)),
        )
        for ((name, body) in files) {
            assertTrue("$name: the December row must carry its year", body.contains("20/12/2026"))
            assertTrue("$name: the January row must carry its own year", body.contains("5/1/2027"))
            assertFalse("$name: no ISO date may reach the file", body.contains("2026-12-20") || body.contains("2027-01-05"))
        }
    }

    @Test fun theCashbookCsvCarriesTheYearToo() {
        val cash = CashbookSnapshot(listOf(CashEntry("c1", CashKind.INCOME, "مبيعات", "YER", 1_000L, "2026-03-04")), mode = Mode.BUSINESS)
        val body = text(CashbookExport.csv(snap, cash, "YER", "", null, null, today))
        assertTrue("the cashbook row must carry its year: $body", body.contains("4/3/2026"))
        assertFalse("no ISO date may reach the cashbook csv", body.contains("2026-03-04"))
    }
}
