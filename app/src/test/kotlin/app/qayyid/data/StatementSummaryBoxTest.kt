package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The summary box is tall enough for the figure and the word line placed under it. */
class StatementSummaryBoxTest {
    @Test fun aFigureTallEnoughToPushTheWordLinePastTheOldMinimumGrowsTheBox() {
        // 22pt figure about 27 high, word line about 14 high: the line ends at 27 + 27 + 14 = 68, and the old minimum was 72
        // only because nothing measured the left side; with a taller figure the line ended past it.
        val h = StatementPdf.summaryBoxHeight(rightSideH = 60f, figureH = 40f, wordLineH = 14f)
        assertTrue("the word line's bottom ${27f + 40f + 14f} must be inside the box $h", 27f + 40f + 14f <= h)
    }

    @Test fun aShortContentKeepsTheMinimumAndTheRightSideStillCanDecide() {
        assertEquals(72f, StatementPdf.summaryBoxHeight(50f, 20f, 12f), 0f)
        assertEquals(90f, StatementPdf.summaryBoxHeight(90f, 20f, 12f), 0f)
    }
}
