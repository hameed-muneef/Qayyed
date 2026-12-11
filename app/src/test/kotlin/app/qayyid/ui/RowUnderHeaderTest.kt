package app.qayyid.ui

import app.qayyid.S
import app.qayyid.domain.Side
import app.qayyid.export.Unsigned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The rows under the balance card's header, and the header that now carries the direction.
 *
 * The owner's instruction: a row under a header that already says the direction is the amount and its currency, nothing
 * else. So the shapes that matter are a row that agrees with the header (bare), a row that stands the other way (it keeps
 * its word, or a credit would read as a debt), and a card whose currencies all stand the same way (every row bare). The
 * mixed shape is the one no emulator case reaches: every case in the suite has a single direction, so this file is where
 * that path is held.
 */
class RowUnderHeaderTest {

    private fun figure(minor: Long) = formatMinor(minor, "YER")

    @Test fun aRowThatAgreesWithTheHeaderIsBare() {
        // A debt card: the header says «باقي الدين عنده», so the row says only 1,250.
        assertEquals(figure(125_000L), rowUnderHeaderText(customers = true, headerOwed = true, side = Side.RECEIVABLE, minor = 125_000L, currency = "YER"))
        // A credit card: the header says «باقي رصيده», so the row says only 250 and carries no «رصيد» of its own.
        assertEquals(figure(25_000L), rowUnderHeaderText(customers = true, headerOwed = false, side = Side.RECEIVABLE, minor = -25_000L, currency = "YER"))
    }

    @Test fun aRowThatStandsTheOtherWaySaysSo() {
        // A customer who owes in one currency and holds a credit in another: the header names the debt, so the credit row
        // says so itself in the owner's phrase, or 200 under «باقي الدين عنده» reads as 200 owed.
        assertEquals(Unsigned.ROW_EXCESS + " " + figure(20_000L),
            rowUnderHeaderText(customers = true, headerOwed = true, side = Side.RECEIVABLE, minor = -20_000L, currency = "YER"))
        // The same card the other way round: the header names the credit, so the owed row says the debt stands on him.
        assertEquals(Unsigned.ROW_DEBT_ON_CUSTOMER + " " + figure(30_000L),
            rowUnderHeaderText(customers = true, headerOwed = false, side = Side.RECEIVABLE, minor = 30_000L, currency = "YER"))
    }

    @Test fun aSingleDirectionCardIsBareOnEveryRow() {
        val rows = listOf(125_000L, 300L, 5L).map { rowUnderHeaderText(customers = true, headerOwed = true, side = Side.RECEIVABLE, minor = it, currency = "YER") }
        assertEquals(listOf(figure(125_000L), figure(300L), figure(5L)), rows)
        rows.forEach { assertFalse("a bare row carries no direction word: " + it, it.contains(Unsigned.ROW_OWED)) }
        rows.forEach { assertFalse("a bare row carries no credit word: " + it, it.contains(Unsigned.ROW_CREDIT)) }
    }

