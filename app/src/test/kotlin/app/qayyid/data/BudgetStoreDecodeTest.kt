package app.qayyid.data

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The decoder refuses a payload it cannot read whole, rather than handing back the part it could read.
 *
 * A shorter list or a zeroed amount is the dangerous outcome: the next save writes it back and the records he had are gone, and a budget
 * whose amount became zero looks like real data (audit, 19 Dec 2026). Both cases below would pass on the old decoder, which dropped the
 * record and turned the unparseable amount into 0.
 *
 * Robolectric is here for org.json and nothing else, the same reason BudgetStoreRoundTripTest gives: the decoder is built on Android's
 * JSON classes and the JVM stubs throw "Stub!" before they look at a payload. Without it the two refusals passed for the wrong reason -
 * the stub threw - and the case that proves the decoder still reads a good file was the one that failed (run 50516874325, step
 * "App unit tests (JVM)": aFileThatReadsWholeStillReads, "a file whose records all read was refused").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetStoreDecodeTest {
    private fun payload(vararg records: String) = "{\"version\":1,\"budgets\":[" + records.joinToString(",") + "]}"

    private fun record(id: String, start: String = "2026-12-01", end: String = "2026-12-31", lineAmount: String = "1000") =
        "{\"id\":\"" + id + "\",\"name\":\"n" + id + "\",\"currency\":\"YER\",\"start\":\"" + start + "\",\"end\":\"" + end +
            "\",\"lines\":[{\"category\":\"إيجار\",\"budgeted_minor\":" + lineAmount + "}]}"

    @Test fun aRecordThatDoesNotReadMakesTheWholeFileUnreadable() {
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), record("b", start = "not-a-date"))) }.getOrNull()
        assertNull("a file with a record that does not read was accepted as a shorter book", decoded)
    }

    @Test fun anAmountThatIsNotANumberMakesTheWholeFileUnreadable() {
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), record("b", lineAmount = "\"abc\""))) }.getOrNull()
        assertNull("a line whose amount is not a number was accepted, and the amount became zero", decoded)
    }

    @Test fun aMissingAmountMakesTheWholeFileUnreadable() {
        // The reader turns an absent amount into 0, which reads as a real figure he never set.
        val noAmount = "{\"id\":\"b\",\"name\":\"nb\",\"currency\":\"YER\",\"start\":\"2026-12-01\",\"end\":\"2026-12-31\"," +
            "\"lines\":[{\"category\":\"إيجار\"}]}"
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), noAmount)) }.getOrNull()
        assertNull("a line with no amount was accepted, and the amount became zero", decoded)
    }

    @Test fun aNegativeAmountMakesTheWholeFileUnreadable() {
        // The reader clamps a negative amount to 0, so the file would come back holding a number he never typed.
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), record("b", lineAmount = "-500"))) }.getOrNull()
        assertNull("a line with a negative amount was accepted and clamped to zero", decoded)
    }

    @Test fun aLineWithNoCategoryMakesTheWholeFileUnreadable() {
        // The reader drops a line with no category, so the record came back one line shorter and the next save wrote that back.
        val noCategory = "{\"id\":\"b\",\"name\":\"nb\",\"currency\":\"YER\",\"start\":\"2026-12-01\",\"end\":\"2026-12-31\"," +
            "\"lines\":[{\"category\":\"   \",\"budgeted_minor\":1000}]}"
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), noCategory)) }.getOrNull()
        assertNull("a line with a blank category was accepted and dropped", decoded)
    }

    @Test fun anEmptyIdOrCurrencyMakesTheWholeFileUnreadable() {
        // A record with no id or no currency is drawn and then matches nothing: it cannot be opened, edited or deleted.
        val noId = "{\"id\":\"\",\"name\":\"nb\",\"currency\":\"YER\",\"start\":\"2026-12-01\",\"end\":\"2026-12-31\"," +
            "\"lines\":[{\"category\":\"إيجار\",\"budgeted_minor\":1000}]}"
        assertNull("a record with an empty id was accepted", runCatching { BudgetStore.decode(payload(record("a"), noId)) }.getOrNull())
        val noCurrency = "{\"id\":\"b\",\"name\":\"nb\",\"currency\":\"\",\"start\":\"2026-12-01\",\"end\":\"2026-12-31\"," +
            "\"lines\":[{\"category\":\"إيجار\",\"budgeted_minor\":1000}]}"
        assertNull("a record with an empty currency was accepted", runCatching { BudgetStore.decode(payload(record("a"), noCurrency)) }.getOrNull())
    }

    @Test fun aFileThatReadsWholeStillReads() {
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), record("b"))) }.getOrNull()
        assertNotNull("a file whose records all read was refused", decoded)
        assertTrue("a file with two readable records did not give two budgets", (decoded ?: emptyList()).size == 2)
    }
}
