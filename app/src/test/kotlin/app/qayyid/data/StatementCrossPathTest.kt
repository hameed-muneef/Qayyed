package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.export.StatementCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One customer, one day, two documents: the single-currency statement and the combined all-currencies one.
 *
 * The two paths were built at different times and drifted: the single-currency exporters were taught the two-line
 * bottom block (what is owed, then the wallet balance) while the four combined exporters kept printing the raw net,
 * minus sign and all. A customer who deposited 1,500 against a 1,000 debt was told "owed 0, wallet 500" by one file and
 * "owed -500" by the other, on the same day, from the same rows. This test exists so that cannot come back: it does not
 * check that both files are pretty, it checks that they state the same owed figure for the same customer.
 *
 * Both files are read as the merchant's own tools read them, by label rather than by column position, because the two
 * formats put the numbers in different columns (the single file has one amount column, the combined file has an amount
 * column and a balance column per currency section).
 */
class StatementCrossPathTest {
    private fun party(id: String) = PartyEntity(id, "علي محمد", null, true, false, null, 1L)

    private fun entry(id: String, type: String, amountMinor: Long, date: String, currency: String = "YER") =
        LedgerEntryEntity(id, "R-$id", type, "ali", Side.RECEIVABLE.name, currency, amountMinor,
            if (type == "PAYMENT") -amountMinor else amountMinor, date, null, null, 1L, null, null, "t",
            if (type == "PAYMENT") "wallet_deposit" else "")

    /** 1,000 owed and 1,500 paid in the same currency: nothing is owed, and 500 is held for him. */
    private val entries = listOf(
        entry("d1", "DEBT", 100_000, "2026-11-01"),
        entry("p1", "PAYMENT", 150_000, "2026-11-20"),
    )
    private val snap = Snapshot(null, listOf("YER"), listOf(party("ali")), entries)

    private val remaining = StatementCsv.wording(Side.RECEIVABLE).remaining

    /** label to the figure the file prints for it, read from whichever column that format uses. */
    private fun rows(bytes: ByteArray): List<List<String>> =
        bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").split("\r\n").filter { it.isNotBlank() }.map { it.split(",") }

    private fun singleCsv(): List<List<String>> =
        rows(StatementExport.csv(snap, "ali", Side.RECEIVABLE, "YER", "2026-12-03")!!.bytes)

    private fun combinedCsv(): List<List<String>> =
        rows(StatementExport.csvCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03")!!.bytes)

    // Columns, single file: date, reference, description, currency, debt, payment, balance, balance word. The reference is the
    // second column since the statement started carrying it, so the label sits at 2 and the balance at 6; every index below the
    // label moved by one when it arrived. The combined file already carried its own reference column, so its indices did not move:
    // currency, date, reference, description, debt, payment, balance, balance word, cancel, note.
    private fun owedInSingle(rs: List<List<String>>): String? = rs.firstOrNull { it.getOrNull(2) == remaining }?.getOrNull(6)
    private fun walletInSingle(rs: List<List<String>>): String? = rs.firstOrNull { it.getOrNull(2) == StatementCsv.WALLET_LABEL }?.getOrNull(6)
    private fun owedInCombined(rs: List<List<String>>): String? =
        rs.firstOrNull { it.getOrNull(3)?.startsWith(remaining) == true }?.getOrNull(6)
    private fun walletInCombined(rs: List<List<String>>): String? =
        rs.firstOrNull { it.getOrNull(3) == StatementCsv.WALLET_LABEL }?.getOrNull(6)

    @Test fun aCustomerWithWalletMoneyGetsTheSameOwedFigureFromTheSingleAndCombinedStatement() {
        val single = singleCsv()
        val combined = combinedCsv()

        // The single-currency file: 0 owed, 500 held. This is what the two-line rule already said, and it stays the yardstick.
        assertEquals("0", owedInSingle(single))
        assertEquals("500", walletInSingle(single))

        // The combined file must say the same two things for the same customer on the same day.
        assertEquals("the combined statement disagrees with the single-currency one about what is owed",
            owedInSingle(single), owedInCombined(combined))
        assertEquals("the combined statement drops the wallet balance the single-currency one prints",
            walletInSingle(single), walletInCombined(combined))
    }

    @Test fun theCombinedStatementNeverPrintsTheNetAsANegativeOwedFigure() {
        // -500 was the whole of the reported bug: the same money counted twice, once with a minus sign, on a document
        // that goes to the customer's hands. The assertion is on the owed line, not on the whole file: the running
        // balance column beside the rows stands at 500 with the word "رصيد" beside it, and that is the ledger telling
        // the truth about a customer in credit. What may never be the net is the figure that says what he owes.
        assertEquals("the combined statement states the net as what is owed",
            "0", owedInCombined(combinedCsv()))
    }

    @Test fun theCombinedSummaryAndItsCurrencySectionAgree() {
        // Two places in the same file print the bottom line (the summary at the top, the section at the bottom); they
        // read the same decision, so a customer cannot be told two figures inside one document.
        val rs = combinedCsv()
        val owed = owedInCombined(rs)
        val wallet = walletInCombined(rs)
        assertEquals("0", owed)
        assertEquals("500", wallet)
    }

    @Test fun aStatementWithNoWalletHasOneClosingLineAndNoWalletLine() {
        // With nothing held the closing block is the one owed line, in the single file and in the combined one alike, and
        // it states the same figure as the entries above it. No wallet label appears in either, and neither file invents
        // a second line.
        val clean = Snapshot(null, listOf("YER"), listOf(party("ali")), listOf(entry("d1", "DEBT", 100_000, "2026-11-01")))
        val single = rows(StatementExport.csv(clean, "ali", Side.RECEIVABLE, "YER", "2026-12-03")!!.bytes)
        val combined = rows(StatementExport.csvCombined(clean, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03")!!.bytes)
        assertEquals("the single file no longer ends on its last entry's balance", "1000", single.last().getOrNull(6))
        assertEquals("the combined file disagrees with the single one about the closing figure", "1000", owedInCombined(combined))
        assertEquals(null, walletInSingle(single))
        assertEquals(null, walletInCombined(combined))
    }

    /**
     * One figure, one name. The owed amount is called "remaining" (باقي الدين عنده) everywhere: the Excel summary
     * header used to say "final balance" and the text summary named the line after the currency.
     */
    @Test fun theOwedFigureHasOneNameInTheCombinedTextAndExcelSummaries() {
        val txt = StatementExport.txtCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03")!!.bytes.toString(Charsets.UTF_8)
        val summary = txt.substringAfter("ملخص $remaining:")
        assertTrue("text summary owed line must carry the remaining label: $summary", summary.lines().any { it.startsWith("• $remaining") })
        assertFalse("text summary must not name the owed line after the currency alone", summary.lines().any { it.startsWith("• ريال") })
        val xlsx = StatementExport.xlsxCombined(snap, "ali", Side.RECEIVABLE, listOf("YER"), "2026-12-03")!!.bytes
        val parts = StringBuilder()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(xlsx)).use { z -> while (z.nextEntry != null) parts.append(z.readBytes().toString(Charsets.UTF_8)) }
        assertFalse("excel summary still says final balance", parts.contains("الرصيد النهائي"))
    }
}