    @Test fun aSupplierRowIsBareUnderItsHeader() {
        // A supplier's card is the customer's card: the header carries the direction, the rows are figures. «عليك» and «لك»
        // are gone from it (the owner's rule, 10 Dec), and a row that stands the other way uses his two phrases.
        assertEquals(figure(125_000L),
            rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 125_000L, currency = "YER"))
        assertEquals(Unsigned.ROW_EXCESS + " " + figure(20_000L),
            rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, currency = "YER"))
        assertEquals(Unsigned.SUPPLIER_OWES_US + " " + figure(125_000L),
            rowUnderHeaderText(customers = false, headerOwed = false, side = Side.PAYABLE, minor = 125_000L, currency = "YER"))
        assertEquals(figure(20_000L),
            rowUnderHeaderText(customers = false, headerOwed = false, side = Side.PAYABLE, minor = -20_000L, currency = "YER"))
    }

    @Test fun aZeroRowIsBareUnderEitherHeader() {
        // One state, one rendering: a second currency at exactly zero. rowWord is null at zero, so the row used to draw the figure
        // with the space its missing word left behind under a credit header (" 0.00") and bare under a debt one. The owner has not
        // decided what a zero should SAY yet, so this pins only what is decided: whatever the header, a zero row is the figure.
        val underDebt = rowUnderHeaderText(customers = true, headerOwed = true, side = Side.RECEIVABLE, minor = 0L, currency = "YER")
        val underCredit = rowUnderHeaderText(customers = true, headerOwed = false, side = Side.RECEIVABLE, minor = 0L, currency = "YER")
        assertEquals(figure(0L), underDebt)
        assertEquals(figure(0L), underCredit)
        assertEquals(underDebt, underCredit)
        // A supplier's zero, which keeps its word on every other row, carries none here and no stray space either.
        assertEquals(figure(0L), rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 0L, currency = "YER"))
        assertEquals(figure(0L), rowUnderHeaderText(customers = false, headerOwed = false, side = Side.PAYABLE, minor = 0L, currency = "YER"))
    }

    @Test fun aZeroRowInTheOneCurrencyListCarriesNoWordAndNoStraySpace() {
        // The one-currency list row when a party's currencies cancel to exactly zero: the word is empty, so the row is the figure
        // alone. It used to be " 0" - the space a missing word left behind - while the same zero on the balance card was "0".
        val zero = rowWithWord(balanceWords(Side.RECEIVABLE, 0L), formatMinor(0L, "YER"))
        assertEquals(formatMinor(0L, "YER"), zero)
        assertFalse("a zero row must not start with the space a missing word left behind: \"" + zero + "\"", zero.startsWith(" "))
        // A non-zero row is unchanged: the word, then the figure.
        assertEquals("دين عنده " + formatMinor(125_000L, "YER"), rowWithWord(balanceWords(Side.RECEIVABLE, 125_000L), formatMinor(125_000L, "YER")))
    }

    @Test fun theRowWordsAreTheOwnersOwnWords() {
        // The words are pinned as literals here, not through the constants the code reads. Every other case in this file builds its
        // expectation from Unsigned.ROW_OWED and ROW_CREDIT, so a constant that changed to the wrong word would pass them all; this
        // case is the one that would fail. The strings are the ones already in the tree, exactly as they are.
        assertEquals("دين على العميل " + figure(125_000L),
            rowUnderHeaderText(customers = true, headerOwed = false, side = Side.RECEIVABLE, minor = 125_000L, currency = "YER"))
        assertEquals("رصيد زائد " + figure(20_000L),
            rowUnderHeaderText(customers = true, headerOwed = true, side = Side.RECEIVABLE, minor = -20_000L, currency = "YER"))
        // The supplier's rows: a bare figure under its own header, and the owner's two phrases where a row stands the other way.
        // These are pinned as literals too, so a constant that changed to the wrong word fails here.
        assertEquals(figure(125_000L),
            rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = 125_000L, currency = "YER"))
        assertEquals("رصيد زائد " + figure(20_000L),
            rowUnderHeaderText(customers = false, headerOwed = true, side = Side.PAYABLE, minor = -20_000L, currency = "YER"))
        assertEquals("دين على المورد " + figure(125_000L),
            rowUnderHeaderText(customers = false, headerOwed = false, side = Side.PAYABLE, minor = 125_000L, currency = "YER"))
        // and the header's own words, as literals: the customer's two, and the supplier's matched pair.
        assertEquals("باقي الدين عنده", S.remainingWord(true, 125_000L))
        assertEquals("باقي رصيده", S.remainingWord(true, -20_000L))
        assertEquals("دين للمورد", S.remainingWord(false, 125_000L))
        assertEquals("رصيد المورد", S.remainingWord(false, -20_000L))
    }

    @Test fun theHeaderStatesTheDirection() {
        assertEquals("باقي الدين عنده", S.remainingWord(true, 75_000L))
        assertEquals(S.remainingCustomerCredit, S.remainingWord(true, -25_000L))
        assertEquals("باقي رصيده", S.remainingCustomerCredit)
        // A supplier's header flips with the sign too, and the two are a matched pair.
        assertEquals("دين للمورد", S.remainingWord(false, 75_000L))
        assertEquals("رصيد المورد", S.remainingWord(false, -25_000L))
        assertNotEquals(S.remainingWord(false, 75_000L), S.remainingWord(false, -25_000L))
    }
}
