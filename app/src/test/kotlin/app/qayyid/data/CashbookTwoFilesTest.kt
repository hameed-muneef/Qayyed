package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Two cashbook stores in one folder must never read or write each other's files. */
class CashbookTwoFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private class W : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray = blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    private fun store(d: File, base: String? = null): CashbookStore {
        val w = W()
        return CashbookStore(if (base == null) CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS) else CashbookFiles(d, w, null, base = base, mode = Mode.BUSINESS), w)
    }

    @Test fun theDefaultNameIsTheFileAnExistingInstallHas() {
        val d = tmp.newFolder()
        store(d).addEntry(CashKind.INCOME, "مبيعات", "YER", 100, "2026-03-04", null)
        assertTrue(File(d, "cashbook.enc").exists())
    }

    @Test fun twoStoresInOneFolderReadFromDifferentFiles() {
        val d = tmp.newFolder()
        val a = store(d)
        val b = store(d, "cashbook.other")
        a.addEntry(CashKind.INCOME, "أ", "YER", 100, "2026-03-04", null)
        assertEquals(1, a.snapshot().entries.size)
        assertEquals("the second store sees nothing of the first", 0, b.snapshot().entries.size)
        assertFalse("reading the second store creates no file", File(d, "cashbook.other.enc").exists())
        b.addEntry(CashKind.EXPENSE, "ب", "YER", 5, "2026-03-04", null)
        assertEquals("the first store is unchanged by a write to the second", 1, store(d).snapshot().entries.size)
        assertEquals("أ", store(d).snapshot().entries.single().category)
        assertEquals("ب", store(d, "cashbook.other").snapshot().entries.single().category)
        assertTrue(File(d, "cashbook.enc").exists() && File(d, "cashbook.other.enc").exists())
    }
}
