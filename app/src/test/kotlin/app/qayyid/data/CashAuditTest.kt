package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The audit row a manual cash movement leaves: the fields that say what it was, in a shape the log can print, and never a broken
 * JSON line whatever the merchant typed in the note.
 */
class CashAuditTest {
    private fun entry(kind: CashKind = CashKind.EXPENSE, note: String? = "بنزين") = CashEntry(
        id = "c1", kind = kind, category = "نقل ومواصلات", currency = "YER", amountMinor = 4_500L,
        dateIso = "2026-12-10", note = note,
    )

    @Test fun theBeforeImageNamesTheDayTheKindAndTheAmount() {
        val json = CashAudit.before(entry())
        assertTrue(json, json.contains("\"date\":\"2026-12-10\""))
        assertTrue(json, json.contains("\"kind\":\"expense\""))
        assertTrue(json, json.contains("\"category\":\"نقل ومواصلات\""))
        assertTrue(json, json.contains("\"amount_minor\":\"4500\""))
        assertTrue(json, json.contains("\"currency\":\"YER\""))
        assertTrue(json, json.contains("\"note\":\"بنزين\""))
        assertTrue("an income says so", CashAudit.before(entry(CashKind.INCOME)).contains("\"kind\":\"income\""))
    }

    @Test fun aNoteCannotBreakTheLine() {
        val json = CashAudit.before(entry(note = "say \"hi\" \\ and\nnew line"))
        // Six keys and six values, two quotes each, plus the two quotes escaped inside the note: 26 in all. The line still parses
        // as one object because every one of those two is preceded by a backslash.
        assertEquals(26, json.count { it == '"' })
        assertEquals("only the note's own two quotes are escaped", 2, json.windowed(2).count { it == "\\\"" })
        assertTrue("the newline is escaped, not raw", !json.contains("\n"))
        assertTrue(json, json.contains("\\\"hi\\\""))
        assertTrue("an absent note is an empty string, never null", CashAudit.before(entry(note = null)).contains("\"note\":\"\""))
    }
}
