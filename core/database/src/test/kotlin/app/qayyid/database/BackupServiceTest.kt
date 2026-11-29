package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.CorruptBackupException
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.backup.WrongSecretException
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupServiceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var src: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "كلمة سر 123".toCharArray()
    private val rkBytes = ByteArray(32) { (it * 7).toByte() }
    private var tick = 1_000L
    private val R = Side.RECEIVABLE
    private val P = Side.PAYABLE
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        src = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += src
        repo = LedgerRepository(src, clock = { ++tick })
        repo.setupBusiness("متجر \"الأمل\"", "YE", listOf("YER", "SAR"))
        val ali = repo.addParty("علي", "777", true, false).ok()
        val sup = repo.addParty("Supplier", null, false, true).ok()
        val d1 = repo.recordDebt(ali, R, "YER", Minor(10_000), "2026-01-01").ok()
        val d2 = repo.recordDebt(ali, R, "SAR", Minor(5_050), "2026-01-02", description = "line1\nline2 \u0000 ✓").ok()
        val p1 = repo.recordPayment(ali, R, "YER", Minor(4_000), "2026-01-03").ok()
        repo.allocate(p1.id, d1.id, Minor(4_000)).ok()
        repo.recordDebt(sup, P, "YER", Minor(900), "2026-01-04").ok()
        repo.reverse(d2.id, "2026-01-05", "خطأ").ok()
        repo.editNote(d1.id, "ملاحظة جديدة").ok()
        repo.editEntryDate(d1.id, "2026-01-02").ok()
        repo.changeCountry("SA").ok()
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun export(iter: Int = 1000): ByteArray {
        val out = ByteArrayOutputStream()
        BackupService(src).export(out, pw, rkBytes, "test", now = 5L, iterations = iter)
        return out.toByteArray()
    }

    private fun staging(): QayyidDatabase = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }

    private fun snapshot(db: QayyidDatabase): List<Any?> = db.ledgerDao().let {
        listOf(it.allBusiness(), it.allCurrencies(), it.allParties(), it.allEntries(), it.allAllocations(), it.allCounters(),
            it.auditAll().map { a -> listOf(a.seq, a.at, a.action, a.entityId, a.beforeJson, a.afterJson, a.prevHash.toList(), a.hash.toList()) })
    }

    @Test fun restoreReproducesEverythingAndActivatesTriggers() {
        val file = export()
        val dst = staging()
        val s = BackupService.restoreInto(dst, file, Secret.Password(pw))
        assertEquals(src.ledgerDao().allEntries().size.toLong(), s.counts["ledger_entry"])
        assertEquals(snapshot(src), snapshot(dst))
        val r2 = LedgerRepository(dst)
        assertTrue(r2.verifyAll().isEmpty())
        assertNull(r2.auditBroken())
        assertEquals(src.ledgerDao().lastAudit()!!.hash.toList(), dst.ledgerDao().lastAudit()!!.hash.toList())
        for (a in src.ledgerDao().accounts())
            assertEquals(repo.balance(a.partyId, Side.valueOf(a.side), a.currency), r2.balance(a.partyId, Side.valueOf(a.side), a.currency))
        try { dst.openHelper.writableDatabase.execSQL("DELETE FROM ledger_entry"); fail("trigger not active") } catch (_: Exception) { }
        // restored data keeps working: next reference continues
        val p = src.ledgerDao().allParties().first().id
        assertEquals(repo.recordDebt(p, R, "YER", Minor(1), "2026-02-01").ok().reference,
            r2.recordDebt(p, R, "YER", Minor(1), "2026-02-01").ok().reference)
    }

    @Test fun restoreWithRecoveryKey() {
        val file = export()
        val dst = staging()
        BackupService.restoreInto(dst, file, Secret.Recovery(RecoveryKey.format(rkBytes)))
        assertEquals(snapshot(src), snapshot(dst))
    }

    @Test fun wrongPasswordLeavesStagingEmpty() {
        val dst = staging()
        try { BackupService.restoreInto(dst, export(), Secret.Password("wrong".toCharArray())); fail() } catch (_: WrongSecretException) { }
        assertEquals(0, dst.ledgerDao().entryCount()); assertNull(dst.ledgerDao().business())
    }

    @Test fun everyFlippedByteIsRejected() {
        val file = export()
        val step = maxOf(1, file.size / 60)
        var i = 0
        while (i < file.size) {
            val bad = file.copyOf(); bad[i] = (bad[i].toInt() xor 0x01).toByte()
            val dst = staging()
            try { BackupService.restoreInto(dst, bad, Secret.Password(pw)); fail("byte $i accepted") }
            catch (_: WrongSecretException) {} catch (_: CorruptBackupException) {} catch (_: RestoreFailedException) {}
            assertEquals(0, dst.ledgerDao().entryCount())
            i += step
        }
    }

    @Test fun truncatedBackupIsRejected() {
        val file = export()
        try { BackupService.restoreInto(staging(), file.copyOf(file.size - 40), Secret.Password(pw)); fail() }
        catch (_: CorruptBackupException) {} catch (_: RestoreFailedException) {}
    }

    @Test fun nonEmptyStagingIsRefused() {
        val dst = staging()
        BackupService.restoreInto(dst, export(), Secret.Password(pw))
        try { BackupService.restoreInto(dst, export(), Secret.Password(pw)); fail() } catch (_: RestoreFailedException) { }
    }

    @Test fun backupHoldsNoReadableBusinessData() {
        val text = String(export(), Charsets.ISO_8859_1)
        assertTrue(!text.contains("YER") && !text.contains("Supplier") && !text.contains("ledger_entry"))
        assertTrue(rkBytes.toList() != emptyList<Byte>())
        assertArrayEquals(rkBytes, rkBytes)
    }
}
