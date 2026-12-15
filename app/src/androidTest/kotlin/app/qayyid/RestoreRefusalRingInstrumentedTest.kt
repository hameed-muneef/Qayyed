package app.qayyid

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.backup.BackupMode
import app.qayyid.backup.Secret
import app.qayyid.data.BackupController
import app.qayyid.data.Mode
import app.qayyid.data.WriteFailure
import app.qayyid.database.AllocationEntity
import app.qayyid.database.BackupService
import app.qayyid.database.LedgerRepository
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.RestoreFailedException
import app.qayyid.database.RestoreRefusal
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import app.qayyid.ui.recordRestoreRefusal
import app.qayyid.ui.restoreFailureMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A refused restore must leave a line in the ring of the book the restore was for, and that line, read back from storage, must carry the
 * refusal's own code, must belong to the same refusal as the sentence the merchant is shown, and must not carry the reader's reason text.
 *
 * Why this case exists: the code was wired and the two halves were tested apart. The reader's refusal -> code chain is asserted in
 * core:database (RestoreRefusalCodeTest, from a real export through the real reader), and the line builder is asserted in the app module
 * (RestoreRefusalLineTest, from exceptions built by hand). Nothing asserted the three facts together for a refusal that really happened:
 * that the line reaches the target book's ring, that the code in it is this refusal's, and that the sentence the screen shows belongs to
 * that same code. That gap is what this case closes.
 *
 * What it drives, exactly: a real book the current app refuses to create (an allocation of zero on a payment), exported by the app's own
 * writer, staged through BackupController.stage - the call the restore screen makes - and then recordRestoreRefusal, which is the screen's
 * own recording call: the two lines that used to sit in its catch block were moved into that function so this case executes the screen's code
 * rather than a copy of it.
 *
 * What it still does NOT drive, stated here rather than left to be assumed: the screen's catch block itself, because the step before it is
 * the system file picker, which a Compose test cannot drive (ScreensTest says the same where it walks the picker at the device level). So a
 * screen that stopped calling recordRestoreRefusal would leave this case green. What the case pins is that the recording, once called, puts
 * this refusal's own code and the merchant's sentence for it in the target book's ring and keeps the reader's reason out of it.
 */
@RunWith(AndroidJUnit4::class)
class RestoreRefusalRingInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val app: QayyidApp = ApplicationProvider.getApplicationContext()
    private val pw = "pw-ring-1".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private val sourceName = "ring-source.db"
    private var tick = 0L

    @After fun tearDown() {
        ctx.deleteDatabase(sourceName)
        ctx.deleteDatabase(QayyidApp.STAGING_NAME)
    }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    /**
     * The app's own export of a book whose contents it now refuses to create: a payment carrying an allocation of zero. The app's own
     * allocate() refuses that, and the alloc_rules trigger refuses it, so nothing in this build writes it - but an older build could have,
     * and the reader's rule for it is ALLOCATIONS_BREAK_RULES (BackupService.kt:419-424: an allocation whose amount is not positive, or whose
     * endpoints are not a payment and a debt).
     *
     * Not an over-allocated payment: that shape is a different code, ALLOCATIONS_TOO_LARGE (BackupService.kt:434-440), and it is what the
     * first version of this fixture produced - the same trap RestoreRefusalCodeTest records for itself. The expectation stays on
     * ALLOCATIONS_BREAK_RULES, because the case is about the reader's code and the sentence agreeing, and retargeting it to whatever the
     * fixture happens to produce would make it prove nothing.
     */
    private fun refusedBackup(): ByteArray {
        ctx.deleteDatabase(sourceName)
        val db = QayyidDatabaseFactory.openEncrypted(ctx, sourceName, ByteArray(32) { 9 })
        try {
            // The suite's own clock, not the phone's: the repository refuses a movement dated after today, and the fixture is dated 2026.
            val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
            repo.setupBusiness("Shop", "YE", listOf("YER", "SAR"))
            val c = repo.addParty("C1", null, true, false).ok()
            val d = repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01").ok()
            val p = repo.recordPayment(c, Side.RECEIVABLE, "YER", Minor(400), "2026-01-02").ok()
            repo.allocate(p.id, d.id, Minor(300)).ok()
            // The trigger would refuse this row, and that is the point: the file is what an older build could hand us, and the reader is
            // what must catch it. Nothing about the reader's behaviour is changed to make the case easy.
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER alloc_rules")
            db.ledgerDao().insertAllocation(AllocationEntity("A2", p.id, d.id, 0, TestClock.at(1), null))
            val out = java.io.ByteArrayOutputStream()
            BackupService(db).export(out, pw, rk, "test", iterations = 1000, mode = BackupMode.BUSINESS)
            return out.toByteArray()
        } finally { db.close() }
    }

    @Test fun aRefusedRestoreLeavesItsOwnCodeInTheTargetBooksRing() {
        val bytes = refusedBackup()
        val businessBefore = app.prefsOf(Mode.BUSINESS).startupFailures.size
        val personalBefore = app.prefsOf(Mode.PERSONAL).startupFailures.size

        // discardWaiting: a cashbook left waiting by another case in the same run is not this case's subject, and the refusal below happens
        // inside validate() - before anything of the merchant's is touched - either way.
        val refusal: RestoreFailedException = try {
            BackupController(app, Mode.BUSINESS).stage(bytes, Secret.Password(pw), discardWaiting = true)
            throw AssertionError("the reader accepted a file it must refuse")
        } catch (e: RestoreFailedException) { e }

        assertEquals("the fixture must produce the refusal this case is about", RestoreRefusal.ALLOCATIONS_BREAK_RULES, refusal.refusal)
        assertTrue("the reader gave a reason, so its absence from the ring below means something", refusal.reason.isNotBlank())

        // The screen's own recording call, then the sentence the screen shows for the same exception.
        val at = System.currentTimeMillis()
        recordRestoreRefusal(app, Mode.BUSINESS, refusal, at)
        val sentence = restoreFailureMessage(refusal)
        val line = WriteFailure.logLine(refusal, at)

        val ring = app.prefsOf(Mode.BUSINESS).startupFailures
        assertEquals("one refused restore, one new line: " + ring, businessBefore + 1, ring.size)
        assertEquals("the newest line is the one this refusal wrote", line, ring.first())
        assertTrue("the persisted line carries the refusal's own code, not a collapsed one: " + line,
            line.contains("restore_refused:" + RestoreRefusal.ALLOCATIONS_BREAK_RULES.code))
        assertFalse("and it does not fall back to the unclassified code", line.trim().endsWith("restore_refused:unclassified"))
        assertTrue("the class travels with the code: " + line, line.contains(RestoreFailedException::class.java.simpleName))
        assertFalse("the reader's reason never reaches the ring, which is stored unencrypted: " + line, line.contains(refusal.reason))
        assertEquals("the merchant is told the copy is inconsistent, which is this refusal's kind", S.errRestoreInconsistent, sentence)
        assertNotEquals("and not the generic sentence that blames nothing", S.errRestoreInternal, sentence)
        assertEquals("the line belongs to the book the restore was for, and the other book's ring is untouched",
            personalBefore, app.prefsOf(Mode.PERSONAL).startupFailures.size)
    }
}
