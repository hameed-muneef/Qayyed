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
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.RestoreFailedException
import app.qayyid.database.RestoreRefusal
import app.qayyid.database.RestoreRefusalKind
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import app.qayyid.ui.recordRestoreRefusal
import app.qayyid.ui.restoreFailureMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A refused restore leaves a line in the ring of the book it was for, and for that one refusal the three facts agree: the code the reader
 * emitted, the sentence the merchant is shown for it, and the line that persists in the target book.
 *
 * Why these cases exist: the code chain and the line builder were each tested apart. core:database pins the reader's code from a real export
 * (RestoreRefusalCodeTest, RestoreCurrencyDecimalsTest); the app module pinned the builder from exceptions built by hand
 * (RestoreRefusalLineTest). Nothing asserted the three together for a refusal that really happened, which is the shape Fateh named: a case
 * that stays green when the thing it names is removed.
 *
 * What each case drives: a real book the current app refuses to create, exported by the app's own writer, staged through
 * BackupController.stage - the call the restore screen makes - then recordRestoreRefusal, which is the screen's own recording call.
 *
 * What it still does NOT drive, stated rather than implied: the screen's catch block itself, because the step before it is the system file
 * picker, which a Compose test cannot drive. A screen that stopped calling recordRestoreRefusal would leave these cases green.
 *
 * What the ring promises, and therefore what these cases assert: the newest line is this refusal's, and the ring keeps ONE line per distinct
 * content - a line identical to the newest apart from its time is not added again (WriteFailure.appended, WriteFailure.kt:140-149). Two
 * refusals that carry the same code produce the same line, because the reason never reaches it, so the second one does not grow the ring. That
 * is the ring's rule and not a lost refusal, and the last case here pins it so nobody reads the collapse as a missing write.
 */
