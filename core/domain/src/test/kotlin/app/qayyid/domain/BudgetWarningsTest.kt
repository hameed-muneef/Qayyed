package app.qayyid.domain

import app.qayyid.domain.BudgetWarnings.Level
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The 80% and passed warnings, to the owner's decision of 16 Dec: warn at 80 and again when passed, never block, once per line per
 * period, and a line that jumps straight past 100 hears about the passing rather than about the 80 it skipped.
 */
class BudgetWarningsTest {
    private val december = Budgets.monthOf("2026-12-15")

    private fun due(spent: Long, budgeted: Long = 100_000L, warned: Level? = null, period: Budgets.Period = december) =
        BudgetWarnings.due("b1", "طعام", period, spent, budgeted, warned)

    @Test fun belowEightyThereIsNothingToSay() {
        assertNull(due(79_999))
        assertEquals(Level.NONE, BudgetWarnings.levelOf(79_999, 100_000))
    }

    @Test fun exactlyEightyIsAtTheThresholdAndWarnsOnce() {
        assertEquals(Level.EIGHTY, BudgetWarnings.levelOf(80_000, 100_000))
        assertEquals(Level.EIGHTY, due(80_000))
    }

    @Test fun aSecondEntryAtEightyTwoDoesNotWarnAgain() {
        assertNull(due(82_000, warned = Level.EIGHTY))
        // And a third, and a fourth: the memory is what stops the nagging.
        assertNull(due(95_000, warned = Level.EIGHTY))
    }

    @Test fun passingWarnsOnceEvenWhenEightyWasNeverSent() {
        assertEquals(Level.PASSED, due(120_000, warned = null))
    }

    @Test fun aLineAlreadyPassedDoesNotWarnOnEveryLaterEntry() {
        assertNull(due(150_000, warned = Level.PASSED))
        assertNull(due(400_000, warned = Level.PASSED))
    }

    @Test fun passingAfterEightyWarnsAgainAtThePassedLevel() {
        assertEquals(Level.PASSED, due(101_000, warned = Level.EIGHTY))
    }

    @Test fun aNewPeriodStartsClean() {
        val january = Budgets.monthOf("2027-01-10")
        // The memory is keyed by the period, so what was said in December cannot silence January.
        assertEquals(Level.EIGHTY, due(80_000, warned = null, period = january))
        val decKey = BudgetWarnings.key("b1", "طعام", december)
        val janKey = BudgetWarnings.key("b1", "طعام", january)
        assertEquals(false, decKey == janKey)
    }

    @Test fun aLineBudgetedAtNothingWithSpendingIsPassedNotADivisionByZero() {
        assertEquals(Level.PASSED, BudgetWarnings.levelOf(5_000, 0))
        assertEquals(Level.NONE, BudgetWarnings.levelOf(0, 0))
    }

    @Test fun theMemorySurvivesARestartAsOneString() {
        val memory = mapOf(BudgetWarnings.key("b1", "طعام", december) to Level.PASSED, BudgetWarnings.key("b2", "إيجار", december) to Level.EIGHTY)
        val text = BudgetWarnings.encode(memory)
        assertEquals(memory, BudgetWarnings.decode(text))
        // Nothing said is an empty memory, not a broken one.
        assertEquals(emptyMap(), BudgetWarnings.decode(""))
        // A line this build cannot read is skipped rather than taking the rest with it.
        assertEquals(1, BudgetWarnings.decode("a=NOT_A_LEVEL;b=EIGHTY").size)
    }

    @Test fun aKeyCarriesThePeriodSoTwoMonthsCannotShareOneWarning() {
        val k = BudgetWarnings.key("b1", "طعام", december)
        assertEquals(true, k.contains("2026-12-01"))
        assertEquals(true, k.contains("2026-12-31"))
        assertEquals(true, k.contains("طعام"))
    }

    /**
     * S7, 22 Dec 2026: one warning per line per level per crossing, not one per period. A cancellation that takes a line back under
     * its budget re-arms it, and the next crossing is said again.
     */
    @Test fun aLineThatFallsBackUnderAndCrossesAgainIsToldAgain() {
        // First crossing: 80 is said once, and nothing more while it stays there.
        assertEquals(Level.EIGHTY, due(80_000))
        assertNull(due(85_000, warned = Level.EIGHTY))
        // A cancellation takes it back under: nothing to say, and what is remembered is nothing, which is what re-arms it.
        assertNull(due(70_000, warned = Level.EIGHTY))
        assertNull(BudgetWarnings.remembered(BudgetWarnings.levelOf(70_000, 100_000)))
        // Crossing again is said again.
        assertEquals(Level.EIGHTY, due(81_000))
    }

    @Test fun passingAgainAfterFallingBackIsSaidAgain() {
        assertEquals(Level.PASSED, due(110_000, warned = Level.EIGHTY))
        assertNull(due(120_000, warned = Level.PASSED))
        assertNull(due(50_000, warned = Level.PASSED))
        assertEquals(Level.PASSED, due(100_000, warned = BudgetWarnings.remembered(Level.NONE)))
    }

    /**
     * A renamed category takes its warning memory with it. Without this the key is fresh after the rename, the same crossing is
     * announced a second time, and a merchant who renamed a category to tidy his book is told about the same overspend twice
     * (main's sweep, 22 Dec 2026).
     */
    @Test fun aRenameMovesTheMemoryAndAnnouncesNothingTwice() {
        val period = Budgets.Period("2026-12-01", "2026-12-31")
        val before = mapOf(BudgetWarnings.key("b1", "بضاعة", period) to BudgetWarnings.Level.PASSED)
        val after = BudgetWarnings.renamed(before, "بضاعة", "بضاعة جديدة")
        // The entry moved: the old key is gone, the new one carries the level that was already said.
        assertNull(after[BudgetWarnings.key("b1", "بضاعة", period)])
        assertEquals(BudgetWarnings.Level.PASSED, after[BudgetWarnings.key("b1", "بضاعة جديدة", period)])
        // And the next look at the same figures says nothing, because the crossing is already remembered under the new name.
        assertNull(
            BudgetWarnings.due(
                "b1", "بضاعة جديدة", period, spentMinor = 120_000L, budgetedMinor = 100_000L,
                alreadyWarned = after[BudgetWarnings.key("b1", "بضاعة جديدة", period)],
            ),
        )
        // Every other line's memory is untouched, and a rename to the same name changes nothing at all.
        val both = before + (BudgetWarnings.key("b1", "إيجار", period) to BudgetWarnings.Level.EIGHTY)
        val moved = BudgetWarnings.renamed(both, "بضاعة", "بضاعة جديدة")
        assertEquals(BudgetWarnings.Level.EIGHTY, moved[BudgetWarnings.key("b1", "إيجار", period)])
        assertEquals(both, BudgetWarnings.renamed(both, "بضاعة", "بضاعة"))
        // Two lines folded into one name: the further-along level wins, because a repeat is the fault being fixed.
        val folded = mapOf(
            BudgetWarnings.key("b1", "أ", period) to BudgetWarnings.Level.EIGHTY,
            BudgetWarnings.key("b1", "ب", period) to BudgetWarnings.Level.PASSED,
        )
        val one = BudgetWarnings.renamed(BudgetWarnings.renamed(folded, "أ", "ج"), "ب", "ج")
        assertEquals(1, one.size)
        assertEquals(BudgetWarnings.Level.PASSED, one[BudgetWarnings.key("b1", "ج", period)])
    }
}
