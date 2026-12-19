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

    @Test fun aFileThatReadsWholeStillReads() {
        val decoded = runCatching { BudgetStore.decode(payload(record("a"), record("b"))) }.getOrNull()
        assertNotNull("a file whose records all read was refused", decoded)
        assertTrue("a file with two readable records did not give two budgets", (decoded ?: emptyList()).size == 2)
    }
}
