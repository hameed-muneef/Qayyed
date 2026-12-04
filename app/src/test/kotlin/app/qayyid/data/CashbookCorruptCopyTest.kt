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
        val store = CashbookStore(CashbookFiles(d, w), w)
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
}
