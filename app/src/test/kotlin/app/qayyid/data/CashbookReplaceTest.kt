package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The cashbook file is never deleted before its replacement is in place, and a missing file never reads as an empty book. */
class CashbookReplaceTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray {
            if (blob.size < 2 || blob[blob.size - 2] != 0x11.toByte() || blob[blob.size - 1] != 0x22.toByte()) throw IllegalStateException("tag mismatch")
            return blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private fun store(d: File, rename: (File, File) -> Boolean = { a, b -> a.renameTo(b) }) =
        CashbookStore(CashbookFiles(d, FakeWrapper(), null, rename), FakeWrapper())

    private fun two(d: File): CashbookStore {
        val s = store(d)
        s.addEntry(CashKind.INCOME, "a", "YER", 100, "2026-01-01", null)
        s.addEntry(CashKind.INCOME, "b", "YER", 200, "2026-01-02", null)
        return s
    }

    @Test fun whenTheDirectReplaceFailsTheOldFileIsSetAsideAndThenRemoved() {
        val d = tmp.newFolder(); two(d)
        // the direct tmp -> main rename fails once; aside and the second tmp -> main work
        var failedFirst = false
        val s = store(d) { a, b -> if (!failedFirst && a.name == "cashbook.enc.tmp") { failedFirst = true; false } else a.renameTo(b) }
        s.addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null)
        assertEquals(3, store(d).snapshot().entries.size)
        assertFalse("the old file is gone after a good replace", File(d, "cashbook.enc.old").exists())
    }

    @Test fun aFailedSecondRenamePutsTheOldFileBackWhole() {
        val d = tmp.newFolder(); two(d)
        // every rename of the tmp file fails; renames of the main file (aside and back) work
        val s = store(d) { a, b -> if (a.name == "cashbook.enc.tmp") false else a.renameTo(b) }
        try { s.addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null); fail("a failed replace was reported as saved") }
        catch (e: IllegalStateException) { assertTrue(e.message!!.contains("put back")) }
        assertTrue("cashbook.enc is still there", File(d, "cashbook.enc").exists())
        assertEquals("and it still holds the two entries", 2, store(d).snapshot().entries.size)
    }

    @Test fun aMissingCurrentFileOpensTheSetAsideFileAndSaysSoOnce() {
        val d = tmp.newFolder(); two(d)
        // a process that died between the two renames: main is gone, the old state sits aside
        File(d, "cashbook.enc").renameTo(File(d, "cashbook.enc.old"))
        val s = store(d)
        assertEquals(2, s.snapshot().entries.size)
        assertTrue(s.takeRecoveryNotice()); assertFalse(s.takeRecoveryNotice())
    }

    @Test fun aMissingCurrentFileWithOnlyTheLastSavedCopyOpensThatCopy() {
        val d = tmp.newFolder(); two(d) // the copy holds one entry, the current file two
        File(d, "cashbook.enc").delete()
        val s = store(d)
        assertEquals("the copy, not an empty book", 1, s.snapshot().entries.size)
        assertTrue(s.takeRecoveryNotice())
    }

    @Test fun noFilesAtAllIsStillAnEmptyBookWithNoNotice() {
        val s = store(tmp.newFolder())
        assertTrue(s.snapshot().entries.isEmpty()); assertFalse(s.takeRecoveryNotice())
    }
}
