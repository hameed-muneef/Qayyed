package app.qayyid.export

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A figure stays a number in the one-currency CSV, and a text cell still cannot be read as a formula.
 *
 * The injection guard prefixes an apostrophe to any cell starting with a minus. That is right for text and wrong for a
 * figure: a party in credit exported a balance of "'-1000.00", text a spreadsheet will not add up. Only a plain number
 * skips the guard, and a plain number cannot be a formula.
 */
class ConvertedCsvNumberCellTest {
    @Test
    fun aNegativeFigureIsWrittenAsANumber() {
        assertEquals("-1000.00", StatementConverted.guardedOrNumber("-1000.00"))
        assertEquals("-5", StatementConverted.guardedOrNumber("-5"))
        assertEquals("1250.50", StatementConverted.guardedOrNumber("1250.50"))
    }

    @Test
    fun aTextCellThatLooksLikeAFormulaIsStillGuarded() {
        assertEquals("'=1+1", StatementConverted.guardedOrNumber("=1+1"))
        assertEquals("'-1+1", StatementConverted.guardedOrNumber("-1+1"))
        assertEquals("'+SUM(A1)", StatementConverted.guardedOrNumber("+SUM(A1)"))
        assertEquals("'-", StatementConverted.guardedOrNumber("-"))
        // A date or a reference is text and passes through unchanged when it starts with neither.
        assertEquals("R-1", StatementConverted.guardedOrNumber("R-1"))
    }
}
