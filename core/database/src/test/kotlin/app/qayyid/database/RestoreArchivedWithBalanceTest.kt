package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** A backup that carries an archived party with a non-zero balance restores that party active, logged and named. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreArchivedWithBalanceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "كلمة سر 123".toCharArray()
    private val rk = ByteArray(32) { (it * 7).toByte() }
    private var tick = 1_000L
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    @After fun tearDown() = dbs.forEach { it.close() }

    private fun source(): Pair<QayyidDatabase, LedgerRepository> {
        val src = QayyidDatabaseFactory.inMemoryForTests(ctx).also { dbs += it }
        val repo = LedgerRepository(src, clock = { TestClock.at(++tick) })
        repo.setupBusiness("متجر", "YE", listOf("YER", "SAR"))
        return src to repo
    }

    private fun restore(src: QayyidDatabase): Pair<QayyidDatabase, RestoreSummary> {
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rk, "test", now = 5L, iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        val staging = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        val s = BackupService.restoreInto(staging, out.toByteArray(), Secret.Password(pw), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        return staging to s
    }

    @Test fun anArchivedPartyWithABalanceComesBackActiveAndIsNamed() {
        val (src, repo) = source()
        val x = repo.addParty("علي", null, true, false).ok()
        val clean = repo.addParty("سالم", null, true, false).ok()
        repo.recordDebt(x, Side.RECEIVABLE, "SAR", Minor(5_000), "2026-01-01").ok()
        // the state cannot be made through deleteParty (it refuses); it exists in a backup only by an import or an old bug
        src.ledgerDao().archiveParty(x, 77L)
        assertTrue(repo.deleteParty(clean) is Result.Ok)
        val (staging, summary) = restore(src)
        assertEquals(listOf("علي"), summary.reactivated)
        assertNull("active again", staging.ledgerDao().party(x)!!.archivedAt)
        assertNotNull("a party with a zero balance stays archived", staging.ledgerDao().party(clean)!!.archivedAt)
        assertEquals("the balance is untouched", 5_000L, staging.ledgerDao().balance(x, "RECEIVABLE", "SAR"))
    }

    @Test fun theRewriteIsLoggedAndTheChainStillLinks() {
        val (src, repo) = source()
        val x = repo.addParty("علي", null, true, false).ok()
        repo.recordDebt(x, Side.RECEIVABLE, "YER", Minor(1_000), "2026-01-01").ok()
        src.ledgerDao().archiveParty(x, 77L)
        val (staging, _) = restore(src)
        val rows = staging.ledgerDao().auditAll().filter { it.action == "party.reactivate" }
        assertEquals("one reactivation row for the one party", 1, rows.size)
        assertEquals(x, rows[0].entityId)
        assertNull("hash linkage holds", LedgerRepository(staging).auditBroken())
        assertTrue("the party's last change is the stamp", staging.ledgerDao().lastPartyEditAt(x)!! >= rows[0].at)
    }

    @Test fun aBackupWithNoSuchPartyChangesNothingAndNamesNobody() {
        val (src, repo) = source()
        val x = repo.addParty("علي", null, true, false).ok()
        repo.recordDebt(x, Side.RECEIVABLE, "YER", Minor(1_000), "2026-01-01").ok()
        val (staging, summary) = restore(src)
        assertTrue(summary.reactivated.isEmpty())
        assertEquals(0, staging.ledgerDao().auditAll().count { it.action == "party.reactivate" })
    }
}
