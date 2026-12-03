package app.qayyid.data

import app.qayyid.export.StatementTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the PDF draws at the bottom of a statement.
 *
 * A PdfDocument cannot be read back, on a device or under Robolectric, so this asserts the two things that decide those
 * lines: the shared [StatementTotals] rule, and the PDF's own money formatter applied to it, which is exactly what
 * StatementPdf.render hands to its table. Both lines therefore carry the same separators and decimals as every other
 * figure in the document, and neither can carry a minus sign.
 */
class StatementPdfWalletTest {
    private val remaining = "الدين باقي عنده"

    @Test fun aCustomerHoldingMoneyDrawsWhatHeOwesAndWhatHeHoldsWithNoMinusSign() {
        // 1,000.00 debt, 1,500.00 paid into his wallet: net -500.00, wallet 500.00.
        val drawn = StatementTotals.bottom(remaining, -50_000, 50_000).map { it.label to StatementPdf.money(it.minor) }
        assertEquals(listOf(remaining to "0.00", "رصيد المحفظة عنده" to "500.00"), drawn)
        assertTrue("no line the customer reads carries a minus sign", drawn.none { it.second.startsWith("-") })
    }

    @Test fun theTwoLinesUseTheSameFormattingAsEveryOtherFigure() {
        // 12,345.67: grouped thousands and two decimals, the same shape the rows and the other totals use.
        val drawn = StatementTotals.bottom(remaining, -1_234_567, 1_234_567).map { it.label to StatementPdf.money(it.minor) }
        assertEquals(listOf(remaining to "0.00", "رصيد المحفظة عنده" to "12,345.67"), drawn)
    }

    @Test fun aCustomerWithNoWalletDrawsTheOneLineItAlwaysDid() {
        assertEquals(listOf(remaining to "12,345.67"), StatementTotals.bottom(remaining, 1_234_567, 0).map { it.label to StatementPdf.money(it.minor) })
    }
}
