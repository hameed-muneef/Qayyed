package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.Secret
import app.qayyid.domain.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * The display currency is part of the book, so a restore hands it back. A rate is not stored any more, so a file that
 * still carries rate records restores without writing one: the record is read, counted and digested (the file is verified
 * as it was written) and only the insert is skipped.
 *
 * These cases exist because the rates and the display currency used to live in prefs, which the backup never carried.
 */
@RunWith(AndroidJUnit4::class)
class CurrencyBackupInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun theDisplayCurrencySurvivesARestoreAndNoRateIsWritten() {
        val active = "cur-a.db"; val staged = "cur-s.db"
        listOf(active, staged).forEach { ctx.deleteDatabase(it) }
        val key = ByteArray(32) { 3 }
        val db = QayyidDatabaseFactory.openEncrypted(ctx, active, key)
        val repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER", "USD"))
        assertEquals(Result.Ok(Unit), repo.setDefaultCurrency("USD"))
        // The first rate writes the display currency down, so a file that carries rates always states its base.
        assertEquals(Result.Ok(Unit), repo.setFxRate("USD", 500_000_000L, "2026-12-01", "YER"))
        assertEquals("YER", db.ledgerDao().business()!!.fxBase)
        assertEquals("USD", db.ledgerDao().business()!!.defaultCurrency)
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, "pw".toCharArray(), ByteArray(32) { 9 }, "test", iterations = 1000, mode = app.qayyid.backup.BackupMode.BUSINESS)
        db.close()

        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, key)
        val summary = BackupService.restoreInto(st, out.toByteArray(), Secret.Password("pw".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        // The record in the file is still read and counted: the file is verified as it was written.
        assertEquals(1L, summary.counts["fx_rate"])
        val d = st.ledgerDao()
        assertEquals("USD", d.business()!!.defaultCurrency)
        assertEquals("YER", d.business()!!.fxBase)
        // And nothing is written back: rates are not stored any more, so no rate reaches the book or comes out of it.
        assertEquals("no rate row is written", 0, d.fxRateCount())
        assertTrue("and none is read back", d.allFxRates().isEmpty())
        st.close()
    }

    /** A backup an older build wrote has no rates at all. It must still restore, with the country currency and nothing converted. */
    @Test fun anOlderFileRestoresWithNoRates() {
        val active = "cur-b.db"; val staged = "cur-t.db"
        listOf(active, staged).forEach { ctx.deleteDatabase(it) }
        val key = ByteArray(32) { 4 }
        val db = QayyidDatabaseFactory.openEncrypted(ctx, active, key)
        val repo = LedgerRepository(db)
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        repo.setFxRate("USD", 500_000_000L, "2026-12-01", "YER")
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, "pw".toCharArray(), ByteArray(32) { 9 }, "test", iterations = 1000, formatVersion = 3, mode = app.qayyid.backup.BackupMode.BUSINESS)
        db.close()

        val st = QayyidDatabaseFactory.openEncryptedStaging(ctx, staged, key)
        val summary = BackupService.restoreInto(st, out.toByteArray(), Secret.Password("pw".toCharArray()), expectMode = app.qayyid.backup.BackupMode.BUSINESS)
        // Absent rates read as zero rows, not as a failed count check: an old backup must not stop restoring.
        assertEquals(0L, summary.counts["fx_rate"])
        assertEquals(0, st.ledgerDao().fxRateCount())
        st.close()
    }
}
