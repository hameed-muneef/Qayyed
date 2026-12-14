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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Two different refusals, driven through the real reader, carry two different stable codes.
 *
 * This is the end-to-end half of the code chain: a real export, a real restoreInto, and the exception the reader actually throws. The other
 * half - that the code is what the persisted ring line carries - is WriteFailure.codeOf, tested in the app module, because the line format
 * lives there and this module cannot see it. Together they cover refusal -> code -> line.
 *
 * Both files are ones a real book can hand the reader: each is the app's own export of a book whose contents the current app refuses to
 * create, which is what a backup written by an older build, or a file edited by hand, looks like. The app's triggers are dropped in the test
 * only, to build that older-book state; nothing about the reader's behaviour is changed to make the case easy.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreRefusalCodeTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    // The suite's own day, not 1_000L: a clock at 1970 makes every date these books type a date in the future, which the repository
    // refuses (LedgerRepository's future-date rule), and the case would fail at its first write instead of at the reader it is about.
    private var tick = TestClock.day("2026-06-02")
    private val R = Side.RECEIVABLE
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @After fun tearDown() = dbs.forEach { it.close() }

    private fun newSource(): Pair<QayyidDatabase, LedgerRepository> {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        val repo = LedgerRepository(db, clock = { ++tick })
        repo.setupBusiness("Shop", "YE", listOf("YER", "SAR"))
        return db to repo
    }

    /** Exports [db] and restores it into staging, returning the refusal the reader threw. */
    private fun refusalOf(db: QayyidDatabase): RestoreFailedException {
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", now = 5L, iterations = 1000, mode = BackupMode.BUSINESS)
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        return try {
            BackupService.restoreInto(dst, out.toByteArray(), Secret.Password(pw), expectMode = BackupMode.BUSINESS)
            throw AssertionError("the reader accepted a file it must refuse")
        } catch (e: RestoreFailedException) {
            e
        }
    }

    /** A book whose allocations exceed their payment: the app refuses to create it, an older build could have written it. */
    private fun overAllocatedBook(): RestoreFailedException {
        val (db, repo) = newSource()
        val c = repo.addParty("C1", null, true, false).ok()
        val d = repo.recordDebt(c, R, "YER", Minor(1000), "2026-01-01").ok()
        val p = repo.recordPayment(c, R, "YER", Minor(400), "2026-01-02").ok()
        repo.allocate(p.id, d.id, Minor(300)).ok()
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER alloc_rules")
        db.ledgerDao().insertAllocation(AllocationEntity("A2", p.id, d.id, 300, ++tick, null))
        return refusalOf(db)
    }

    /** A book whose reference counter is behind its own rows: a hand-edited or older file. */
    private fun counterBehindBook(): RestoreFailedException {
        val (db, repo) = newSource()
        val c = repo.addParty("C1", null, true, false).ok()
        repo.recordDebt(c, R, "YER", Minor(100), "2026-01-01").ok()
        repo.recordDebt(c, R, "YER", Minor(100), "2026-01-02").ok()
        db.openHelper.writableDatabase.execSQL("UPDATE reference_counter SET next_value = 1")
        return refusalOf(db)
    }

    @Test fun twoDifferentRefusalsCarryTwoDifferentCodes() {
        val a = overAllocatedBook()
        val b = counterBehindBook()
        assertNotEquals("two refusals must not share a code", a.code, b.code)
        // The two placements on one 400 payment come to 600, so the reader's own verdict is "allocations too large" - not
        // "allocations break rules", which is the shape for a rule other than the sum. The fixture was always building the first;
        // the expectation named the second.
        assertEquals(RestoreRefusal.ALLOCATIONS_TOO_LARGE.code, a.code)
        assertEquals(RestoreRefusal.REFERENCE_COUNTER_BEHIND.code, b.code)
    }

    @Test fun eachCodeIsAMemberOfTheClosedSet() {
        val codes = RestoreRefusal.values().map { it.code }.toSet()
        for (e in listOf(overAllocatedBook(), counterBehindBook())) {
            assertTrue("the code must come from the closed set: " + e.code, e.code in codes)
            assertFalse("and never be the fallback", e.code == "unclassified")
        }
    }

    @Test fun theCodeIsNotTheReasonText() {
        val a = overAllocatedBook()
        // The reason describes the row it refused; the code is a literal. A line built from the code carries nothing from the data.
        assertTrue("the reason is prose about the file", a.reason.isNotBlank())
        assertFalse("the code is not the reason", a.code == a.reason)
        // The reason and the code share the domain's own words ("allocations"), which is not a leak. What must not be in the code is
        // anything the file held: it is one of the closed set's literals, and it carries no digit, so no amount and no row id.
        assertTrue("the code is a literal of the closed set: " + a.code, a.code in RestoreRefusal.values().map { it.code })
        assertFalse("the code carries a digit, so an amount or a row id could be inside it: " + a.code, a.code.any { it.isDigit() })
    }
}
