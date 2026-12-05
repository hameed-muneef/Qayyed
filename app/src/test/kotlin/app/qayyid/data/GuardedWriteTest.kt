package app.qayyid.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A manual backup never leaves a truncated file under a backup name, and never loses the good one it replaces. */
class GuardedWriteTest {
    private val built = ByteArray(1000) { it.toByte() }
    private val good = "the good backup".toByteArray()

    /** A document: holds bytes, can be deleted. [failAfter] makes the stream throw after that many bytes (a half write). */
    private class Doc(var bytes: ByteArray?, val failAfter: Int = -1, val writesNothing: Boolean = false) {
        var deleted = false
        fun open(): OutputStream {
            val buf = ByteArrayOutputStream()
            return object : OutputStream() {
                override fun write(b: Int) { if (failAfter in 0..buf.size()) { bytes = buf.toByteArray(); throw IOException("full") }; buf.write(b) }
                override fun close() { if (!writesNothing) bytes = buf.toByteArray() }
            }
        }
    }

    private fun run(d: Doc, previous: ByteArray?) = GuardedWrite.write(built, { d.open() }, { d.bytes }, { previous },
        { old -> d.bytes = old }, { d.deleted = true; d.bytes = null })

    @Test fun aNewNameThatWritesCleanIsKept() {
        val d = Doc(ByteArray(0))
        assertTrue(run(d, ByteArray(0)))
        assertArrayEquals(built, d.bytes); assertFalse(d.deleted)
    }

    @Test fun aNewNameThatFailsHalfWayIsDeletedNotLeftTruncated() {
        val d = Doc(ByteArray(0), failAfter = 400)
        try { run(d, ByteArray(0)); org.junit.Assert.fail("the write failure must still be thrown") } catch (_: IOException) { }
        assertTrue("the half file was deleted", d.deleted)
        assertEquals(null, d.bytes)
    }

    @Test fun aReplacedBackupThatFailsHalfWayGetsItsOldBytesBack() {
        val d = Doc(good, failAfter = 400)
        try { run(d, good) } catch (_: IOException) { }
        assertArrayEquals(good, d.bytes); assertFalse(d.deleted)
    }

    @Test fun aReplacedBackupThatReadsBackWrongGetsItsOldBytesBackAndReportsFalse() {
        val d = Doc(good)
        assertFalse(GuardedWrite.write(built, { d.open() }, { "short".toByteArray() }, { good }, { old -> d.bytes = old }, { d.deleted = true }))
        assertArrayEquals(good, d.bytes)
    }

    @Test fun aDocumentThatCannotBeReadIsNeitherWrittenNorDeleted() {
        val d = Doc(good)
        try {
            GuardedWrite.write(built, { d.open() }, { d.bytes }, { throw IOException("locked") }, { old -> d.bytes = old }, { d.deleted = true; d.bytes = null })
            org.junit.Assert.fail("an unreadable document must stop the write")
        } catch (_: UnreadableDocumentException) { }
        assertFalse(d.deleted); assertArrayEquals(good, d.bytes)
    }

    @Test fun aPutBackThatFailsIsToldToTheCaller() {
        val d = Doc(good, failAfter = 400)
        var told = false
        try { GuardedWrite.write(built, { d.open() }, { d.bytes }, { good }, { throw IOException("full") }, { d.deleted = true }, { told = true }) } catch (_: IOException) { }
        assertTrue(told)
    }
}
