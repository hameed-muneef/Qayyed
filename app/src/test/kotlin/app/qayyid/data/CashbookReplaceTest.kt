package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        CashbookStore(CashbookFiles(d, FakeWrapper(), null, rename, base = "cashbook", mode = Mode.BUSINESS), FakeWrapper())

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

    @Test fun theNoticeCarriesTheDayTheCopyIsFrom() {
        // A line that says a copy was opened but not which day leaves the merchant guessing how much of the day is missing.
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc").delete()
        val s = store(d)
        s.snapshot()
        val day = s.recoveredCopyDay
        assertTrue("the notice has a day", day != null && day!!.matches(Regex("""\d{4}-\d{2}-\d{2}""")))
        val expected = java.time.Instant.ofEpochMilli(File(d, "cashbook.enc.bak").lastModified())
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        assertEquals(expected, day)
    }

    @Test fun aBookThatWasNeverRecoveredHasNoDay() {
        val s = store(tmp.newFolder())
        s.snapshot()
        assertNull(s.recoveredCopyDay)
    }

    @Test fun noFilesAtAllIsStillAnEmptyBookWithNoNotice() {
        val s = store(tmp.newFolder())
        assertTrue(s.snapshot().entries.isEmpty()); assertFalse(s.takeRecoveryNotice())
    }

    // ---- repair after a recovery, and the aside as a recovery source ----

    @Test fun afterARecoveryTheCurrentFileExistsAgainAndTheNoticeComesOnce() {
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc").renameTo(File(d, "cashbook.enc.old"))
        val s = store(d)
        assertEquals(2, s.snapshot().entries.size)
        assertTrue("main is written back", File(d, "cashbook.enc").exists())
        assertTrue("the source is kept, not consumed", File(d, "cashbook.enc.old").exists())
        assertTrue(s.takeRecoveryNotice()); assertFalse(s.takeRecoveryNotice())
        assertEquals(2, store(d).snapshot().entries.size)
        assertFalse("a later open says nothing, nothing was missing", store(d).also { it.snapshot() }.takeRecoveryNotice())
    }

    @Test fun aBackupTakenRightAfterARecoveryCarriesTheCashbook() {
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc").renameTo(File(d, "cashbook.enc.old"))
        val s = store(d); s.snapshot()
        val rec = s.backupRecord()
        assertTrue("the backup has a cashbook", rec != null)
        assertEquals(2, CashbookCodec.fromMap(rec!!, mode = Mode.BUSINESS).entries.size)
    }

    @Test fun theFirstSaveAfterARecoveryKeepsABackupCopy() {
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc").renameTo(File(d, "cashbook.enc.old"))
        val s = store(d)
        s.addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null)
        assertTrue("a backup copy exists after the save", File(d, "cashbook.enc.bak").exists())
        assertEquals(3, store(d).snapshot().entries.size)
    }

    @Test fun theAsideIsNotDeletedWhileTheCurrentFileIsMissing() {
        val src = tmp.newFolder(); two(src)
        val d = tmp.newFolder()
        // main is missing and the only whole copy is the aside; the replace cannot move its tmp in at all
        File(d, "cashbook.enc.old").writeBytes(File(src, "cashbook.enc").readBytes())
        val s = store(d) { a, b -> if (a.name == "cashbook.enc.tmp") false else a.renameTo(b) }
        try { s.addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null); fail("a failed replace was reported as saved") } catch (_: IllegalStateException) {}
        assertEquals("nothing was lost", 2, store(d).snapshot().entries.size)
    }

    @Test fun theUnfinishedTmpIsTheLastCandidate() {
        val d = tmp.newFolder(); two(d)
        val whole = File(d, "cashbook.enc").readBytes()
        File(d, "cashbook.enc").delete(); File(d, "cashbook.enc.bak").delete(); File(d, "cashbook.enc.old").delete()
        File(d, "cashbook.enc.tmp").writeBytes(whole)
        assertEquals("a whole tmp is used when nothing else is left", 2, store(d).snapshot().entries.size)
        // a torn tmp is not
        val d2 = tmp.newFolder(); File(d2, "cashbook.enc.tmp").writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(store(d2).snapshot().entries.isEmpty())
    }

    @Test fun aStaleAsideIsGoneAfterANormalSave() {
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc.old").writeBytes(File(d, "cashbook.enc").readBytes())
        store(d).addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null)
        assertFalse(File(d, "cashbook.enc.old").exists())
    }

    @Test fun anUnreadableMainWithAReadableAsideReportsACopyAndRestoresFromIt() {
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc.old").writeBytes(File(d, "cashbook.enc").readBytes()) // two entries
        File(d, "cashbook.enc.bak").delete()
        File(d, "cashbook.enc").writeBytes(byteArrayOf(9, 9, 9))
        val s = store(d)
        try { s.snapshot(); fail("an unreadable cashbook was opened") }
        catch (e: CashbookUnreadableException) { assertTrue("the aside counts as a copy", e.hasBackupCopy) }
        assertEquals(2, s.restoreBackupCopy().entries.size)
        assertEquals(2, store(d).snapshot().entries.size)
    }

    @Test fun anUnreadableMainWithOnlyAnUnreadableAsideReportsNoCopy() {
        val d = tmp.newFolder(); two(d)
        File(d, "cashbook.enc.bak").delete()
        File(d, "cashbook.enc.old").writeBytes(byteArrayOf(7, 7))
        File(d, "cashbook.enc").writeBytes(byteArrayOf(9, 9, 9))
        try { store(d).snapshot(); fail("an unreadable cashbook was opened") }
        catch (e: CashbookUnreadableException) { assertFalse(e.hasBackupCopy) }
    }

    @Test fun aFailedSaveNeverLeavesTheOnlyReadableCopyTruncated() {
        val d = tmp.newFolder(); two(d)
        // main, the backup and the aside are gone; the only whole copy is the tmp, and no rename can land (the repair fails too)
        val whole = File(d, "cashbook.enc").readBytes()
        File(d, "cashbook.enc").delete(); File(d, "cashbook.enc.bak").delete(); File(d, "cashbook.enc.old").delete()
        File(d, "cashbook.enc.tmp").writeBytes(whole)
        val s = store(d) { _, _ -> false }
        try { s.addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null); fail("a failed save was reported as saved") } catch (_: Exception) { }
        // what a disk-full write leaves behind: the tmp cut to nothing
        File(d, "cashbook.enc.tmp").writeBytes(ByteArray(0))
        assertEquals("the cashbook is still the two entries, not an empty book", 2, store(d).snapshot().entries.size)
    }

    @Test fun aReadableTmpWinsOverTheKeepCopy() {
        val d = tmp.newFolder(); two(d)
        val keepBytes = File(d, "cashbook.enc").readBytes()   // a two-entry book
        // a newer three-entry book, made in another folder
        val d3 = tmp.newFolder(); val st = store(d3)
        st.addEntry(CashKind.INCOME, "a", "YER", 100, "2026-01-01", null)
        st.addEntry(CashKind.INCOME, "b", "YER", 200, "2026-01-02", null)
        st.addEntry(CashKind.INCOME, "c", "YER", 300, "2026-01-03", null)
        File(d, "cashbook.enc").delete(); File(d, "cashbook.enc.bak").delete(); File(d, "cashbook.enc.old").delete()
        File(d, "cashbook.enc.keep").writeBytes(keepBytes)
        File(d, "cashbook.enc.tmp").writeBytes(File(d3, "cashbook.enc").readBytes())
        assertEquals("the readable tmp is the newer state, the keep copy only covers a truncated tmp", 3, store(d).snapshot().entries.size)
        // and a truncated tmp falls back to the keep copy
        val d2 = tmp.newFolder(); two(d2)
        File(d2, "cashbook.enc").delete(); File(d2, "cashbook.enc.bak").delete(); File(d2, "cashbook.enc.old").delete()
        File(d2, "cashbook.enc.keep").writeBytes(keepBytes); File(d2, "cashbook.enc.tmp").writeBytes(ByteArray(0))
        assertEquals(2, store(d2).snapshot().entries.size)
    }

    @Test fun theBackupCopyRestoreAlsoUsesTheKeepCopy() {
        val d = tmp.newFolder(); two(d)
        val whole = File(d, "cashbook.enc").readBytes()
        File(d, "cashbook.enc").writeBytes(byteArrayOf(1, 2, 3)) // the current file is damaged
        File(d, "cashbook.enc.bak").delete(); File(d, "cashbook.enc.old").delete()
        File(d, "cashbook.enc.keep").writeBytes(whole)
        assertEquals("restored from the keep copy", 2, store(d).restoreBackupCopy().entries.size)
    }
}
