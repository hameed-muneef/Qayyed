package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import app.qayyid.export.Unsigned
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

    /** The customer side of the personal book with money the shop is holding: 1,000 owed, 1,500 paid, so 500 is a wallet. */
    private val withWallet = listOf(
        LedgerEntryEntity("d1", "R-d1", "DEBT", "p1", Side.RECEIVABLE.name, "YER", 100_000L, 100_000L, "2026-12-01",
            null, null, 1L, null, null, "t", ""),
        LedgerEntryEntity("p1", "R-p1", "PAYMENT", "p1", Side.RECEIVABLE.name, "YER", 150_000L, -150_000L, "2026-12-02",
            null, null, 1L, null, null, "t", ""),
    )

    private fun snap(entries: List<LedgerEntryEntity>) = Snapshot(null, listOf("YER"), listOf(party), entries)

    private fun statement(entries: List<LedgerEntryEntity>, personal: Boolean): String =
        StatementExport.txt(snap(entries), "p1", Side.valueOf(entries.first().side), "YER", "2026-12-09", null, personal)!!
            .bytes.toString(Charsets.UTF_8)

    /** Every business word that names a supplier. A personal document may carry none of them. */
    private val supplierWords = listOf("المورد", "للمورد", "عند المورد", "عليّ للمورد")

    /**
     * Every business phrase that names a side, not only a party. These are the row labels and closing labels of the business
     * book, and they are the ones that leaked: the row labels were asked of the business vocabulary while the closing line
     * under them was asked of the personal one, so one personal statement described the same account two ways.
     */
    private val businessPhrases = listOf(
        "دين عنده", "دفع لي", "دين له عندي", "ما دفعته له",
        "باقي الدين عنده", "الدين باقي له عندي", "باقي رصيده", "رصيد المحفظة عنده",
    )

    /** The word and figure the held line draws for money the shop is holding, on both cards that show it. */
    private fun heldLine(minor: Long, personal: Boolean) = app.qayyid.ui.heldCreditText(minor, "YER", personal)

    @Test
    fun aPersonalStatementSaysTheDirectionInItsOwnPair() {
        val text = statement(owed(), personal = true)
        assertTrue("the closing line and the row both name the direction: $text", text.contains(app.qayyid.P.partyCreditor))
        for (word in supplierWords) assertFalse("a personal statement printed «$word»: $text", text.contains(word))
    }

    @Test
    fun theBusinessStatementKeepsTheSupplierWords() {
        val text = statement(owed(), personal = false)
        assertTrue("the row word is the supplier's: $text", text.contains(Unsigned.WE_OWE_SUPPLIER))
        assertTrue("the closing label is the supplier's: $text", text.contains(Unsigned.SUPPLIER_OWED_SUMMARY))
    }

    @Test
    fun theClosingWordAndLabelAreTheBooksOwn() {
        // What the page asks for the figure under the closing line and for the label beside it.
        assertEquals(app.qayyid.P.partyCreditor, StatementExport.balanceWord(Side.PAYABLE, 250_000L, personal = true))
        assertEquals(app.qayyid.P.partyCreditor, StatementExport.summaryLabel(Side.PAYABLE, 250_000L, personal = true))
        assertEquals(Unsigned.SUPPLIER_OWED, StatementExport.balanceWord(Side.PAYABLE, 250_000L, personal = false))
        assertEquals(Unsigned.SUPPLIER_OWED_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, 250_000L, personal = false))
        // A surplus the party holds: the debt stands on him.
        assertEquals(app.qayyid.P.partyDebtor, StatementExport.balanceWord(Side.PAYABLE, -20_000L, personal = true))
        // The receivable side mirrors it: what he owes is «عليه دين», what he holds is «له دين».
        assertEquals(app.qayyid.P.partyDebtor, StatementExport.balanceWord(Side.RECEIVABLE, 30_000L, personal = true))
        assertEquals(app.qayyid.P.partyCreditor, StatementExport.balanceWord(Side.RECEIVABLE, -30_000L, personal = true))
        // A settled personal balance says the owner's word for it, not a neutral business label.
        assertEquals(app.qayyid.P.settledAccount, StatementExport.summaryLabel(Side.PAYABLE, 0L, personal = true))
        assertEquals(app.qayyid.P.settledAccount, StatementExport.summaryLabel(Side.RECEIVABLE, 0L, personal = true))
    }

    /** The supplier's card and his statement read one vocabulary: the closing words ARE the card's headers, not copies. */
    @Test
    fun theSupplierStatementClosesInTheCardsWords() {
        assertEquals(app.qayyid.S.supplierDebtHeader, Unsigned.SUPPLIER_OWED)
        assertEquals(app.qayyid.S.supplierCreditHeader, Unsigned.SUPPLIER_CREDIT)
        assertEquals(app.qayyid.S.supplierDebtHeader, StatementExport.balanceWord(Side.PAYABLE, 250_000L, personal = false))
        assertEquals(app.qayyid.S.supplierCreditHeader, StatementExport.balanceWord(Side.PAYABLE, -20_000L, personal = false))
        // The summary labels are labels, not the closing word, and they stay exactly as they were.
        assertEquals(Unsigned.SUPPLIER_OWED_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, 250_000L, personal = false))
        assertEquals(Unsigned.SUPPLIER_CREDIT_SUMMARY, StatementExport.summaryLabel(Side.PAYABLE, -20_000L, personal = false))
    }

    @Test
    fun aSettledPersonalStatementNamesNoSupplier() {
        val text = statement(settled, personal = true)
        for (word in supplierWords) assertFalse("a settled personal statement printed «$word»: $text", text.contains(word))
    }

    /** The owner's word for a personal balance of exactly zero, on the statement and on the card that shows the same account. */
    @Test
    fun aSettledPersonalStatementSaysTheAccountIsSettled() {
        val text = statement(settled, personal = true)
        assertTrue("a settled personal statement does not say «الحساب مصفى»: $text", text.contains(app.qayyid.P.settledAccount))
    }

    @Test
    fun aSettledPersonalCardSaysTheAccountIsSettled() {
        assertEquals(app.qayyid.P.settledAccount, app.qayyid.ui.balanceCardHeader(customers = true, netMinor = 0L, personal = true))
        assertEquals(app.qayyid.P.settledAccount, app.qayyid.ui.balanceCardHeader(customers = false, netMinor = 0L, personal = true))
    }

    /** The zero rule is the personal book's only: the business card at zero reads exactly what it read before. */
    @Test
    fun theBusinessCardAtZeroReadsExactlyWhatItReadBefore() {
        assertEquals("باقي الدين عنده", app.qayyid.ui.balanceCardHeader(customers = true, netMinor = 0L, personal = false))
        assertEquals("دين للمورد", app.qayyid.ui.balanceCardHeader(customers = false, netMinor = 0L, personal = false))
        // And the business labels at zero are untouched too.
        assertEquals("باقي الدين عنده", StatementExport.summaryLabel(Side.RECEIVABLE, 0L, personal = false))
        assertEquals("باقي الرصيد", StatementExport.summaryLabel(Side.PAYABLE, 0L, personal = false))
    }

    /**
     * The guard: every path in the personal book that can put a word beside a figure, in one place, so the next caller who
     * forgets the book is caught here instead of on a phone. Each entry is a different function, not a different caller:
     * the collection card and the reminders card draw the held line through one function, so they are one entry and both
     * call sites are named (Screens.kt: collect_held_ and remind_held_).
     */
    @Test
    fun noPersonalSurfacePrintsABusinessWord() {
        val figure = app.qayyid.ui.formatMinor(50_000L, "YER")
        val surfaces = linkedMapOf(
            "card header, debtor" to app.qayyid.ui.balanceCardHeader(customers = true, netMinor = 250_000L, personal = true),
            "card header, creditor" to app.qayyid.ui.balanceCardHeader(customers = false, netMinor = 250_000L, personal = true),
            "card row, other way" to app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, personal = true, currency = "YER"),
            "card row, agreeing" to app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 250_000L, personal = true, currency = "YER"),
            "party list row" to app.qayyid.ui.balanceWords(Side.PAYABLE, 250_000L, personal = true),
            "held line (collection card, reminders card)" to heldLine(40_000L, personal = true),
            "receipt line, payment" to app.qayyid.ui.receiptTxWord("PAYMENT", customers = false, personal = true) + " " + figure,
            "receipt line, debt" to app.qayyid.ui.receiptTxWord("DEBT", customers = true, personal = true) + " " + figure,
            "reminder notification" to app.qayyid.data.Reminders.notificationBody(listOf("أبو أحمد"), personal = true),
            "statement" to statement(owed(), personal = true),
            "pdf closing word" to app.qayyid.data.StatementPdf.closingWordLine(Side.PAYABLE, 250_000L, "ريال يمني", StatementExport.words(true)),
            "pdf closing label" to app.qayyid.data.StatementPdf.closingLabelLine(Side.PAYABLE, 250_000L, StatementExport.words(true)),
            "statement holding money" to statement(withWallet, personal = true),
        )
        for ((surface, text) in surfaces) {
            for (word in listOf("المورد", "للمورد", "عند المورد", "العميل", "للعميل") + businessPhrases) {
                assertFalse("$surface printed «$word» in the personal book: $text", text.contains(word))
            }
        }
        // The row labels and the wallet line are the personal book's own, so the guard cannot pass by drawing nothing: a
        // statement that says «دين» and «دفعة» on its rows, «الحساب مصفى» at zero and «رصيد المحفظة» for money held.
        val holding = surfaces.getValue("statement holding money")
        assertTrue("the personal statement's rows lost their column words: $holding", holding.contains(Unsigned.DEBT_COLUMN) && holding.contains(Unsigned.PAYMENT_COLUMN))
        assertTrue("the personal statement lost «رصيد المحفظة»: $holding", holding.contains(app.qayyid.P.walletBalance))
        assertTrue("the settled personal balance lost «الحساب مصفى»: $holding", holding.contains(app.qayyid.P.settledAccount))
        // Each surface draws the word it should, so the guard cannot pass by drawing nothing. The agreeing card row is bare
        // on purpose (its header states the direction, in both books), and the receipt's payment line is the neutral
        // «دفعة»: the personal book has no supplier to name and no direction to state in a payment's own label.
        val expected = linkedMapOf(
            "card header, debtor" to app.qayyid.P.partyDebtor,
            "card header, creditor" to app.qayyid.P.partyCreditor,
            "card row, other way" to app.qayyid.P.partyDebtor,
            "party list row" to app.qayyid.P.partyCreditor,
            "held line (collection card, reminders card)" to app.qayyid.P.partyCreditor,
            // The receipt names the act, not the column header - the comment above this map says «دفعة» and the map now agrees.
            "receipt line, payment" to Unsigned.PAYMENT_WORD,
            "receipt line, debt" to app.qayyid.P.partyDebtor,
            "reminder notification" to app.qayyid.P.partyDebtor,
            "statement" to app.qayyid.P.partyCreditor,
            "pdf closing word" to app.qayyid.P.partyCreditor,
            "pdf closing label" to app.qayyid.P.partyCreditor,
        )
        for ((surface, word) in expected) {
            val text = surfaces.getValue(surface)
            assertTrue("$surface did not carry «$word»: $text", text.contains(word))
        }
        assertEquals("the agreeing card row is the figure alone", app.qayyid.ui.formatMinor(250_000L, "YER"), surfaces.getValue("card row, agreeing"))
    }

    /**
     * The other half of the guard, and the reason the held-line fault survived: the business side was never asserted, so a
     * business surface could print the personal pair, or a word that states the wrong direction, and no test failed. Every
     * business surface is pinned here with its literal words.
     */
    @Test
    fun theBusinessSurfacesSayTheBusinessWords() {
        fun fig(minor: Long) = app.qayyid.ui.formatMinor(minor, "YER")
        val expected = linkedMapOf(
            "card header, customer owed" to (app.qayyid.ui.balanceCardHeader(true, 250_000L, false) to "باقي الدين عنده"),
            "card header, customer credit" to (app.qayyid.ui.balanceCardHeader(true, -250_000L, false) to "باقي رصيده"),
            "card header, supplier owed" to (app.qayyid.ui.balanceCardHeader(false, 250_000L, false) to "دين للمورد"),
            "card header, supplier credit" to (app.qayyid.ui.balanceCardHeader(false, -250_000L, false) to "رصيد المورد"),
            "card row, customer surplus under debt header" to (app.qayyid.ui.rowUnderHeaderText(true, true, Side.RECEIVABLE, -20_000L, "YER") to ("رصيد زائد " + fig(20_000L))),
            "card row, customer debt under credit header" to (app.qayyid.ui.rowUnderHeaderText(true, false, Side.RECEIVABLE, 20_000L, "YER") to ("دين على العميل " + fig(20_000L))),
            "card row, supplier surplus under debt header" to (app.qayyid.ui.rowUnderHeaderText(false, true, Side.PAYABLE, -20_000L, "YER") to ("رصيد زائد " + fig(20_000L))),
            // The owner's pair for a supplier row that stands against its header, given in this shape on 10 Dec.
            "card row, supplier debt under credit header" to (app.qayyid.ui.rowUnderHeaderText(false, false, Side.PAYABLE, 20_000L, "YER") to ("دين على المورد " + fig(20_000L))),
            "party list row, customer owed" to (app.qayyid.ui.balanceWords(Side.RECEIVABLE, 250_000L) to "دين عنده"),
            "party list row, customer credit" to (app.qayyid.ui.balanceWords(Side.RECEIVABLE, -250_000L) to "رصيد"),
            "party list row, supplier owed" to (app.qayyid.ui.balanceWords(Side.PAYABLE, 250_000L) to "دين للمورد"),
            "party list row, supplier credit" to (app.qayyid.ui.balanceWords(Side.PAYABLE, -250_000L) to "دين على المورد"),
            // Money the shop holds for a party is a balance, not a debt: it read «دين عنده» until the owner approved this.
            "held line (collection card, reminders card)" to (heldLine(40_000L, personal = false) to ("رصيد " + fig(40_000L))),
            "receipt line, customer debt" to (app.qayyid.ui.receiptTxWord("DEBT", true, false) to "دين عنده"),
            "receipt line, supplier debt" to (app.qayyid.ui.receiptTxWord("DEBT", false, false) to "دين له عندي"),
            "receipt line, customer payment" to (app.qayyid.ui.receiptTxWord("PAYMENT", true, false) to "دفعة"),
            "receipt line, supplier payment" to (app.qayyid.ui.receiptTxWord("PAYMENT", false, false) to "دفعة للمورد"),
            "reminder notification" to (app.qayyid.data.Reminders.notificationBody(listOf("سالم"), personal = false) to "باقي الدين عنده: سالم"),
            "pdf closing word" to (app.qayyid.data.StatementPdf.closingWordLine(Side.PAYABLE, 250_000L, "ريال يمني", Unsigned) to "دين للمورد · ريال يمني"),
            "pdf closing label" to (app.qayyid.data.StatementPdf.closingLabelLine(Side.PAYABLE, 250_000L, Unsigned) to "باقي عليّ للمورد"),
        )
        for ((surface, pair) in expected) {
            val (actual, want) = pair
            assertEquals("$surface drew the wrong business words", want, actual)
        }
        val text = statement(owed(), personal = false)
        assertTrue("the business statement lost its row word: $text", text.contains("دين للمورد"))
        assertTrue("the business statement lost its closing label: $text", text.contains("باقي عليّ للمورد"))
    }

    @Test
    fun aPersonalCardRowUnderItsHeaderUsesThePair() {
        // The card's header states the direction, so a row that agrees with it is bare; a row that stands the other way
        // says so, and in the personal book it says so in its own pair rather than in a phrase about a supplier.
        assertEquals(app.qayyid.P.partyDebtor + " " + app.qayyid.ui.formatMinor(20_000L, "YER"),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, personal = true, currency = "YER"))
        assertEquals(app.qayyid.P.partyCreditor + " " + app.qayyid.ui.formatMinor(20_000L, "YER"),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = false, side = Side.PAYABLE, minor = 20_000L, personal = true, currency = "YER"))
        assertEquals(app.qayyid.ui.formatMinor(250_000L, "YER"),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 250_000L, personal = true, currency = "YER"))
        // The business book's rows are unchanged.
        assertEquals(Unsigned.ROW_EXCESS + " " + app.qayyid.ui.formatMinor(20_000L, "YER"),
            app.qayyid.ui.rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, currency = "YER"))
    }
    /** The saved receipt prints the act («دفعة»); the column header is a different job and takes the different word. */
    @Test fun aReceiptNamesTheActWhileTheColumnHeaderNamesWhatHappenedToTheMoney() {
        assertEquals("دفعة", app.qayyid.ui.receiptTxWord("PAYMENT", customers = true, personal = false))
        assertEquals("دفعة", app.qayyid.ui.receiptTxWord("PAYMENT", customers = true, personal = true))
        assertEquals(app.qayyid.export.Unsigned.SUPPLIER_PAYMENT_ROW, app.qayyid.ui.receiptTxWord("PAYMENT", customers = false, personal = false))
    }

    /** A movement line is a sentence, so it names the act («دفعة»), not the column header («ما تم دفعه»). */
    @Test fun aMovementLineNamesTheActAndNotTheColumnHeader() {
        val line = app.qayyid.data.StatementExport.moveText(-70_000L, "YER")
        assertTrue("a payment line does not name the act: $line", line.contains(app.qayyid.export.Unsigned.PAYMENT_WORD))
        assertFalse("a payment line borrows the column header: $line", line.contains(app.qayyid.export.Unsigned.PAYMENT_COLUMN))
        val cancelled = app.qayyid.data.StatementExport.moveText(-70_000L, "YER", cancel = true)
        assertTrue("a cancellation line lost its own word: $cancelled", cancelled.contains(app.qayyid.export.Unsigned.CANCEL_COLUMN))
    }

}
