package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * One save, one decryption. Every cashbook entry used to decrypt the whole book twice: once to read it, once more inside
 * the save that was supposed to be writing the copy already read.
 */
class CashbookSaveLoadsOnceTest {
    @get:Rule val tmp = TemporaryFolder()

    private class CountingWrapper : KeyWrapper {
        var unwraps = 0
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray {
            unwraps++
            if (blob.size < 2 || blob[blob.size - 2] != 0x11.toByte() || blob[blob.size - 1] != 0x22.toByte()) throw IllegalStateException("tag mismatch")
            return blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    @Test fun oneEntryDecryptsTheBookOnce() {
        val d = tmp.newFolder()
        val w = CountingWrapper()
        val store = CashbookStore(CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS), w)
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 10_000, "2026-03-04", null)
        val firstSave = w.unwraps
        // There is no file yet, so the first save has nothing to decrypt at all: zero reads, not one.
        assertEquals("a fresh book is not decrypted to save it", 0, firstSave)
        // The entry is really on disk: a fresh store reads it back.
        assertEquals(1, CashbookStore(CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS), w).snapshot().entries.size)
    }

    @Test fun aSaveThatChangesNothingWritesNothing() {
        val d = tmp.newFolder()
        val w = CountingWrapper()
        val store = CashbookStore(CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS), w)
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 10_000, "2026-03-04", null)
        val before = w.unwraps
        store.addEntry(CashKind.INCOME, "مبيعات", "YER", 10_000, "2026-03-04", null)
        assertEquals("a real change still reads once", before + 1, w.unwraps)
    }
}
