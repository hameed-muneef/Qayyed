package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * opening + debts - payments - إلغاء دين + إلغاء دفعة = closing, checked outside the Excel sheet.
 * CancellationTotalsTest holds it for the sheet. Here it is held for the figures StatementTotals gives every output, and
 * for the single-currency CSV, recomputed from the CSV's own cells. The PDF has no test of this kind: its drawing
 * does not run on the JVM, and its numbers come from the same two StatementTotals functions and the same cell functions
 * as the sheet (read in StatementPdf, not run).
 */
class StatementIdentityTest {
    private val acc = AccountKey("p1", Side.RECEIVABLE, "YER")
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    /** The four cases: a debt cancelled, a payment cancelled, an entry before the period cancelled inside it, and plain rows. */
    private fun ledger(): Ledger {
        val l = Ledger(setOf("YER"))
        val d0 = l.recordDebt(acc, Minor(7_000), "2025-12-01").ok()      // before the period, cancelled before it too
        l.recordDebt(acc, Minor(4_000), "2025-12-02").ok()               // before the period, cancelled inside it below
        l.reverse(d0.id, "2025-12-15").ok()
        l.recordDebt(acc, Minor(3_000), "2026-01-03").ok()               // plain
        val dm = l.recordDebt(acc, Minor(7_000), "2026-01-04").ok()      // cancelled inside
        l.reverse(dm.id, "2026-01-05").ok()
        val pm = l.recordPayment(acc, Minor(2_500), "2026-01-06").ok()   // a payment cancelled inside
        l.reverse(pm.id, "2026-01-07").ok()
        l.recordPayment(acc, Minor(1_000), "2026-01-08").ok()            // plain
        val d1 = l.entries.first { it.entryDate == "2025-12-02" }
        l.reverse(d1.id, "2026-01-09").ok()                              // the entry before the period, cancelled inside it
        return l
    }

    /** One statement row for the totals: its effect, and whether it is a cancellation row. */
    private class R(val effect: Long, val cancel: Boolean = false)

    @Test fun theTotalsIdentityHoldsOnEveryMixOfCancellations() {
        val cases = listOf(
            // opening, rows
            0L to listOf(R(7_000), R(-7_000, true), R(3_000), R(-1_000)),                    // a cancelled debt
            0L to listOf(R(10_000), R(-2_500), R(2_500, true)),                              // a cancelled payment
            4_000L to listOf(R(-4_000, true), R(3_000)),                                     // an entry before the period, cancelled inside it
            4_000L to listOf(R(3_000), R(-1_000)),                                           // plain rows inside the period
            0L to listOf(R(7_000), R(-7_000, true), R(-2_500), R(2_500, true), R(3_000)),    // both kinds in one statement
        )
        for ((opening, rows) in cases) {
            val plain = rows.filter { !it.cancel }
            val cancels = rows.filter { it.cancel }.map { it.effect }
            val debts = plain.filter { it.effect >= 0 }.sumOf { it.effect }
            val pays = plain.filter { it.effect < 0 }.sumOf { -it.effect }
            val closing = opening + rows.sumOf { it.effect }
            assertEquals(
                closing,
                opening + debts - pays - StatementTotals.cancelledDebts(cancels) + StatementTotals.cancelledPayments(cancels),
                "opening $opening, rows ${rows.map { it.effect }}",
            )
        }
    }

    private fun minor(cell: String): Long = if (cell.isEmpty()) 0L else cell.toBigDecimal().movePointRight(2).toLong()

    @Test fun theCsvRowsReplayToTheClosingFigureWithOpeningAndCancellations() {
        val csv = String(StatementCsv.exportAccount(ledger(), acc, "2026-01-01", "2026-01-31"), Charsets.UTF_8)
            .removePrefix("\uFEFF").trimEnd().split("\r\n").map { it.split(",") }
        val body = csv.drop(1)
        val openingRow = body.first()
        assertEquals(StatementCsv.OPENING_LABEL, openingRow[1])
        fun signed(row: List<String>): Long {
            val v = minor(row[5])
            return when (row[6]) { Unsigned.ROW_OWED -> v; Unsigned.ROW_CREDIT -> -v; else -> 0L }
        }
        val opening = signed(openingRow)
        // The file's own closing line is the last row now; the rows above it are the entries it adds up.
        val closingRow = body.last()
        val rows = body.drop(1).dropLast(1)
        val debts = rows.sumOf { minor(it[3]) }
        val pays = rows.sumOf { minor(it[4]) }
        val debtLabel = "إلغاء قيد: " + Unsigned.typeWord(EntryType.DEBT)
        val payLabel = "إلغاء قيد: " + Unsigned.typeWord(EntryType.PAYMENT)
        val offDebts = rows.filter { it[1].startsWith(debtLabel) }.sumOf { minor(it[7]) }
        val offPays = rows.filter { it[1].startsWith(payLabel) }.sumOf { minor(it[7]) }
        assertEquals(4_000L, opening, "7,000 and its cancellation net to zero, then 4,000 stands")
        assertEquals(3_000L + 7_000L, debts, "the debt column, the cancelled 7,000 row included")
        assertEquals(2_500L + 1_000L, pays, "the payment column, the cancelled 2,500 row included")
        assertEquals(7_000L + 4_000L, offDebts, "both cancelled debts, one of them from before the period")
        assertEquals(2_500L, offPays)
        val closing = minor(closingRow[5])
        assertEquals(closing, opening + debts - pays - offDebts + offPays, "the identity, from the CSV's own cells")
        assertEquals(2_000L, closing)
    }
}
