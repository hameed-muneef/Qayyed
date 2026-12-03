package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The note a merchant typed on an entry reaches the files built from the stored rows. */
class StatementNoteFilesTest {
    private val party = PartyEntity("ali", "علي محمد", null, true, false, null, 1L)

    private fun entry(id: String, ref: String, effect: Long, note: String?) =
        LedgerEntryEntity(id, ref, if (effect >= 0) "DEBT" else "PAYMENT", "ali", Side.RECEIVABLE.name, "YER", Math.abs(effect), effect, "2026-01-0" + ref.takeLast(1), null, note, 1L, null, null, "t", "")

    private val rows = listOf(entry("a", "D-1", 10_000L, "  بضاعة  "), entry("b", "P-2", -2_500L, "   "), entry("c", "D-3", 1_000L, null))
    private val snap = Snapshot(null, listOf("YER"), listOf(party), rows)

    @Test fun aBlankNoteIsNoNoteAndTheOtherIsTrimmed() {
        assertEquals(mapOf("a" to "بضاعة"), StatementExport.notesOf(rows))
    }

    @Test fun theCsvAndTheSheetBuiltFromStoredRowsCarryIt() {
        val csv = StatementExport.csv(snap, "ali", Side.RECEIVABLE, "YER", "2026-02-01")!!.bytes.toString(Charsets.UTF_8)
        assertTrue(csv.contains(",بضاعة\r\n"))
        var sheet = ""
        ZipInputStream(ByteArrayInputStream(StatementExport.xlsx(snap, "ali", Side.RECEIVABLE, "YER", "2026-02-01")!!.bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; val t = String(z.readBytes(), Charsets.UTF_8); if (e.name == "xl/worksheets/sheet1.xml") sheet = t }
        }
        assertTrue(sheet.contains(">بضاعة<"))
    }
}
