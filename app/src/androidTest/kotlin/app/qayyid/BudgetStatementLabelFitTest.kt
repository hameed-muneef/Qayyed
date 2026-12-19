package app.qayyid

import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import app.qayyid.data.FOOT_LABEL_SIZE
import app.qayyid.data.FOOT_LABEL_W
import app.qayyid.data.StatementBranding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The statement's totals label has to fit the column it is drawn in.
 *
 * The footer prints the label in column 0 of the lines table, 94pt wide at 9.5, with two lines and an ellipsis at the end. A name that
 * needs a third line, or that ends in an ellipsis, is a name the merchant cannot read - and the label is the whole point of the change
 * that gave the foot its own figures. This measures the real font on a real device, the same way the page draws it, rather than arguing
 * from the character count: the label was 21 characters before 19 Dec 2026 and is 12 now.
 */
class BudgetStatementLabelFitTest {
    @Test fun theStatementsTotalsLabelFitsItsColumnWithoutBeingCut() {
        val label = S.budgetSummaryTotalLines
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = FOOT_LABEL_SIZE
            typeface = StatementBranding.bold ?: Typeface.DEFAULT_BOLD
        }
        val layout = StaticLayout.Builder.obtain(label, 0, label.length, paint, FOOT_LABEL_W)
            .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        assertTrue("the label needs " + layout.lineCount + " lines in a column that draws at most 2: " + label, layout.lineCount <= 2)
        val cut = (0 until layout.lineCount).sumOf { layout.getEllipsisCount(it) }
        assertEquals("the label is cut off in the statement's totals column: " + label, 0, cut)

        // The control: the same measurement on a string that cannot fit. Without it this case would pass on any label at all,
        // and a case that cannot fail proves nothing - which is what happened on 19 Dec 2026, when the old 21-character label
        // was measured and turned out to fit. A measurement that cannot see a cut label is not a measurement.
        val long = label + " " + label + " " + label + " " + label
        val control = StaticLayout.Builder.obtain(long, 0, long.length, paint, FOOT_LABEL_W)
            .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        val controlCut = (0 until control.lineCount).sumOf { control.getEllipsisCount(it) }
        assertTrue(
            "a label four times as long was not reported as cut, so this case cannot see a clipped label at all",
            control.lineCount > 2 || controlCut > 0,
        )
    }
}
