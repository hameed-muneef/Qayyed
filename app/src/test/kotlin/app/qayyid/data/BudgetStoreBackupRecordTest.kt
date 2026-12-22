package app.qayyid.data

import app.qayyid.database.KeyWrapper
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * What a backup is handed for a budgets file: a record when the file reads, nothing when it is absent, and nothing when it will not
 * decode - with `unreadable()` the one thing that separates the last two.
 *
 * This is the contract the backup now depends on. It used to throw on the third case, and because both the manual export and the
 * nightly build read this before exporting the database, one unreadable plan file meant no backup at all, of the ledger or the
 * cashbook either (main, 22 Dec 2026). A null that cannot be told from "no budgets" would be the same fault wearing a smile, so the
 * pair is pinned here rather than reasoned about in the controller.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BudgetStoreBackupRecordTest {
    @get:Rule val tmp = TemporaryFolder()

    /** The store's key wrapper, stood in for: this case is about the bytes, not about the Keystore. */
    private class Plain : KeyWrapper {
        override fun wrap(plain: ByteArray): ByteArray = plain
        override fun unwrap(blob: ByteArray): ByteArray = blob
    }

    private val december = Budgets.Period("2026-12-01", "2026-12-31")

    private fun store() = BudgetStore(tmp.root, Plain(), Mode.BUSINESS.budgetStem)

    private fun file() = File(tmp.root, Mode.BUSINESS.budgetStem + ".enc")

    @Test fun aFileThatReadsIsCarried() {
        val s = store()
        assertTrue(s.save(listOf(Budgets.Budget("b1", "ميزانية", "YER", december, listOf(Budgets.Line("بضاعة", 5_000L, "", null))))))
        val record = s.backupRecord()
        assertNotNull("a readable budgets file was not carried into the backup", record)
        assertEquals("the record does not carry the one budget that is in the file", 1, (record!!["budgets"] as List<*>).size)
        assertFalse("a readable file reads as unreadable", s.unreadable())
    }

    @Test fun noFileIsNotCarriedAndIsNotUnreadable() {
        val s = store()
        assertNull("a book with no budgets file carried a record anyway", s.backupRecord())
        assertFalse("a book with no budgets file reads as unreadable, which would make every backup say the budgets were left out", s.unreadable())
    }

    @Test fun aFileThatWillNotDecodeIsNotCarriedAndIsUnreadable() {
        file().writeBytes(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15))
        val s = store()
        // The old backupRecord() threw here, which is what took the whole backup down with it.
        assertNull("a file that will not decode was carried into the backup", s.backupRecord())
        assertTrue("a file that will not decode does not read as unreadable, so the result would claim a whole backup", s.unreadable())
    }
}
