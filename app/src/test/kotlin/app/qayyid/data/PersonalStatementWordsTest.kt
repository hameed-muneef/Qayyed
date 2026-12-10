package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The personal book's statements and rows name the direction in that book's own pair («عليه دين» / «له دين») and never
 * in a phrase about a supplier or a customer, and the business book keeps the words the owner set for it.
 *
 * The fault this pins was present before the wording change and is the reason the pair reaches the statement at all: the
 * closing word and the closing label of a personal statement were asked of the business vocabulary, so a personal
 * statement printed «عليك للمورد» and «باقي عليّ للمورد» under a party who is neither.
 *
 * The page itself draws glyphs, so this reads the closing word and the labels from the two functions the page asks
 * ([StatementExport.balanceWord], [StatementExport.summaryLabel]) and reads a whole statement from the plain-text export,
 * which prints the same block through the same object.
 */
class PersonalStatementWordsTest {
    private val party = PartyEntity("p1", "أبو أحمد", null, false, true, null, 1L)

    /** 2,500 owed to the party, so the shop owes him: the payable side with a positive balance. */
    private fun owed(amount: Long = 250_000L) = listOf(
        LedgerEntryEntity("d1", "R-d1", "DEBT", "p1", Side.PAYABLE.name, "YER", amount, amount, "2026-12-01",
            null, null, 1L, null, null, "t", ""),
    )

    /** 1,000 owed and 1,000 paid: the balance is zero and stands neither way. */
    private val settled = listOf(
        LedgerEntryEntity("d1", "R-d1", "DEBT", "p1", Side.PAYABLE.name, "YER", 100_000L, 100_000L, "2026-12-01",
            null, null, 1L, null, null, "t", ""),
        LedgerEntryEntity("p1", "R-p1", "PAYMENT", "p1", Side.PAYABLE.name, "YER", 100_000L, -100_000L, "2026-12-02",
            null, null, 1L, null, null, "t", ""),
    )

    private fun snap(entries: List<LedgerEntryEntity>) = Snapshot(null, listOf("YER"), listOf(party), entries)

    private fun statement(entries: List<LedgerEntryEntity>, personal: Boolean): String =
        StatementExport.txt(snap(entries), "p1", Side.PAYABLE, "YER", "2026-12-09", null, personal)!!
            .bytes.toString(Charsets.UTF_8)

    /** Every business word that names a supplier. A personal document may carry none of them. */
    private val supplierWords = listOf("المورد", "للمورد", "عند المورد", "عليّ للمورد")

    @Test
    fun aPersonalStatementSaysTheDirectionInItsOwnPair() {
        val text = statement(owed(), personal = true)
        assertTrue("the closing line and the row both name the direction: $text", text.contains(app.qayyid.P.partyCreditor))
        for (word in supplierWords) assertFalse("a personal statement printed «$word»: $text", text.contains(word))
    }

    @Test
    fun theBusinessStatementKeepsTheSupplierWords() {
        val text = statement(owed(), personal = false)
        assertTrue("the row word is the supplier's: $text", text.contains(app.qayyid.export.Unsigned.WE_OWE_SUPPLIER))
        assertTrue("the closing label is the supplier's: $text", text.contains(app.qayyid.export.Unsigned.SUPPLIER_OWED_SUMMARY))
    }

    @Test
    fun theClosingWordAndLabelAreTheBooksOwn() {
        // What the page asks for the figure under the closing line and for the label beside it.
        assertEquals(app.qayyid.P.partyCreditor, StatementExport.balanceWord(Side.PAYABLE, 250_000L, personal = true))
        assertEquals(app.qayyid.P.partyCreditor, StatementExport.summaryLabel(Side.PAYABLE, 250_000L, personal = true))
        assertEquals(app.qayyid.export.Unsigned.SUPPLIER_OWED, StatementExport.balanceWord(Side.PAYABLE, 250_000L, personal = false))
        assertEquals(app.qayyid.export.Unsigned.SUPPLIER_OWED_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, 250_000L, personal = false))
        // A surplus the party holds: the debt stands on him.
        assertEquals(app.qayyid.P.partyDebtor, StatementExport.balanceWord(Side.PAYABLE, -20_000L, personal = true))
        // The receivable side mirrors it: what he owes is «عليه دين», what he holds is «له دين».
        assertEquals(app.qayyid.P.partyDebtor, StatementExport.balanceWord(Side.RECEIVABLE, 30_000L, personal = true))
        assertEquals(app.qayyid.P.partyCreditor, StatementExport.balanceWord(Side.RECEIVABLE, -30_000L, personal = true))
        // A zero stands neither way, so it keeps the neutral label, which names no role.
        assertEquals(app.qayyid.export.Unsigned.SUPPLIER_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, 0L, personal = true))
    }

    @Test
    fun aSettledPersonalStatementNamesNoSupplier() {
        val text = statement(settled, personal = true)
        for (word in supplierWords) assertFalse("a settled personal statement printed «$word»: $text", text.contains(word))
    }

    @Test
    fun aPersonalCardRowUnderItsHeaderUsesThePair() {
        // The card's header states the direction, so a row that agrees with it is bare; a row that stands the other way
        // says so, and in the personal book it says so in its own pair rather than in a phrase about a supplier.
        assertEquals(app.qayyid.P.partyDebtor + " " + app.qayyid.ui.formatMinor(20_000L),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, personal = true))
        assertEquals(app.qayyid.P.partyCreditor + " " + app.qayyid.ui.formatMinor(20_000L),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = false, side = Side.PAYABLE, minor = 20_000L, personal = true))
        assertEquals(app.qayyid.ui.formatMinor(250_000L),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 250_000L, personal = true))
        // The business book's rows are unchanged.
        assertEquals(app.qayyid.export.Unsigned.ROW_EXCESS + " " + app.qayyid.ui.formatMinor(20_000L),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L))
    }
}
