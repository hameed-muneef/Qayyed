package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.domain.StatementPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A period statement names its file by appending the period after the base name. The 80-character cap is on the name
 * the merchant sees in the share sheet, so the period has to be counted inside it rather than added past it: a long
 * party name must give up that room.
 */
class StatementFileNamePeriodTest {
    private val party = PartyEntity("ali", "عبد الرحمن بن محمد ".repeat(30), null, true, false, null, 1L)

    private fun entry(id: String, type: String, amount: Long, effect: Long, date: String) =
        LedgerEntryEntity(id, "R-$id", type, "ali", Side.RECEIVABLE.name, "YER", amount, effect, date, null, null, 1L, null, null, "t", "")

    private val snap = Snapshot(null, listOf("YER"), listOf(party), listOf(
        entry("d1", "DEBT", 100_000, 100_000, "2026-12-20"),
        entry("p1", "PAYMENT", 40_000, -40_000, "2027-01-05"),
    ))
    private val period = StatementPeriod.Period("2026-12-01", "2027-01-31")
    private val today = "2027-02-01"
    private val suffix = "-2026-12-01_2027-01-31"

    @Test fun everyPeriodStatementFileNameFitsEightyIncludingThePeriod() {
        val files = linkedMapOf(
            "csv" to StatementExport.csv(snap, "ali", Side.RECEIVABLE, "YER", today, period),
            "xlsx" to StatementExport.xlsx(snap, "ali", Side.RECEIVABLE, "YER", today, period),
            "txt" to StatementExport.txt(snap, "ali", Side.RECEIVABLE, "YER", today, period),
            "combined csv" to StatementExport.csvCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), today, period),
            "combined xlsx" to StatementExport.xlsxCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), today, period),
            "combined txt" to StatementExport.txtCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), today, period),
        )
        for ((kind, f) in files) {
            val name = f!!.fileName
            val ext = when {
                kind.endsWith("xlsx") -> ".xlsx"
                kind.endsWith("txt") -> ".txt"
                else -> ".csv"
            }
            assertTrue("$kind: ${name.length} chars: $name", name.length <= 80)
            assertTrue("$kind: the period must be in the name: $name", name.contains(suffix))
            assertTrue("$kind: the extension must survive: $name", name.endsWith(ext))
            assertTrue("$kind: the period must sit before the extension: $name", name.contains(suffix + ext))
        }
    }

    @Test fun aShortNameKeepsItsWholeSelfWithAPeriod() {
        val short = Snapshot(null, listOf("YER"), listOf(PartyEntity("ali", "علي محمد", null, true, false, null, 1L)), snap.entries)
        val f = StatementExport.csv(short, "ali", Side.RECEIVABLE, "YER", today, period)!!
        assertEquals("a short name is not shortened for the period",
            "كشف-علي-محمد-ريال-يمني-2027-02-01$suffix.csv", f.fileName)
    }
}
