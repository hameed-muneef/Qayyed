package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.BackupMode
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The restore catch-all, driven to its own refusal instead of read and inferred.
 *
 * The reader's catches are ordered deliberately (BackupService.kt:358-382): a RestoreFailedException, a CorruptBackupException and the two
 * named refusals are rethrown as themselves; a constraint violation becomes the duplicate-row refusal; a storage failure keeps its own type so
 * the caller's disk-full and unreadable-file handling still works; and everything else becomes RESTORE_FAILED with its cause kept. This case
 * is the last branch: a row whose value has the wrong type reaches the mapper as a ClassCastException, which none of the named branches claims,
 * and the merchant is owed the generic sentence rather than a stack trace or a sentence blaming his copy.
 *
 * The file is one the writer can produce: a record handed in as an extra, carrying a party whose archived_at is text instead of a number. It is
 * not a file any screen writes - like every fixture in this suite, it is the shape of a corrupted or foreign file, which is what the reader
 * exists to survive.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreFailedCatchAllTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 0L
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @After fun tearDown() = dbs.forEach { it.close() }

    @Test fun anUnexpectedFailureBecomesRestoreFailedWithItsCause() {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val c = repo.addParty("C1", null, true, false).ok()
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01").ok()
        // The party record the reader will meet: every field right except archived_at, which is text where the mapper reads a number.
        val badParty = linkedMapOf<String, Any?>(
            "id" to "p-bad", "name" to "Bad", "phone" to null, "is_customer" to true, "is_supplier" to false,
            "archived_at" to "not-a-number", "created_at" to TestClock.at(2),
        )
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", iterations = 1000, mode = BackupMode.BUSINESS,
            extras = listOf(ExtraRecord("party", badParty)))
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }

        val e = try {
            BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = BackupMode.BUSINESS)
            throw AssertionError("the reader accepted a row whose value has the wrong type")
        } catch (x: RestoreFailedException) { x }

        assertEquals("the catch-all's code", RestoreRefusal.RESTORE_FAILED.code, e.code)
        assertEquals("our state, not the merchant's file, so the generic sentence", RestoreRefusalKind.INTERNAL, e.refusal?.kind)
        assertNotNull("the cause travels, so the log can name what actually threw", e.cause)
        assertEquals("and it is the mapper's own type error", ClassCastException::class.java, e.cause?.javaClass)
        assertTrue("the reason names the failure and its message: " + e.reason, e.reason.startsWith("restore failed: "))
        assertTrue("and it carries no value from the file: " + e.reason, !e.reason.contains("p-bad") && !e.reason.contains("Bad"))
    }
}
