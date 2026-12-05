package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A damaged cashbook is kept aside when the backup copy is put back. The first copy kept is the evidence of what the
 * damage looked like, so a second restore attempt must not write over it.
 */
class CashbookCorruptCopyTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray {
            if (blob.size < 2 || blob[blob.size - 2] != 0x11.toByte() || blob[blob.size - 1] != 0x22.toByte()) throw IllegalStateException("tag mismatch")
            return blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    @Test fun theFirstDamagedCopyIsKeptAndASecondAttemptDoesNotOverwriteIt() {
        val d = tmp.newFolder()
        val w = FakeWrapper()
        val store = CashbookStore(CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS), w)
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 10_000, "2026-03-04", null)
        // A backup copy exists only once there is a previous file to keep, so the second save is what makes one.
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 5_000, "2026-03-05", null)
        val main = File(d, "cashbook.enc")
        check(File(d, "cashbook.enc.bak").exists()) { "the setup produced no backup copy to restore from" }
        val first = byteArrayOf(1, 2, 3, 4)
        main.writeBytes(first)
        store.restoreBackupCopy()
        val kept = File(d, "cashbook.enc.corrupt")
        assertEquals("the damaged file is kept as it was", first.toList(), kept.readBytes().toList())
        // A second attempt after more damage must not replace what was kept first.
        main.writeBytes(byteArrayOf(9, 9, 9))
        store.restoreBackupCopy()
        assertEquals("the first damaged copy survives a second attempt", first.toList(), kept.readBytes().toList())
    }

    /**
     * A restore replaces a book it never opened. When the current file is the damaged one the merchant is restoring away
     * from, it must not be copied over the backup copy: that copy is the last readable book and the way back. The check
     * that used to guard this lived in write(), and passing the caller's fact replaced it.
     */
    @Test fun aRestoreDoesNotCopyADamagedCurrentFileOverTheBackupCopy() {
        val d = tmp.newFolder()
        val w = FakeWrapper()
        val store = CashbookStore(CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS), w)
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 10_000, "2026-03-04", null)
        // The second save is what makes a backup copy: the first had nothing to keep.
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 5_000, "2026-03-05", null)
        val main = File(d, "cashbook.enc")
        val bak = File(d, "cashbook.enc.bak")
        val lastGood = bak.readBytes()
        // The current book is damaged, which is why the merchant is on the restore screen at all.
        main.writeBytes(byteArrayOf(7, 7, 7))
        // The restore path from a backup file: BackupController.applyPendingCashbook -> applyBackupRecord -> replaceWith.
        store.applyBackupRecord(CashbookCodec.toMap(CashbookSnapshot.EMPTY))
        assertEquals("the last readable book is still the backup copy", lastGood.toList(), bak.readBytes().toList())
        assertEquals("the restored book is what the app now reads", 0, store.snapshot().entries.size)
    }
}
