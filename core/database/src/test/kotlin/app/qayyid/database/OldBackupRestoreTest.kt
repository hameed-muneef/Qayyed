package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.BackupMode
import app.qayyid.backup.Qyb
import app.qayyid.backup.Secret
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/**
 * The evidence for the restore gap that is documented and deliberately not closed: a backup written by an older supported
 * build must still restore, through the real validator and the real restore path, and the book must come out whole.
 *
 * Every version this build still accepts is exercised, oldest first, from one small book that carries a debt, a payment,
 * a placement and a note. What is asserted is what the merchant would lose if an older file stopped being readable: the
 * parties, the rows, the money and the balances.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OldBackupRestoreTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var src: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "كلمة سر 123".toCharArray()
    private val rkBytes = ByteArray(32) { (it * 7).toByte() }
    private var tick = 1_000L
    private val R = Side.RECEIVABLE

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @Before fun setUp() {
        src = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += src
        repo = LedgerRepository(src, clock = { TestClock.at(++tick) })
        repo.setupBusiness("متجر \"الأمل\"", "YE", listOf("YER", "SAR"))
        val ali = repo.addParty("علي", "777", true, false).ok()
        val d1 = repo.recordDebt(ali, R, "YER", Minor(10_000), "2026-01-01").ok()
        val p1 = repo.recordPayment(ali, R, "YER", Minor(4_000), "2026-01-03").ok()
        repo.allocate(p1.id, d1.id, Minor(4_000)).ok()
        repo.editNote(d1.id, "ملاحظة").ok()
    }

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun staging(): QayyidDatabase = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }

    /**
     * The rule itself, in both directions. A cancellation whose row still carries a live placement is named; a cancellation
     * of a row with nothing placed on it is clean; and an ordinary row with a placement on it is not a reversal at all.
     */
    @Test fun theVoidBeforeReverseRuleNamesTheCancelledRowAndLeavesCleanBooksAlone() {
        val reversal = LedgerEntryEntity("r1", "R-1", "REVERSAL", "p1", "RECEIVABLE", "YER", 100, -100, "2026-01-05", null, null, 1L, "d1", null, "t")
        assertEquals("a live placement on the cancelled row is named", "d1", restoreReversalViolation(listOf(reversal)) { it == "d1" })
        assertNull("a cancelled row with nothing placed on it is clean", restoreReversalViolation(listOf(reversal)) { false })
        assertNull("a debt with a placement on it is not a cancellation", restoreReversalViolation(listOf(reversal.copy(type = "DEBT"))) { true })
    }

    @Test fun everyOlderSupportedBusinessFileStillRestoresWhole() {
        // The oldest version this build accepts, up to the one before what it writes today.
        for (v in 1 until Qyb.BUSINESS_FORMAT_VERSION) {
            val out = ByteArrayOutputStream()
            BackupService(src).export(out, pw, rkBytes, "old-build-v$v", now = 5L, iterations = 1000, formatVersion = v, mode = BackupMode.BUSINESS)
            assertEquals("the file declares the version it was written as", v.toLong(), Qyb.readHeader(java.io.ByteArrayInputStream(out.toByteArray()))["format_version"])
            val dst = staging()
            val s = BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = BackupMode.BUSINESS)
            assertEquals("v$v: every row came across", src.ledgerDao().allEntries().size, dst.ledgerDao().allEntries().size)
            assertEquals("v$v: the money came across", src.ledgerDao().allEntries().sumOf { it.amountMinor }, dst.ledgerDao().allEntries().sumOf { it.amountMinor })
            assertEquals("v$v: every party came across", src.ledgerDao().allParties().map { it.id }, dst.ledgerDao().allParties().map { it.id })
            assertTrue("v$v: the file was counted", (s.counts["ledger_entry"] ?: 0L) > 0L)
            // The restored book is a working book, not just rows: the balance reads and the next reference continues.
            val r2 = LedgerRepository(dst)
            val party = src.ledgerDao().allParties().first().id
            assertEquals("v$v: the balance is the same", repo.balance(party, R, "YER"), r2.balance(party, R, "YER"))
            assertEquals("v$v: the reference sequence continues", repo.recordDebt(party, R, "YER", Minor(1), "2026-02-01").ok().reference,
                r2.recordDebt(party, R, "YER", Minor(1), "2026-02-01").ok().reference)
        }
    }
}
