package app.qayyid.export

import kotlin.test.Test
import kotlin.test.assertNotEquals

/**
 * One figure, one name: the running balance a row carries and the figure still owed at the end are two different numbers, and they must
 * not share a word (owner's order, 19 Dec 2026, after one constant stood for five things at once - a column header, a closing figure, a
 * summary heading, a converted-summary column and something that was not even it).
 *
 * This fails the day the two roles are folded back into one constant, or a role word is borrowed for a figure. The header itself is
 * asserted where it is written: StatementCsvTest's header case carries the three names in their columns.
 */
class StatementColumnRolesTest {
    @Test fun theRunningBalanceAndTheRemainingFigureCarryDifferentNames() {
        assertNotEquals(
            "the per-row balance and the closing figure share a word again",
            Unsigned.ROW_BALANCE_COLUMN,
            Unsigned.REMAINING,
        )
        assertNotEquals("the per-row balance borrows the direction word's name", Unsigned.ROW_BALANCE_COLUMN, "رصيد")
        assertNotEquals("the closing figure borrows the direction word's name", Unsigned.REMAINING, "رصيد")
        assertNotEquals("the per-row balance borrows the debt column's name", Unsigned.ROW_BALANCE_COLUMN, Unsigned.DEBT_COLUMN)
        // The column header and the act are two words: the header says what happened to the money, a sentence names the entry type.
        assertNotEquals("the payment column and the sentence word are the same again", Unsigned.PAYMENT_COLUMN, Unsigned.PAYMENT_WORD)
        assertNotEquals("the sentence word borrows the debt column's name", Unsigned.PAYMENT_WORD, Unsigned.DEBT_COLUMN)
    }
}
