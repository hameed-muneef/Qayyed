package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Switching modes is switching books: two encrypted files, two keys, two chains. This is the real thing on a real device - the app's own
 * encrypted factory, real SQLCipher files in the app's own database directory - because the failure it guards against (one book's rows
 * showing up in the other, or a switch that leaves the first book half-written) only appears when the bytes are on disk.
 *
 * The order is the merchant's: work in the business book, switch to personal, look around, switch back. Every assertion after a switch is
 * made through a repository opened on the book that was just opened, so nothing is remembered from the book that was left.
 */
@RunWith(AndroidJUnit4::class)
class ModeSwitchIsolationInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val business = DbSlot("switch-test-business.db", "switch-test-business-key.bin", "switch-test-business-staging.db")
    private val personal = DbSlot("switch-test-personal.db", "switch-test-personal-key.bin", "switch-test-personal-staging.db")
    private val opened = mutableListOf<QayyidDatabase>()
    // The book's clock starts on the day its rows are dated, not at 1_000L: a clock at 1970 makes every date this test types a date
    // in the future, which the repository refuses. It only ever moves forward from here.
    private var tick: Long = java.time.LocalDate.parse("2026-01-06").atTime(9, 0)
        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val R = Side.RECEIVABLE

    /** The value, or the refusal the ledger gave: a ClassCastException here hides the reason the write was refused. */
    private fun <T> Result<T>.ok(): T = when (this) {
        is Result.Ok -> value
        is Result.Err -> throw AssertionError("refused with $error")
    }

    /** The book as opening it in that mode leaves it: that book's own key file, that book's own file, that book's own tag. */
    private fun open(slot: DbSlot, tag: String): Pair<QayyidDatabase, LedgerRepository> {
        val key = DatabaseKeyStore(ctx, dbName = slot.db, keyFileName = slot.keyFile).getOrCreate()
        val db = QayyidDatabaseFactory.openEncrypted(ctx, slot.db, key).also { opened += it }
        return db to LedgerRepository(db, clock = { ++tick }, bookTag = tag)
    }

    private fun close() {
        opened.forEach { it.close() }
        opened.clear()
    }

    @After fun tearDown() {
        close()
        listOf(business, personal).forEach { slot ->
            ctx.deleteDatabase(slot.db)
            File(ctx.noBackupFilesDir, slot.keyFile).delete()
        }
        StorageRefusals.forget("business")
        StorageRefusals.forget("personal")
    }

    @Test fun eachBookKeepsItsOwnRowsAndItsOwnChainAcrossSwitches() {
        // Business: a shop, a customer, 1,000.00 owed.
        val (bDb, bRepo) = open(business, "business")
        bRepo.setupBusiness("متجر الأمل", "YE", listOf("YER")).ok()
        val ali = bRepo.addParty("علي", "777", true, false).ok()
        bRepo.recordDebt(ali, R, "YER", Minor(100_000), "2026-01-01").ok()
        val businessEntries = bDb.ledgerDao().allEntries().map { it.id }
        val businessChain = bDb.ledgerDao().auditAll().size
        assertEquals("business owes 1,000.00", 100_000L, bRepo.balance(ali, R, "YER"))
        close() // switch away

        // Personal: a different book entirely. Its first run, its own party, its own 50.00.
        val (pDb, pRepo) = open(personal, "personal")
        pRepo.setupBusiness("بيت", "YE", listOf("YER")).ok()
        val home = pRepo.addParty("أخي", "888", true, false).ok()
        pRepo.recordDebt(home, R, "YER", Minor(5_000), "2026-01-05").ok()
        assertNull("the business party does not exist in the personal book", pDb.ledgerDao().party(ali))
        assertEquals("personal's own balance", 5_000L, pRepo.balance(home, R, "YER"))
        assertEquals("no business entry id is in the personal book", 0, pDb.ledgerDao().allEntries().count { it.id in businessEntries })
        assertEquals("personal's chain is its own and verifies", null, pRepo.auditBroken())
        val personalEntries = pDb.ledgerDao().allEntries().map { it.id }
        close() // switch back

        // Back to business: everything is where it was, and nothing from personal came with it.
        val (b2, b2Repo) = open(business, "business")
        assertEquals("the balance survived the round trip", 100_000L, b2Repo.balance(ali, R, "YER"))
        assertEquals("the entries are the same entries", businessEntries, b2.ledgerDao().allEntries().map { it.id })
        assertEquals("no personal entry is in the business book", 0, b2.ledgerDao().allEntries().count { it.id in personalEntries })
        assertEquals("the business chain is exactly as long as it was", businessChain, b2.ledgerDao().auditAll().size)
        assertNull("and it still verifies", b2Repo.auditBroken())
        assertNotNull("the business party is still there", b2.ledgerDao().entry(businessEntries.first()))
    }

    @Test fun aRefusalFromOneBookNeverReachesTheOtherBooksLog() {
        val (_, bRepo) = open(business, "business")
        bRepo.setupBusiness("متجر", "YE", listOf("YER")).ok()
        val seenByPersonal = mutableListOf<Throwable>()
        StorageRefusals.listen("personal") { seenByPersonal += it }

        // A background write in the business book while the personal book is the one on screen.
        StorageRefusals.report("business", IllegalStateException("business refused"))

        assertTrue("the personal book's log stayed empty", seenByPersonal.isEmpty())
        val seenByBusiness = mutableListOf<Throwable>()
        StorageRefusals.listen("business") { seenByBusiness += it }
        assertEquals("and the business book got its own line", 1, seenByBusiness.size)
        close()
    }

    @Test fun thePersonalBookIsNotReadableWithTheBusinessBooksKey() {
        val (_, bRepo) = open(business, "business")
        bRepo.setupBusiness("متجر", "YE", listOf("YER")).ok()
        val businessKey = DatabaseKeyStore(ctx, dbName = business.db, keyFileName = business.keyFile).getOrCreate()
        close()
        val (_, pRepo) = open(personal, "personal")
        pRepo.setupBusiness("بيت", "YE", listOf("YER")).ok()
        close()

        // One key cannot open the other book: the files are separate in the strong sense, not just in name.
        var openedWithWrongKey = false
        try {
            val wrong = QayyidDatabaseFactory.openEncrypted(ctx, personal.db, businessKey)
            wrong.ledgerDao().allEntries()
            openedWithWrongKey = true
            wrong.close()
        } catch (_: Throwable) { }
        assertFalse("the business key must not open the personal book", openedWithWrongKey)
        assertFalse("and the two books are different files", File(ctx.getDatabasePath(business.db).path) == File(ctx.getDatabasePath(personal.db).path))
    }
}
