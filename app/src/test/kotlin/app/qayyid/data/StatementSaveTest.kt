package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * The one save both statement screens use. A storage provider that returns no stream, or that throws while opening or
 * writing, must come back as a failure so the screen says the save failed; only a completed write is a success.
 */
class StatementSaveTest {
    private val bytes = byteArrayOf(1, 2, 3, 4, 5)

    /** An OutputStream that records whether it was closed, and can be told to throw on write. */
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
        assertTrue(StatementSave.write(bytes, { out }))
        assertEquals(bytes.toList(), out.written.toByteArray().toList())
        assertTrue("the stream is closed, so nothing is left half written", out.closed)
    }

    @Test fun aProviderThatGivesNoStreamIsAFailure() {
        // This is the wallet screen's bug: no stream meant "saved" before, and the merchant had no file.
        assertFalse(StatementSave.write(bytes) { null })
    }

    @Test fun aThrowWhileOpeningIsAFailure() {
        assertFalse(StatementSave.write(bytes) { throw SecurityException("permission revoked") })
    }

    @Test fun aThrowWhileWritingIsAFailureAndTheStreamIsStillClosed() {
        val out = Spy(failOnWrite = true)
        assertFalse(StatementSave.write(bytes) { out })
        assertTrue("a failed write still closes the stream", out.closed)
        assertEquals(0, out.written.size())
    }

    @Test fun anEmptyFileIsStillASuccess() {
        val out = Spy()
        assertTrue("a statement with no rows is a file with no bytes", StatementSave.write(ByteArray(0)) { out })
        assertEquals(0, out.written.size())
    }
}
