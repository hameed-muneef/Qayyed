package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.BackupMode
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/**
 * A legacy backup that still carries rates must not put them back: the restore strips the rate records while it writes the
 * snapshot, before anything is published, and every other table comes across whole. Counts and content are compared per table,
 * because "the rates are gone" would also pass if a ledger row had been dropped by mistake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreStripsRatesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var src: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "كلمة سر 123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 1_000L

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        src = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += src
        repo = LedgerRepository(src, clock = { TestClock.at(++tick) })
        repo.setupBusiness("متجر", "YE", listOf("YER", "SAR", "USD"))
        val p = repo.addParty("علي", "777", true, false).ok()
        repo.recordDebt(p, Side.RECEIVABLE, "YER", Minor(10_000), "2026-01-01").ok()
        repo.recordDebt(p, Side.RECEIVABLE, "SAR", Minor(5_050), "2026-01-02").ok()
        repo.recordPayment(p, Side.RECEIVABLE, "YER", Minor(4_000), "2026-01-03").ok()
        repo.setFxRate("SAR", 267_000_000L, "2026-01-02", "YER").ok()
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun snapshot(db: QayyidDatabase): List<Any?> = db.ledgerDao().let {
        listOf(it.allBusiness(), it.allCurrencies(), it.allParties(), it.allEntries(), it.allAllocations(), it.allCounters(),
            it.auditAll().map { a -> listOf(a.seq, a.at, a.action, a.entityId, a.beforeJson, a.afterJson, a.prevHash.toList(), a.hash.toList()) })
    }

    @Test fun aBackupThatCarriesRatesRestoresWithoutThemAndWithEveryOtherRow() {
        val out = ByteArrayOutputStream()
        val sum = BackupService(src).export(out, pw, rk, "test", now = 5L, iterations = 1000, mode = BackupMode.BUSINESS)
        assertTrue("the file must really carry a rate record for this test to mean anything", (sum.counts["fx_rate"] ?: 0L) > 0L)
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = BackupMode.BUSINESS)
        assertEquals("a restored rate reached the book", 0, dst.ledgerDao().fxRateCount())
        assertEquals("a table other than the rates changed during the restore", snapshot(src), snapshot(dst))
    }
}
