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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Which refusal wins when one file breaks two checks, for the pairs where the two answers would send the merchant in different directions.
 *
 * The reader checks in a fixed order (BackupService.kt:400-465), so a file that breaks two rules is told only the first one. That is a
 * deliberate order and not a defect, but it decides what the merchant is told, and nothing pinned it. Each case here builds one file that
 * breaks exactly two checks and asserts which sentence he gets.
 *
 * Why these pairs and not others:
 *
 * - The chain against the reference counter. Both are real files, both are reachable, and they say different things: the counter says the
 *   file would hand out a duplicate reference on the next entry, the chain says the log does not hold together. The counter wins, because it
 *   is checked first, and it is also the more specific of the two: it names the thing that would go wrong rather than the symptom.
 * - A broken row against the account identity. The identity check at :454 asks whether each account's balance equals what its rows add up to.
 *   Any row set that breaks that identity also breaks the row-shape rule at :400, which runs first, so the balance verdict never gets to speak.
 *   This case is the evidence for that claim rather than an assertion of it.
 *
 * Pairs that are NOT here, and why - they cannot be built from a file this app can write:
 * - balance against the audit chain, the pair asked for first. The account identity is computed from the ledger rows (there is no stored
 *   balance to disagree with), so a file the writer produced always satisfies it; and a hand-broken row is caught by :400 first, as the case
 *   above shows. There is no file that reaches :454 with a bad balance and an intact chain.
 * - BALANCE_DIFFERS_MANIFEST, ACCOUNT_LIST_DIFFERS, AUDIT_HEAD_DIFFERS, ROW_COUNT_DIFFERS and CONTENT_DIGEST_DIFFERS all compare the file
 *   against its own manifest, which export recomputes from the rows every time. They are reachable only from a corrupted or hand-written
 *   container, which no writer path can produce.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreCheckPrecedenceTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbs = mutableListOf<QayyidDatabase>()
    private val pw = "pw-123".toCharArray()
    private val rk = ByteArray(32) { (it * 5).toByte() }
    private var tick = 0L
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value

    @After fun tearDown() = dbs.forEach { it.close() }

    /** A sound book: one customer, one debt, and the audit rows those two writes leave. */
    private fun book(): QayyidDatabase {
        val db = QayyidDatabaseFactory.inMemoryForTests(ctx); dbs += db
        val repo = LedgerRepository(db, clock = { TestClock.at(tick++) })
        repo.setupBusiness("Shop", "YE", listOf("YER"))
        val c = repo.addParty("C1", null, true, false).ok()
        repo.recordDebt(c, Side.RECEIVABLE, "YER", Minor(1000), "2026-01-01").ok()
        return db
    }

    private fun export(db: QayyidDatabase): ByteArray {
        val out = ByteArrayOutputStream()
        BackupService(db).export(out, pw, rk, "test", iterations = 1000, mode = BackupMode.BUSINESS)
        return out.toByteArray()
    }

    private fun refusalOf(bytes: ByteArray): RestoreFailedException {
        val dst = QayyidDatabaseFactory.inMemoryStagingForTests(ctx).also { dbs += it }
        return try {
            BackupService.restoreInto(dst, bytes, Secret.Password(pw), expectMode = BackupMode.BUSINESS)
            throw AssertionError("the reader accepted a file it must refuse")
        } catch (e: RestoreFailedException) { e }
    }

    /** The chain no longer holds: the first row's hash is not what the second one builds on. The trigger is dropped to build that state. */
    private fun breakChain(db: QayyidDatabase) {
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER audit_no_update")
        db.openHelper.writableDatabase.execSQL("UPDATE audit_log SET hash = X'00' WHERE seq = 1")
    }

    @Test fun aFileThatBreaksItsChainIsToldTheChainIsBroken() {
        val db = book()
        breakChain(db)
        val e = refusalOf(export(db))
        assertEquals("the chain check speaks when it is the only one broken", RestoreRefusal.AUDIT_CHAIN_BROKEN.code, e.code)
        assertEquals("a file that does not hold together, so the merchant is told to restore another copy",
            RestoreRefusalKind.INCONSISTENT, e.refusal?.kind)
        assertTrue("and the reason names the chain: " + e.reason, e.reason.contains("audit chain"))
    }

    @Test fun aFileThatWouldAlsoHandOutADuplicateReferenceIsToldThatFirst() {
        val db = book()
        breakChain(db)
        // And the counter is behind the reference already in the book, which the reader checks before the chain.
        db.openHelper.writableDatabase.execSQL("UPDATE reference_counter SET next_value = 1")
        val e = refusalOf(export(db))
        assertEquals("the earlier check wins, and it is the one with something to act on", RestoreRefusal.REFERENCE_COUNTER_BEHIND.code, e.code)
        assertTrue("the reason names the counter: " + e.reason, e.reason.contains("reference counter"))
        assertFalse("and the merchant is not told about the chain instead", e.reason.contains("audit chain"))
    }

    @Test fun aBrokenRowIsRefusedBeforeAnyBalanceVerdict() {
        val db = book()
        // A debt whose effect no longer equals its amount. It breaks the row shape AND the account identity: the balance of this account no
        // longer equals what its rows add up to. The shape rule is checked first, so the merchant is told the row is wrong, never the balance.
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER entry_locked")
        db.openHelper.writableDatabase.execSQL("UPDATE ledger_entry SET effect_minor = 1 WHERE type = 'DEBT'")
        val e = refusalOf(export(db))
        assertEquals(RestoreRefusal.ENTRIES_BREAK_LEDGER_RULES.code, e.code)
        assertFalse("the balance verdict never gets to speak: " + e.reason, e.reason.contains("balances do not match"))
    }
}
