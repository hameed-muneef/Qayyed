package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Statement files with awkward data: huge, long names, zero balance, cancelled rows, several currencies. */
class StatementEdgeDataTest {
    private val acc = AccountKey("p1", Side.RECEIVABLE, "YER")
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun lines(b: ByteArray) = String(b, Charsets.UTF_8).removePrefix("\uFEFF").trimEnd().split("\r\n")

    @Test fun tenThousandRowsKeepTheRunningBalanceAndFinishQuickly() {
        val l = Ledger(setOf("YER"))
        repeat(10_000) { i -> l.recordDebt(acc, Minor(100L + i), "2026-01-" + (1 + i % 28).toString().padStart(2, '0')).ok() }
        val t0 = System.nanoTime()
        val csv = StatementCsv.exportAccount(l, acc)
        val ms = (System.nanoTime() - t0) / 1_000_000
        val rows = lines(csv)
        assertEquals(10_002, rows.size, "the header, ten thousand rows, and the closing line")
        assertEquals(StatementCsv.amount(l.balance(acc), "YER"), rows[rows.size - 2].split(",")[5], "the balance column, not the word column")
        assertEquals(StatementCsv.amount(l.balance(acc), "YER"), rows.last().split(",")[5], "and the closing line agrees with the last row")
        assertTrue(ms < 5_000, "CSV of 10k rows took $ms ms")
    }

    @Test fun tenThousandRowXlsxIsWellFormedWithoutBidiControls() {
        var run = 0L
        val rows = (0 until 10_000).map { i -> run += 100L + i; XlsxStatement.Row("2026-01-01", "DEBT-%06d".format(i), "دين عنده", 100L + i, run) }
        val bytes = XlsxStatement.build("محل", "علي", "العميل", "ريال يمني", "YER", "2026-11-29", "باقي الدين عنده", rows, run)
        val db = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val text = String(z.readBytes(), Charsets.UTF_8)
                db.parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
                // Excel shows these as boxes.
                val bad = text.firstOrNull { it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' || it in '\u202A'..'\u202E' }
                assertEquals(null, bad, "bidi control in ${e.name}")
            }
        }
    }

    @Test fun veryLongArabicNameGivesASafeShortFileName() {
        val name = "عبد الرحمن بن محمد ".repeat(30) + "/\\:*?\"<>|"
        val f = StatementCsv.fileName(name, "YER", "2026-11-29")
        assertTrue(f.length <= 80, "file name is ${f.length} chars")
        assertTrue(f.startsWith("كشف-") && f.endsWith("-2026-11-29.csv"))
        assertFalse(f.any { it in "/\\:*?\"<>|" })
    }

    @Test fun aReservedPeriodSuffixIsCountedInsideTheSameEighty() {
        val name = "عبد الرحمن بن محمد ".repeat(30)
        val bare = StatementCsv.fileName(name, "YER", "2026-11-29")
        // What StatementExport.named adds for a period: "-" then the two ISO dates joined by "_".
        val suffix = "-2026-01-01_2026-02-01".length
        val withPeriod = StatementCsv.fileName(name, "YER", "2026-11-29", reserve = suffix)
        assertTrue(withPeriod.length + suffix <= 80, "name plus period is ${withPeriod.length + suffix} chars")
        assertTrue(withPeriod.length < bare.length, "the party name gives up the room, not the tail")
        assertTrue(withPeriod.startsWith("كشف-عبد"), withPeriod)
        assertTrue(withPeriod.endsWith("-ريال-يمني-2026-11-29.csv"), withPeriod)
        // Without a period nothing changes, so an unperioded name is exactly as long as it was.
        assertEquals(bare, StatementCsv.fileName(name, "YER", "2026-11-29", reserve = 0))
    }

    @Test fun zeroBalanceStatementShowsZeroAndNoNegativeZero() {
        val l = Ledger(setOf("YER"))
        l.recordDebt(acc, Minor(5_000), "2026-01-01").ok()
        l.recordPayment(acc, Minor(5_000), "2026-01-02").ok()
        val last = lines(StatementCsv.exportAccount(l, acc)).last().split(",")
        assertEquals("0", last[5], "a settled balance is 0")
        assertEquals("", last[6], "and it carries no word")
        assertFalse(last.any { it.trim() == "-0" }, "never a negative zero")
    }

    @Test fun cancelledDebtShowsCancelledMarkAndACorrectionRowAndEndsAtZero() {
        val l = Ledger(setOf("YER"))
        val d = l.recordDebt(acc, Minor(7_000), "2026-01-01").ok()
        l.reverse(d.id, "2026-01-02").ok()
        val rows = lines(StatementCsv.exportAccount(l, acc))
        assertEquals(4, rows.size, "header, the debt, its cancellation, and the closing line")
        assertEquals("دين عنده - ملغى", rows[1].split(",")[1], "the cancelled debt says so in its own label cell")
        assertTrue(rows[2].contains("إلغاء قيد: دين 1/1/2026"), rows[2])
        val cells = rows[2].split(",")
        assertEquals("", cells[3], "a cancellation is not a debt")
        assertEquals("", cells[4], "and not a payment")
        assertEquals("70", cells[7], "its figure is in the cancel column, positive")
        assertEquals("0", cells[5], "and the balance ends at zero")
        assertEquals("0", rows[3].split(",")[5], "and the closing line says the same")
    }

    @Test fun mixedCurrenciesNeverShareAFile() {
        val l = Ledger(setOf("YER", "SAR"))
        val sar = AccountKey("p1", Side.RECEIVABLE, "SAR")
        l.recordDebt(acc, Minor(100), "2026-01-01").ok()
        l.recordDebt(sar, Minor(200), "2026-01-01").ok()
        val files = StatementCsv.exportParty(l, "p1", Side.RECEIVABLE)
        assertEquals(setOf("YER", "SAR"), files.keys)
        val yer = String(files.getValue("YER"), Charsets.UTF_8)
        assertTrue(yer.contains("ريال يمني") && !yer.contains("ريال سعودي"))
    }

    @Test fun emptyPeriodStillWritesOpeningBalanceRow() {
        val l = Ledger(setOf("YER"))
        l.recordDebt(acc, Minor(9_900), "2026-01-01").ok()
        val rows = lines(StatementCsv.exportAccount(l, acc, "2026-03-01", "2026-03-31"))
        assertEquals(3, rows.size, "header, the opening row, and the closing line")
        assertEquals(StatementCsv.OPENING_LABEL, rows[1].split(",")[1], "the opening row is the opening row")
        assertEquals("99", rows[1].split(",")[5], rows[1])
        assertEquals("99", rows[2].split(",")[5], "the closing line repeats it, because nothing moved")
    }

    @Test fun biggestAmountIsWrittenExactly() {
        assertEquals("99999999999.99", StatementCsv.amount(9_999_999_999_999L, "YER"))
        assertEquals("-0.05", StatementCsv.amount(-5L, "YER"))
    }
}
