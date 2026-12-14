package app.qayyid.data

import app.qayyid.S
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one save both statement screens use, now with the four outcomes it was always guessing between.
 *
 * Only a completed write is a success. A provider that returns no stream and one that throws while opening are told apart, because the app
 * knows something different in each; a throw while writing is the destination being uncertain rather than absent; and a completed write whose
 * reported size disagrees with the bytes is surfaced rather than called a save.
 */
class StatementSaveTest {
    private val bytes = byteArrayOf(1, 2, 3, 4, 5)

    /** An OutputStream that records what was written and whether it was closed, and can be told to throw on write. */
    private class Spy(val failOnWrite: Boolean = false) : OutputStream() {
        val written = ByteArrayOutputStream()
        var closed = false
        override fun write(b: Int) { if (failOnWrite) throw IOException("disk"); written.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (failOnWrite) throw IOException("disk")
            written.write(b, off, len)
        }
        override fun close() { closed = true }
    }

    @Test fun aCompletedWriteIsTheOnlySuccess() {
        val out = Spy()
        val r = StatementSave.save(bytes, reportedSize = { bytes.size.toLong() }, open = { out })
        assertEquals(StatementSaveOutcome.SAVED, r.outcome)
        assertTrue(r.saved)
        assertFalse(r.sizeUnverified)
        assertEquals(bytes.toList(), out.written.toByteArray().toList())
        assertTrue("the stream is closed, so nothing is left half written", out.closed)
    }

    @Test fun aProviderThatGivesNoStreamIsNothingWritten() {
        val r = StatementSave.save(bytes, open = { null })
        assertEquals(StatementSaveOutcome.NOT_WRITTEN_NO_STREAM, r.outcome)
        assertTrue(r.outcome.failed)
    }

    @Test fun anOpenThatThrowsIsNothingWrittenAndIsNotTheSameCodeAsNoStream() {
        val r = StatementSave.save(bytes, open = { throw SecurityException("permission revoked") })
        assertEquals(StatementSaveOutcome.NOT_WRITTEN_OPEN_THREW, r.outcome)
        assertNotEquals(
            "a revoked permission and a provider with no stream are different facts",
            StatementSaveOutcome.NOT_WRITTEN_NO_STREAM.code,
            r.outcome.code,
        )
    }

    @Test fun aThrowWhileWritingLeavesTheDestinationUncertainAndTheStreamClosed() {
        val out = Spy(failOnWrite = true)
        val r = StatementSave.save(bytes, open = { out })
        assertEquals(StatementSaveOutcome.DESTINATION_UNCERTAIN, r.outcome)
        assertTrue("a failed write still closes the stream", out.closed)
        assertEquals(0, out.written.size())
    }

    @Test fun anEmptyFileIsStillASuccess() {
        val out = Spy()
        val r = StatementSave.save(ByteArray(0), reportedSize = { 0L }, open = { out })
        assertEquals("a statement with no rows is a file with no bytes", StatementSaveOutcome.SAVED, r.outcome)
        assertEquals(0, out.written.size())
    }

    @Test fun aSizeThatCannotBeReadIsSavedAndUnverifiedRatherThanAssumed() {
        val out = Spy()
        val r = StatementSave.save(bytes, reportedSize = { null }, open = { out })
        assertEquals(StatementSaveOutcome.SAVED, r.outcome)
        assertTrue("the app says it could not verify the size", r.sizeUnverified)
        assertNull(r.reportedSize)
    }

    @Test fun aReportedSizeThatDiffersInEitherDirectionIsMismatched() {
        val longer = StatementSave.save(bytes, reportedSize = { 99L }, open = { Spy() })
        assertEquals(StatementSaveOutcome.SIZE_MISMATCH, longer.outcome)
        assertEquals(99L, longer.reportedSize)
        val shorter = StatementSave.save(bytes, reportedSize = { 1L }, open = { Spy() })
        assertEquals("shorter is a mismatch too, not confirmed truncation", StatementSaveOutcome.SIZE_MISMATCH, shorter.outcome)
    }

