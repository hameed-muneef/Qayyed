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

    /** The supplier's card and his statement read one vocabulary: the closing words ARE the card's headers, not copies. */
    @Test
    fun theSupplierStatementClosesInTheCardsWords() {
        assertEquals(app.qayyid.S.supplierDebtHeader, app.qayyid.export.Unsigned.SUPPLIER_OWED)
        assertEquals(app.qayyid.S.supplierCreditHeader, app.qayyid.export.Unsigned.SUPPLIER_CREDIT)
        assertEquals(app.qayyid.S.supplierDebtHeader, StatementExport.balanceWord(Side.PAYABLE, 250_000L, personal = false))
        assertEquals(app.qayyid.S.supplierCreditHeader, StatementExport.balanceWord(Side.PAYABLE, -20_000L, personal = false))
        // The summary labels are labels, not the closing word, and they stay exactly as they were.
        assertEquals(app.qayyid.export.Unsigned.SUPPLIER_OWED_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, 250_000L, personal = false))
        assertEquals(app.qayyid.export.Unsigned.SUPPLIER_CREDIT_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, -20_000L, personal = false))
    }

    @Test
    fun aSettledPersonalStatementNamesNoSupplier() {
        val text = statement(settled, personal = true)
        for (word in supplierWords) assertFalse("a settled personal statement printed «$word»: $text", text.contains(word))
    }

    /**
     * The guard Fateh asked for: every surface in the personal book that can put a word beside a figure, in one place, so
     * the next caller who forgets the book is caught here instead of on a phone. Each entry names the surface and the text
     * that surface would draw for a party who owes the shop money and for one the shop owes.
     */
    @Test
    fun noPersonalSurfacePrintsABusinessWord() {
        val surfaces = linkedMapOf(
            "card row, other way" to app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, personal = true),
            "card row, agreeing" to app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 250_000L, personal = true),
            "party list row" to app.qayyid.ui.balanceWords(Side.PAYABLE, 250_000L, personal = true),
            "collection card held line" to app.qayyid.ui.heldCreditText(40_000L, personal = true),
            "reminders card held line" to app.qayyid.ui.heldCreditText(3_000L, personal = true),
            "receipt line" to app.qayyid.ui.receiptTxWord("PAYMENT", customers = false, personal = true) + " " +
                app.qayyid.ui.formatMinor(50_000L),
            "reminder notification" to app.qayyid.data.Reminders.notificationBody(listOf("أبو أحمد"), personal = true),
            "statement" to statement(owed(), personal = true),
        )
        for ((surface, text) in surfaces) {
            for (word in listOf("المورد", "للمورد", "عند المورد", "العميل", "للعميل")) {
                assertFalse("$surface printed «$word» in the personal book: $text", text.contains(word))
            }
        }
        // Each surface draws the word it should, so the guard cannot pass by drawing nothing. The agreeing card row is bare
        // on purpose (its header states the direction, in both books), and the receipt's payment line is the neutral
        // «دفعة»: the personal book has no supplier to name and no direction to state in a payment's own label.
        val expected = linkedMapOf(
            "card row, other way" to app.qayyid.P.partyDebtor,
            "party list row" to app.qayyid.P.partyCreditor,
            "collection card held line" to app.qayyid.P.partyCreditor,
            "reminders card held line" to app.qayyid.P.partyCreditor,
            "receipt line" to app.qayyid.export.Unsigned.PAYMENT_COLUMN,
            "reminder notification" to app.qayyid.P.partyDebtor,
            "statement" to app.qayyid.P.partyCreditor,
        )
        for ((surface, word) in expected) {
            val text = surfaces.getValue(surface)
            assertTrue("$surface did not carry «$word»: $text", text.contains(word))
        }
        assertEquals("the agreeing card row is the figure alone", app.qayyid.ui.formatMinor(250_000L), surfaces.getValue("card row, agreeing"))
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
