package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Entry
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Two identical payments on one day are both real, and the reference is the only thing in the file that tells them apart.
 *
 * The xlsx has carried the reference in column B since it was written; the CSV did not carry it at all, so a merchant reconciling
 * against the CSV could see two identical rows and could not name either one. The CSV now prints it in its second column, where the
 * xlsx and the converted sheet already put it, and this case holds both formats to the same answer.
 */
class StatementReferenceColumnTest {
    private val customer = AccountKey("p1", Side.RECEIVABLE, "YER")

    private fun payment(id: String, amount: Long, date: String, written: Long, reference: String) =
        Entry(
            id = id, type = EntryType.PAYMENT, account = customer,
            amount = Minor(amount), effect = -amount, entryDate = date,
            createdAt = written, reference = reference,
        )

    private fun cells(csv: ByteArray): List<List<String>> =
        String(csv, Charsets.UTF_8).removePrefix("\uFEFF").trimEnd().split("\r\n").map { line ->
            val out = mutableListOf<String>(); val cur = StringBuilder(); var quoted = false; var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
                    else -> cur.append(c)
                }
                i++
            }
            out += cur.toString(); out
        }

    @Test fun twoIdenticalSameDayPaymentsPrintTheirOwnReferencesInTheCsv() {
        val stored = listOf(
            payment("p1", 500, "2026-03-09", 1_000, "P-000001"),
            payment("p2", 500, "2026-03-09", 2_000, "P-000002"),
        )
        val rows = cells(StatementCsv.exportAccount(Ledger.ofStoredEntries(setOf("YER"), stored), customer))
        assertEquals("الرقم", rows[0][1], "the reference column sits directly after the date, where the xlsx has it")
        assertEquals(listOf("P-000001", "P-000002"), rows.drop(1).dropLast(1).map { it[1] })
        // The two rows are otherwise identical, which is exactly why the reference has to be there.
        assertEquals(listOf("5", "5"), rows.drop(1).dropLast(1).map { it[5] })
    }

    @Test fun theXlsxCarriesTheSameTwoReferences() {
        val rows = listOf(
            XlsxStatement.Row("2026-03-09", "P-000001", "دفع لي", -500, -500),
            XlsxStatement.Row("2026-03-09", "P-000002", "دفع لي", -500, -1_000),
        )
        val bytes = XlsxStatement.build(
            shopName = "Shop", partyName = "Salem", partyRole = "عميل", currencyName = "ريال يمني", currencyCode = "YER",
            createdDate = "2026-03-09", remainingLabel = "باقي الدين عنده", rows = rows, closingMinor = -1_000,
        )
        val sheet = sheetXml(bytes)
        assertTrue(sheet.contains("P-000001"), "the first reference is in the sheet")
        assertTrue(sheet.contains("P-000002"), "the second reference is in the sheet")
    }

    /** The first worksheet's XML, so the assertion reads the cells rather than the compressed bytes. */
    private fun sheetXml(xlsx: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(xlsx)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "xl/worksheets/sheet1.xml") return String(zip.readBytes(), Charsets.UTF_8)
            }
        }
        return ""
    }
}