    @Test fun aFirstAttemptAsksToWriteAndARetryOnTheSameFileAsksToTruncate() {
        val modes = ArrayList<String>()
        StatementSave.save(bytes, retrySameFile = false, open = { m -> modes += m; Spy() })
        StatementSave.save(bytes, retrySameFile = true, open = { m -> modes += m; Spy() })
        assertEquals(listOf(StatementSave.MODE_WRITE, StatementSave.MODE_TRUNCATE), modes)
        assertEquals(listOf("w", "wt"), modes)
    }

    @Test fun theCodeSetIsClosedAndPinned() {
        // Pinned literals: a code built from a value would fail this, which is the point. The set's size is asserted too, so a new outcome
        // cannot slip in without its code being chosen deliberately.
        val codes = StatementSaveOutcome.values().map { it.code }
        assertEquals(5, codes.size)
        assertEquals(listOf("save_saved", "save_no_stream", "save_open_threw", "save_uncertain", "save_size_mismatch"), codes)
        assertEquals("no code is built from a string", codes.size, codes.distinct().size)
        assertTrue("every code is fixed lowercase text", codes.all { c -> c.matches(Regex("[a-z_]+")) })
    }

    @Test fun aSuccessWritesNoDiagnosticAndEveryFailureWritesExactlyOne() {
        val ok = StatementSave.save(bytes, reportedSize = { bytes.size.toLong() }, open = { Spy() })
        assertNull("a save that worked leaves no line", StatementSave.logLineOf(ok))
        val failures = listOf(
            StatementSave.save(bytes, open = { null }),
            StatementSave.save(bytes, open = { throw SecurityException("x") }),
            StatementSave.save(bytes, open = { Spy(failOnWrite = true) }),
            StatementSave.save(bytes, reportedSize = { 1L }, open = { Spy() }),
        )
        for (r in failures) {
            val line = StatementSave.logLineOf(r, 1_767_000_000_000L)!!
            assertTrue("the line carries the outcome's own code", line.contains(r.outcome.code))
            assertFalse("and never a message", line.contains("x") || line.contains("disk") || line.contains("permission"))
        }
        assertEquals("four failures, four different lines", 4, failures.map { StatementSave.logLineOf(it, 1L) }.distinct().size)
    }

    @Test fun theSentencesTellTheThreeFailuresApart() {
        val noStream = StatementSave.sentenceOf(StatementSave.save(bytes, open = { null }), "kashf.csv")
        val openThrew = StatementSave.sentenceOf(StatementSave.save(bytes, open = { throw SecurityException("x") }), "kashf.csv")
        val uncertain = StatementSave.sentenceOf(StatementSave.save(bytes, open = { Spy(failOnWrite = true) }), "kashf.csv")
        assertNotEquals(noStream, openThrew)
        assertNotEquals(openThrew, uncertain)
        assertNotEquals(noStream, uncertain)
        assertEquals("the uncertain sentence names the file the merchant chose", true, uncertain.contains("kashf.csv"))
        val unnamed = StatementSave.sentenceOf(StatementSave.save(bytes, open = { Spy(failOnWrite = true) }), null)
        assertEquals(true, unnamed.contains(S.statementTheFileYouChose))
    }

    @Test fun aSuccessfulSaveSaysSoAndAVerifiedOneSaysNothingAboutSize() {
        val verified = StatementSave.save(bytes, reportedSize = { bytes.size.toLong() }, open = { Spy() })
        assertEquals(S.statementSaved, StatementSave.sentenceOf(verified, "kashf.csv"))
        val unverified = StatementSave.save(bytes, reportedSize = { null }, open = { Spy() })
        assertEquals(S.statementSavedUnverified, StatementSave.sentenceOf(unverified, "kashf.csv"))
    }
}
