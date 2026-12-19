package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * A restore refuses a budgets record it cannot read faithfully, rather than writing a coerced one.
 *
 * This is the other door onto the same loss the file decoder guards: the record comes from a backup instead of the file, and a missing,
 * non-numeric or negative amount used to arrive as 0 - a number he never set - while a record with no id or no currency restored a
 * budget the screen could not open, edit or delete. Refusing leaves the old budgets file in place and the restore reports why
 * (audit, 19 Dec 2026).
 *
 * No Robolectric here: the record is plain maps, so this is the one budget case that needs nothing from Android.
 */
class BudgetStoreRestoreRecordTest {
    private fun record(
        id: String = "a",
        currency: String = "YER",
        amount: Any? = 1000,
        includeAmount: Boolean = true,
        category: String = "إيجار",
    ): Map<String, Any?> {
        val line = buildMap<String, Any?> {
            put("category", category)
            if (includeAmount) put("budgeted_minor", amount)
        }
        return mapOf(
            "id" to id, "name" to "n" + id, "currency" to currency,
            "start" to "2026-12-01", "end" to "2026-12-31", "lines" to listOf(line),
        )
    }

    private fun payload(vararg rows: Map<String, Any?>) = mapOf("version" to 1, "budgets" to rows.toList())

    @Test fun aRecordThatReadsWholeRestores() {
        val out = runCatching { BudgetStore.fromMap(payload(record())) }.getOrNull()
        assertNotNull("a record that reads whole was refused", out)
        assertEquals("the restored budget does not carry the amount it was given", 1000L, out?.first()?.lines?.first()?.budgetedMinor)
    }

    @Test fun anAmountThatIsNotANumberIsRefused() {
        val out = runCatching { BudgetStore.fromMap(payload(record(amount = "abc"))) }.getOrNull()
        assertEquals("a restore accepted an amount that is not a number, and wrote zero where the backup held something else", null, out)
    }

    @Test fun aMissingAmountIsRefused() {
        val out = runCatching { BudgetStore.fromMap(payload(record(includeAmount = false))) }.getOrNull()
        assertEquals("a restore accepted a line with no amount, and wrote zero", null, out)
    }

    @Test fun aNegativeAmountIsRefused() {
        val out = runCatching { BudgetStore.fromMap(payload(record(amount = -500))) }.getOrNull()
        assertEquals("a restore accepted a negative amount and clamped it to zero", null, out)
    }

    @Test fun anEmptyIdOrCurrencyIsRefused() {
        assertEquals("a restore accepted a budget with no id", null, runCatching { BudgetStore.fromMap(payload(record(id = "  "))) }.getOrNull())
        assertEquals("a restore accepted a budget with no currency", null, runCatching { BudgetStore.fromMap(payload(record(currency = ""))) }.getOrNull())
    }
}
