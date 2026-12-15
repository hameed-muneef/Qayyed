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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The staging-not-empty guard, driven directly.
 *
 * The guard refuses a restore into a staging database that already holds a row anywhere (BackupService.kt:262-266), because a leftover row
 * would collide on insert and the collision would surface as a database sentence rather than as "this app's own state is wrong". Through the
 * controller it cannot fire: BackupController.stage deletes the staging file before calling restoreInto (BackupController.kt:189). So it is
 * tested here, against restoreInto itself, which is the only place it lives.
 *
 * The positive control matters as much as the refusal: the same file restores into an EMPTY staging database. Without it, a file that was
 * broken for some other reason would produce a green case that proved nothing about the residue.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreStagingNotEmptyTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 0L
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @After fun tearDown() = dbs.forEach { it.close() }

    /** A sound file: a shop, one customer, one debt. Nothing about it is refused. */
    private fun soundBackup(): ByteArray {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val c = repo.addParty("C1", null, true, false).ok()
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01").ok()
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", iterations = 1000, mode = BackupMode.BUSINESS)
        return out.toByteArray()
    }

    private fun staging() = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }

    @Test fun aLeftoverRowRefusesTheRestoreBeforeItWritesAnything() {
        val bytes = soundBackup()
        val dst = staging()
        // One row anywhere is enough; a party is the plainest one, and it is a table the guard counts.
        dst.ledgerDao().insertParty(PartyEntity("leftover", "Residue", null, true, false, null, TestClock.at(2)))
        assertEquals(1, dst.ledgerDao().partyCount())

        val e = try {
            BackupService.restoreInto(dst, bytes, Secret.Password(pw), expectMode = BackupMode.BUSINESS)
            throw AssertionError("restored into a staging database that already held a row")
        } catch (x: RestoreFailedException) { x }

        assertEquals(RestoreRefusal.STAGING_NOT_EMPTY.code, e.code)
        assertEquals("it is this app's own state, so the merchant gets the generic sentence", RestoreRefusalKind.INTERNAL, e.refusal?.kind)
        assertTrue("the reason names the state: " + e.reason, e.reason.contains("staging database is not empty"))
        assertEquals("and the residue is still there, untouched", 1, dst.ledgerDao().partyCount())
        assertEquals("nothing was restored into it", 0, dst.ledgerDao().entryCount())
    }

    @Test fun theSameFileRestoresIntoAnEmptyStagingDatabase() {
        val bytes = soundBackup()
        val dst = staging()
        val summary = BackupService.restoreInto(dst, bytes, Secret.Password(pw), expectMode = BackupMode.BUSINESS)
        assertEquals("the control: the file itself is sound", 1L, summary.counts["party"])
        assertEquals("and its rows landed, so nothing refused it", 1, dst.ledgerDao().partyCount())
        assertEquals("the entry too", 1, dst.ledgerDao().entryCount())
    }
}