@RunWith(AndroidJUnit4::class)
class RestoreRefusalRingInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val app: QayyidApp = ApplicationProvider.getApplicationContext()
    private val pw = "pw-ring-1".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 0L
    private val sources = mutableListOf<String>()

    @After fun tearDown() {
        sources.forEach { ctx.deleteDatabase(it) }
        ctx.deleteDatabase(QayyidApp.STAGING_NAME)
    }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    /** A business book with its own scratch file, so each case's source cannot collide with another's. */
    private fun book(name: String, currencies: List<String>): QayyidDatabase {
        ctx.deleteDatabase(name); sources += name
        val db = QayyidDatabaseFactory.openEncrypted(ctx, name, ByteArray(32) { 9 })
        // The suite's own clock, not the phone's: the repository refuses a movement dated after today, and the fixtures are dated 2026.
        val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
        repo.setupBusiness("Shop", "YE", currencies)
        return db
    }

    private fun exported(db: QayyidDatabase, containerVersion: Int? = null): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", iterations = 1000, mode = BackupMode.BUSINESS,
            testOnlyContainerVersion = containerVersion)
        return out.toByteArray()
    }

    /**
     * A payment carrying an allocation of zero. The app's own allocate() refuses that and the alloc_rules trigger refuses it, so nothing in
     * this build writes it - but an older build could have, and the reader's rule for it is ALLOCATIONS_BREAK_RULES (BackupService.kt:419-424).
     * Not an over-allocated payment: that is ALLOCATIONS_TOO_LARGE (:434-440), which is what the first version of this fixture produced.
     */
    private fun zeroAllocationBackup(): ByteArray {
        val db = book("ring-source-alloc.db", listOf("YER", "SAR"))
        try {
            val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
            val c = repo.addParty("C1", null, true, false).ok()
            val d = repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01").ok()
            val p = repo.recordPayment(c, Side.RECEIVABLE, "YER", Minor(400), "2026-01-02").ok()
            repo.allocate(p.id, d.id, Minor(300)).ok()
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER alloc_rules")
            db.ledgerDao().insertAllocation(AllocationEntity("A2", p.id, d.id, 0, TestClock.at(1), null))
            return exported(db)
        } finally { db.close() }
    }

    /**
     * A book holding KWD beside YER, exported either with a wrong declared exponent on its KWD row (a hand-edited or foreign file) or inside a
     * container older than 7 (a file no build that knew about scales could have written). Both are CURRENCY_DECIMALS, from the two different
     * branches at BackupService.kt:304 and :310.
     */
    private fun currencyDecimalsBackup(name: String, declaredExponent: Int, containerVersion: Int?): ByteArray {
        val db = book(name, listOf("YER", "KWD"))
        try {
            db.openHelper.writableDatabase.execSQL("UPDATE currency SET minor_exponent = $declaredExponent WHERE code = 'KWD'")
            return exported(db, containerVersion)
        } finally { db.close() }
    }

    /** The sentence the screen owes a refusal of this kind: the reader's code picks the kind, and the kind picks the sentence. */
    private fun sentenceFor(refusal: RestoreRefusal): String = when (refusal.kind) {
        RestoreRefusalKind.DAMAGED -> S.errRestoreDamaged
        RestoreRefusalKind.INCONSISTENT -> S.errRestoreInconsistent
        RestoreRefusalKind.INTERNAL -> S.errRestoreInternal
    }

    /**
     * One refusal, driven through the real staging path and the screen's own recording call, with the three facts asserted together.
     */
    private fun assertRefusedAndRecorded(bytes: ByteArray, expected: RestoreRefusal, reasonSays: String) {
        val businessBeforeLines = app.prefsOf(Mode.BUSINESS).startupFailures
        val businessBefore = businessBeforeLines.size
        val businessBeforeLine = businessBeforeLines.firstOrNull() ?: ""
        val personalBefore = app.prefsOf(Mode.PERSONAL).startupFailures.size

        // discardWaiting: a cashbook left waiting by another case in the same run is not this case's subject, and the refusal happens inside
        // validate() - before anything of the merchant's is touched - either way.
        val refusal: RestoreFailedException = try {
            BackupController(app, Mode.BUSINESS).stage(bytes, Secret.Password(pw), discardWaiting = true)
            throw AssertionError("the reader accepted a file it must refuse")
        } catch (e: RestoreFailedException) { e }

        assertEquals("the fixture must produce the refusal this case is about", expected, refusal.refusal)
        assertTrue("the reader gave a reason, so its absence from the ring below means something", refusal.reason.isNotBlank())
        assertTrue("and the reason names what this case is about: " + refusal.reason, refusal.reason.contains(reasonSays))

        // The screen's own recording call, then the sentence the screen shows for the same exception.
        val at = System.currentTimeMillis()
        recordRestoreRefusal(app, Mode.BUSINESS, refusal, at)
        val sentence = restoreFailureMessage(refusal)
        val line = WriteFailure.logLine(refusal, at)

        val ring = app.prefsOf(Mode.BUSINESS).startupFailures
        // The ring's rule, not a count: the newest line is this refusal's, and it grows by one unless the line it would add is the same as
        // the newest one apart from its time - which is what a second refusal with the same code produces.
        assertEquals("the newest line is the one this refusal wrote: " + ring, untimed(line), untimed(ring.first()))
        assertTrue("the ring either added this line or already had it: " + ring,
            ring.size == businessBefore + 1 || ring.size == businessBefore)
        if (ring.size == businessBefore) {
            // Nothing was added, and the reason is that the line the ring already holds is this one apart from its time.
            assertEquals("the line it already held is this refusal's, so it was not added twice", untimed(line), untimed(businessBeforeLine))
        }
        assertTrue("the persisted line carries the refusal's own code: " + line, line.contains("restore_refused:" + expected.code))
        assertFalse("and not the unclassified fallback", line.trim().endsWith("restore_refused:unclassified"))
        assertTrue("the class travels with the code: " + line, line.contains(RestoreFailedException::class.java.simpleName))
        assertFalse("the reader's reason never reaches the ring, which is stored unencrypted: " + line, line.contains(refusal.reason))
        assertEquals("the merchant's sentence is the one this refusal's kind owes", sentenceFor(expected), sentence)
        assertEquals("the line belongs to the book the restore was for, and the other book's ring is untouched",
            personalBefore, app.prefsOf(Mode.PERSONAL).startupFailures.size)
    }

    /**
     * The same line without its time, so two refusals that differ only in when they happened compare equal. It mirrors
     * WriteFailure.untimed, which is private: "KIND 1700000000000 Class: code" becomes "KIND Class: code", with or without a task name in
     * front.
     */
    private fun untimed(line: String): String = line.replaceFirst(Regex("^((?:[a-z][a-z ]* )?[A-Z]+) \\d+ "), "$1 ")

    /**
     * Two refusals with the same code, and the ring keeps one line: the second is the same line apart from its time, and WriteFailure.appended
     * does not add it. This case exists because the collapse looked exactly like a refusal that never reached the recording call, and the first
     * run of the three-fact case read it that way.
     */
    @Test fun aSecondRefusalWithTheSameCodeDoesNotGrowTheRing() {
        val first = currencyDecimalsBackup("ring-source-same-a.db", 2, null)
        val second = currencyDecimalsBackup("ring-source-same-b.db", 3, 6)
        val a = try {
            BackupController(app, Mode.BUSINESS).stage(first, Secret.Password(pw), discardWaiting = true)
            throw AssertionError("accepted a file it must refuse")
        } catch (e: RestoreFailedException) { e }
        val b = try {
            BackupController(app, Mode.BUSINESS).stage(second, Secret.Password(pw), discardWaiting = true)
            throw AssertionError("accepted a file it must refuse")
        } catch (e: RestoreFailedException) { e }
        assertEquals("both refusals carry the same code", a.code, b.code)

        recordRestoreRefusal(app, Mode.BUSINESS, a, 1_700_000_000_000L)
        val afterFirst = app.prefsOf(Mode.BUSINESS).startupFailures
        recordRestoreRefusal(app, Mode.BUSINESS, b, 1_700_000_009_000L)
        val afterSecond = app.prefsOf(Mode.BUSINESS).startupFailures

        assertEquals("the second refusal is the same line apart from its time",
            untimed(afterFirst.first()), untimed(WriteFailure.logLine(b, 1_700_000_009_000L)))
        assertEquals("so the ring does not grow, and the first line stands", afterFirst, afterSecond)
    }

    @Test fun anAllocationThatBreaksTheRulesIsRecordedUnderItsOwnCode() =
        assertRefusedAndRecorded(zeroAllocationBackup(), RestoreRefusal.ALLOCATIONS_BREAK_RULES, "allocations break the ledger rules")

    @Test fun aFileThatDeclaresTheWrongDecimalsIsRecordedUnderItsOwnCode() =
        assertRefusedAndRecorded(currencyDecimalsBackup("ring-source-cur-a.db", 2, null), RestoreRefusal.CURRENCY_DECIMALS,
            "declares 2 decimals; this app reads it at 3")

    @Test fun aPreSevenFileWithThreeDecimalsIsRecordedUnderItsOwnCode() =
        assertRefusedAndRecorded(currencyDecimalsBackup("ring-source-cur-b.db", 3, 6), RestoreRefusal.CURRENCY_DECIMALS,
            "declares 3 decimals; this app reads it at 3")
}
