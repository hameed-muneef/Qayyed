package app.qayyid.data

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The period line a custom-period report carries. Two files built for two different ranges used to read the same on the
 * cover («فترة مخصصة» and nothing else), so nothing in the file said which days it held.
 */
class CashbookExportCustomLabelTest {
    @Test fun aCustomRangeCarriesBothOfItsDays() {
        val label = CashbookExport.customPeriodLabel(S.cashPeriodCustom, "2026-12-01", "2026-12-14")
        assertEquals("فترة مخصصة · من 1/12/2026 إلى 14/12/2026", label)
    }

    @Test fun anOpenStartSaysOnlyItsEnd() {
        val label = CashbookExport.customPeriodLabel(S.cashPeriodCustom, null, "2026-12-14")
        assertTrue(label.startsWith(S.cashPeriodCustom))
        assertTrue(label.contains("14/12/2026"))
        assertFalse("nothing to name as a start", label.contains(S.periodFrom))
    }

    @Test fun anOpenEndSaysOnlyItsStart() {
        val label = CashbookExport.customPeriodLabel(S.cashPeriodCustom, "2026-12-01", null)
        assertTrue(label.startsWith(S.cashPeriodCustom))
        assertTrue(label.contains("1/12/2026"))
        assertFalse("nothing to name as an end", label.contains(S.periodTo))
    }

    @Test fun aBlankDateIsTheSameAsNoDate() {
        assertEquals(
            CashbookExport.customPeriodLabel(S.cashPeriodCustom, null, null),
            CashbookExport.customPeriodLabel(S.cashPeriodCustom, "", "  "),
        )
    }

    @Test fun aRangeWithNoDaysIsThePlainWord() {
        assertEquals(S.cashPeriodCustom, CashbookExport.customPeriodLabel(S.cashPeriodCustom, null, null))
    }
}
