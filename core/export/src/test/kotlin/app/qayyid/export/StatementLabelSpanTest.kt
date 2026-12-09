package app.qayyid.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A total row prints one label and one figure. The label may take the empty cells beside it so it stays on one line
 * instead of breaking inside a narrow text column, and the span must stop at the cell that holds the figure: a merge
 * that took that cell would move the total out from under its column header, which is a wrong statement, not a layout
 * blemish.
 *
 * The cells are in the printed order of table two: date | reference | label | payment | debt | balance | word | إلغاء.
 */
class StatementLabelSpanTest {
    private fun row(vararg cells: String): Array<String> = arrayOf(*cells)

    @Test fun theDebtsTotalSpreadsUpToTheDebtCell() {
        val cells = row("", "", "إجمالي دين عنده", "", "6,172,839,462,615", "", "", "")
        val span = StatementConverted.labelSpan(cells, 2)
        assertEquals(0..3, span, "the label takes the date, reference and payment cells, and stops before the figure")
        assertTrue(4 !in span, "the span must never cover the cell that holds the total")
    }

    @Test fun thePaymentsTotalStopsAtThePaymentCellBesideIt() {
        val cells = row("", "", "إجمالي دفع لي", "0", "", "", "", "")
        assertEquals(0..2, StatementConverted.labelSpan(cells, 2), "the figure sits in the next cell, so the label stops there")
    }

    @Test fun theBalanceTotalSpreadsUpToTheBalanceCell() {
        val cells = row("", "", "باقي الدين عنده", "", "", "6,172,839,462,615", "", "")
        val span = StatementConverted.labelSpan(cells, 2)
        assertEquals(0..4, span)
        assertTrue(5 !in span, "the balance column keeps its own cell")
    }

    @Test fun aCancellationTotalKeepsItsWordCell() {
        val cells = row("", "", "إلغاء دين", "", "", "700", Unsigned.ROW_OWED, "")
        assertEquals(0..4, StatementConverted.labelSpan(cells, 2), "the word cell is not empty, so the span stops before it")
    }

    @Test fun theSpanNeverCoversACellThatHoldsSomething() {
        val cells = row("6/12/2026", "D-000003", "دين عنده", "", "12,000", "12,000", Unsigned.ROW_OWED, "")
        val span = StatementConverted.labelSpan(cells, 2)
        assertEquals(2..3, span, "only the empty payment cell, never the date, the reference or a figure")
        for (i in span) assertTrue(i == 2 || cells[i].isEmpty(), "cell $i is not empty and must not be inside the span")
    }
}
