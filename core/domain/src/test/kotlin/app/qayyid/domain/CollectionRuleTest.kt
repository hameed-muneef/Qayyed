package app.qayyid.domain

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** One rule for "this debt is late", so the scheduled engine and the manual tile cannot disagree about the same debt. */
class CollectionRuleTest {
    private val today = LocalDate.parse("2026-12-14")

    @Test fun aDueDateDecidesWhenTheDebtHasOne() {
        assertTrue(CollectionRule.isLate("2026-12-01", "2026-12-13", today, 30), "due yesterday is late today")
        assertFalse(CollectionRule.isLate("2026-12-01", "2026-12-14", today, 30), "due today is not late until tomorrow")
        assertFalse(CollectionRule.isLate("2026-11-01", "2027-01-31", today, 30), "old but not due is not late")
    }

    @Test fun ageDecidesWhenThereIsNoDueDate() {
        assertTrue(CollectionRule.isLate("2026-11-01", null, today, 30))
        assertFalse(CollectionRule.isLate("2026-12-01", null, today, 30))
        assertFalse(CollectionRule.isLate("2026-11-14", null, today, 30), "exactly the threshold is not past it")
    }

    @Test fun theFirstLateDayIsTheDayAfterTheDueDateOrTheDayTheAgePasses() {
        assertEquals(LocalDate.parse("2026-12-11"), CollectionRule.firstLateDay("2026-12-01", "2026-12-10", 30))
        assertEquals(LocalDate.parse("2026-12-02"), CollectionRule.firstLateDay("2026-11-01", null, 30))
    }

    @Test fun aDateThatIsNotADateClaimsNothing() {
        assertFalse(CollectionRule.isLate("not-a-date", null, today, 30))
        assertTrue(CollectionRule.isLate("2026-11-01", "not-a-date", today, 30), "an unparseable due date is no due date, so the age decides")
    }
}
