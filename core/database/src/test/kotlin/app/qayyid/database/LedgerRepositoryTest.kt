package app.qayyid.database

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Ledger
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.AccountKey
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LedgerRepositoryTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var tick = 1_000L
    private var idSeq = 0
    private lateinit var cust: String

    /** A cancellation cannot be dated before the payment it undoes, and an edit cannot put the pair out of order either way. */
    @Test fun aReversalCannotBeDatedBeforeThePaymentItUndoes() {
        repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(1_000), "2026-01-01").ok()
        val p = repo.recordPayment(cust, Side.RECEIVABLE, "YER", Minor(500), "2026-01-05").ok()
        val before = repo.reverse(p.id, "2026-01-04")
        assertTrue("a cancellation dated before its payment must be refused, got " + before, before is Result.Err)
        assertEquals(LedgerError.ReversalBeforeOriginal, (before as Result.Err).error)
        // The payment's own day is allowed: the pair is ordered, not separated.
        val sameDay = repo.reverse(p.id, "2026-01-05")
        assertTrue("a cancellation on the payment's own day must be accepted, got " + sameDay, sameDay is Result.Ok)
    }

    /** Editing a date cannot reopen the same hole: the reversal and the payment keep their order whichever one is edited. */
    @Test fun aDateEditCannotPutACancellationBeforeItsPayment() {
        val p = repo.recordPayment(cust, Side.RECEIVABLE, "YER", Minor(500), "2026-01-05").ok()
        val r = repo.reverse(p.id, "2026-01-06").ok()
        assertEquals("moving the cancellation before its payment must be refused",
            LedgerError.ReversalBeforeOriginal, (repo.editEntryDate(r.id, "2026-01-04") as Result.Err).error)
        assertEquals("moving the payment after its cancellation must be refused",
            LedgerError.ReversalBeforeOriginal, (repo.editEntryDate(p.id, "2026-01-07") as Result.Err).error)
        // The same day is ordered, not inverted.
        val sameDay = repo.editEntryDate(r.id, "2026-01-05")
        assertTrue("a cancellation dated the payment's own day must be accepted, got " + sameDay, sameDay is Result.Ok)
    }

    /** A cancellation that would reopen a balance on an archived party is refused, and the route back is the restore. */
    @Test fun cancellingAPaymentOnAnArchivedPartyIsRefusedUntilHeIsBack() {
        repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(500), "2026-01-01").ok()
        val p = repo.recordPayment(cust, Side.RECEIVABLE, "YER", Minor(500), "2026-01-05").ok()
        val archived = repo.deleteParty(cust)
        assertTrue("the party must be archivable with nothing owed, got " + archived, archived is Result.Ok)
        val refused = repo.reverse(p.id, "2026-01-06")
        assertTrue("cancelling a payment of an archived party must be refused, got " + refused, refused is Result.Err)
        assertEquals(LedgerError.PartyArchived, (refused as Result.Err).error)
        assertTrue(repo.restoreParty(cust) is Result.Ok)
        assertTrue("with the party back, the cancellation must be allowed", repo.reverse(p.id, "2026-01-06") is Result.Ok)
    }

    @Test fun aDueDateBeforeTheDebtDateIsRefused() {
        // A mistyped year would otherwise make the debt late the instant it is saved.
        val refused = repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(100_00), "2026-12-13", due = "2025-12-13")
        assertTrue("a due date before the debt date must be refused, got " + refused, refused is Result.Err)
        assertEquals(LedgerError.InvalidDate, (refused as Result.Err).error)
        // The same day is fine: a debt can be due the day it is written.
        val ok = repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(100_00), "2026-12-13", due = "2026-12-13")
        assertTrue("a due date on the debt's own day must be accepted, got " + ok, ok is Result.Ok)
        // And a later one.
        val later = repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(100_00), "2026-12-13", due = "2027-01-13")
        assertTrue("a later due date must be accepted, got " + later, later is Result.Ok)
    }

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = QayyidDatabaseFactory.inMemoryForTests(ctx)
        repo = LedgerRepository(db, clock = { TestClock.at(++tick) }, newId = { "id-${++idSeq}" })
        repo.setupBusiness("Shop", "YE", listOf("YER", "SAR", "USD"))
        cust = (repo.addParty("Ali", null, isCustomer = true, isSupplier = false) as Result.Ok).value
    }

    @After fun tearDown() = db.close()

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun Result<*>.error(): LedgerError = (this as Result.Err).error
    private val R = Side.RECEIVABLE

    /**
     * A book made by an older build: its entry_locked does not cover purpose. Opening the book installs the current
     * triggers again, so the old body is replaced. (a) the stored trigger SQL equals the current set, (b) purpose is
     * locked, (c) a zero allocation is refused. (a) and (b) fail on the old body, (c) only guards.
     */
    @Test fun anOldBooksTriggersAreReplacedOnOpen() {
        val raw = db.openHelper.writableDatabase
        val d = repo.recordDebt(cust, R, "YER", Minor(100), "2026-01-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(50), "2026-01-02").ok()
        val current = QayyidDatabase.TRIGGERS.first { it.contains("CREATE TRIGGER entry_locked") }
        val old = current.replace(" OR NEW.purpose IS NOT OLD.purpose", "")
        assertTrue(old != current)
        raw.execSQL("DROP TRIGGER entry_locked")
        raw.execSQL(old)
        // the old body lets purpose change: this is the gap
        raw.execSQL("UPDATE ledger_entry SET purpose = 'x' WHERE id = '" + d.id + "'")
        raw.execSQL("UPDATE ledger_entry SET purpose = '' WHERE id = '" + d.id + "'")

        raw.execSQL("PRAGMA application_id = 0") // an old book carries no mark
        QayyidDatabase.installTriggersIfStale(raw)

        // (a) every stored trigger is the current one, whitespace aside
        val stored = HashMap<String, String>()
        raw.query("SELECT name, sql FROM sqlite_master WHERE type = 'trigger'").use { c ->
            while (c.moveToNext()) stored[c.getString(0)] = c.getString(1).replace(Regex("\\s+"), " ")
        }
        assertEquals(QayyidDatabase.TRIGGERS.size, stored.size)
        for (sql in QayyidDatabase.TRIGGERS)
            assertEquals(sql.replace(Regex("\\s+"), " "), stored[QayyidDatabase.triggerName(sql)])
        // (b) purpose is locked now
        mustFail { raw.execSQL("UPDATE ledger_entry SET purpose = 'x' WHERE id = '" + d.id + "'") }
        // (c) a zero allocation is refused
        mustFail { db.ledgerDao().insertAllocation(AllocationEntity("a0", p.id, d.id, 0, 1L, null)) }
        // installing again on a book that has them is safe
        QayyidDatabase.installTriggers(raw)
    }

    @Test fun balanceAndIdentity() {
        repo.recordDebt(cust, R, "YER", Minor(10_000), "2026-01-01").ok()
        repo.recordPayment(cust, R, "YER", Minor(2_500), "2026-01-02").ok()
        assertEquals(7_500, repo.balance(cust, R, "YER"))
        assertTrue(repo.identityHolds(cust, R, "YER"))
    }

    /**
     * A name the book will not take: blank, or carrying a control character. The store trimmed and accepted both, so a
     * blank party (an empty row in every list, and a file name built from it) or a name with a newline (which breaks the
     * statement header) could be written by any caller that skipped the screen.
     */
    @Test fun aBlankOrControlCharacterNameIsRefusedByTheBook() {
        assertEquals(LedgerError.PartyNameInvalid, repo.addParty("   ", null, true, false).error())
        assertEquals(LedgerError.PartyNameInvalid, repo.addParty("علي\nمحمد", null, true, false).error())
        assertEquals(LedgerError.PartyNameInvalid, repo.addParty("علي\u0000محمد", null, true, false).error())
        assertEquals(LedgerError.PartyNameInvalid, repo.addParty("علي\u2028محمد", null, true, false).error())
        assertEquals(LedgerError.PartyNameInvalid, repo.addParty("علي\u2029محمد", null, true, false).error())
        val ok = repo.addParty("  علي محمد  ", null, true, false).ok()
        assertEquals("علي محمد", db.ledgerDao().allParties().first { it.id == ok }.name)   // trimmed, then kept as typed
    }

    @Test fun referencesAreSequential() {
        val d1 = repo.recordDebt(cust, R, "YER", Minor(1), "2026-01-01").ok()
        val d2 = repo.recordDebt(cust, R, "YER", Minor(1), "2026-01-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(1), "2026-01-01").ok()
        assertEquals(listOf("D-000001", "D-000002", "P-000001"), listOf(d1.reference, d2.reference, p.reference))
    }

    @Test fun rejectedOperationsLeaveNothingBehind() {
        assertEquals(LedgerError.AmountNotPositive, repo.recordDebt(cust, R, "YER", Minor(0), "2026-01-01").error())
        assertEquals(LedgerError.CurrencyDisabled, repo.recordDebt(cust, R, "EUR", Minor(5), "2026-01-01").error())
        assertEquals(LedgerError.AllocationMismatch, repo.recordDebt(cust, Side.PAYABLE, "YER", Minor(5), "2026-01-01").error())
        val d = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        val before = db.ledgerDao().entryCount()
        val auditBefore = db.ledgerDao().auditAll().size
        assertEquals(LedgerError.AllocationExceedsDebt,
            repo.recordPayment(cust, R, "YER", Minor(2000), "2026-01-01", mapOf(d.id to Minor(1500))).error())
        assertEquals(before, db.ledgerDao().entryCount())
        assertEquals(auditBefore, db.ledgerDao().auditAll().size)
        assertEquals("D-000002", repo.recordDebt(cust, R, "YER", Minor(1), "2026-01-01").ok().reference) // counter not burned by refusals
    }

    @Test fun reversalRules() {
        val d = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(1000), "2026-01-01", mapOf(d.id to Minor(1000))).ok()
        assertEquals(LedgerError.DebtHasActiveAllocations, repo.reverse(d.id, "2026-01-01").error())
        repo.reverse(p.id, "2026-01-01").ok()
        assertEquals(LedgerError.AlreadyReversed, repo.reverse(p.id, "2026-01-01").error())
        assertEquals(1000, repo.outstanding(d.id).get())
        repo.reverse(d.id, "2026-01-01").ok()
        assertEquals(0, repo.balance(cust, R, "YER"))
        assertTrue(repo.verifyAll().isEmpty())
    }

    @Test fun editNoteAndDateAreAudited_amountNeverEditable() {
        val d = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01", description = "old").ok()
        repo.editNote(d.id, "new").ok()
        repo.editEntryDate(d.id, "2026-01-05").ok()
        val e = db.ledgerDao().entry(d.id)!!
        assertEquals("new", e.description); assertEquals("2026-01-05", e.entryDate)
        val edits = db.ledgerDao().auditAll().filter { it.action.startsWith("entry.") && it.action.endsWith(".edit") }
        assertEquals(2, edits.size)
        assertTrue(edits[0].beforeJson!!.contains("old") && edits[0].afterJson!!.contains("new"))
        assertTrue(edits[1].beforeJson!!.contains("2026-01-01") && edits[1].afterJson!!.contains("2026-01-05"))
        // direct SQL on financial fields must be refused by the database itself
        mustFail { db.openHelper.writableDatabase.execSQL("UPDATE ledger_entry SET amount_minor = 5, effect_minor = 5 WHERE id = '${d.id}'") }
        mustFail { db.openHelper.writableDatabase.execSQL("UPDATE ledger_entry SET currency = 'SAR' WHERE id = '${d.id}'") }
        mustFail { db.openHelper.writableDatabase.execSQL("UPDATE ledger_entry SET party_id = 'x' WHERE id = '${d.id}'") }
        mustFail { db.openHelper.writableDatabase.execSQL("DELETE FROM ledger_entry WHERE id = '${d.id}'") }
        assertEquals(1000, repo.balance(cust, R, "YER"))
    }

    @Test fun dateEditMovesNoAllocationRow() {
        // A date edit keeps the stored allocation fixed: the rows must be byte-identical before and after,
        // whether the row was written by the payment's plan or by hand with allocate().
        val d1 = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        val d2 = repo.recordDebt(cust, R, "YER", Minor(500), "2026-02-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(1200), "2026-03-01", mapOf(d1.id to Minor(1000), d2.id to Minor(100))).ok()
        repo.allocate(p.id, d2.id, Minor(100)).ok() // a manually written row, on top of the plan's rows
        val before = db.ledgerDao().allAllocations()
        assertEquals(3, before.size)
        repo.editEntryDate(d1.id, "2025-12-15").ok() // debt date moves back across the payment date
        repo.editEntryDate(d2.id, "2026-04-01").ok() // the debt the manual row points at moves too
        repo.editEntryDate(p.id, "2026-03-20").ok() // payment date moves too
        val after = db.ledgerDao().allAllocations()
        assertEquals(before, after)
        // and the identity still holds with the rows untouched
        assertTrue(repo.identityHolds(cust, R, "YER"))
    }

    @Test fun replaceAllocationsIsAtomicAndKeepsTheIdentity() {
        val d1 = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        val d2 = repo.recordDebt(cust, R, "YER", Minor(500), "2026-02-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(1200), "2026-03-01", mapOf(d1.id to Minor(1000), d2.id to Minor(200))).ok()
        // Re-distribute by hand: everything to the NEWER debt. The old rows are voided, one new row is written.
        repo.replaceAllocations(p.id, mapOf(d2.id to Minor(500))).ok()
        val live = db.ledgerDao().allAllocations().filter { it.voidedAt == null }
        assertEquals(1, live.size)
        assertEquals(d2.id, live[0].debtEntryId); assertEquals(500, live[0].amountMinor)
        assertEquals(2, db.ledgerDao().allAllocations().count { it.voidedAt != null })
        assertEquals(700, repo.unallocated(p.id).get())
        // mixed rows (plan rows were voided, the manual row lives): the identity still holds
        assertTrue(repo.identityHolds(cust, R, "YER"))
    }

    @Test fun replaceAllocationsRefusalsLeaveRowsUntouched() {
        val d1 = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        val d2 = repo.recordDebt(cust, R, "YER", Minor(500), "2026-02-01").ok()
        val other = repo.recordPayment(cust, R, "YER", Minor(400), "2026-02-15", mapOf(d2.id to Minor(400))).ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(1200), "2026-03-01", mapOf(d1.id to Minor(1000), d2.id to Minor(100))).ok()
        val before = db.ledgerDao().allAllocations()
        // a payment's rows never exceed the payment
        assertEquals(LedgerError.AllocationExceedsPayment, repo.replaceAllocations(p.id, mapOf(d1.id to Minor(1200), d2.id to Minor(1))).error())
        // nor exceed the debt's room: d2 has 500, of which 400 is taken by the other payment, so 101 does not fit
        assertEquals(LedgerError.AllocationExceedsDebt, repo.replaceAllocations(p.id, mapOf(d2.id to Minor(101))).error())
        // wrong currency, wrong kind, unknown ids, zero amount
        val dSar = repo.recordDebt(cust, R, "SAR", Minor(1000), "2026-01-01").ok()
        assertEquals(LedgerError.AllocationMismatch, repo.replaceAllocations(p.id, mapOf(dSar.id to Minor(1))).error())
        assertEquals(LedgerError.NotADebt, repo.replaceAllocations(p.id, mapOf(other.id to Minor(1))).error())
        assertEquals(LedgerError.UnknownEntry, repo.replaceAllocations(p.id, mapOf("ghost" to Minor(1))).error())
        assertEquals(LedgerError.AmountNotPositive, repo.replaceAllocations(p.id, mapOf(d1.id to Minor(0))).error())
        assertEquals(before, db.ledgerDao().allAllocations())
        // a reversed payment cannot be re-distributed
        repo.reverse(p.id, "2026-03-02").ok()
        assertEquals(LedgerError.EntryReversed, repo.replaceAllocations(p.id, mapOf(d1.id to Minor(10))).error())
    }

    @Test fun triggersRejectBadDirectInserts() {
        val sql = db.openHelper.writableDatabase
        val d = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        mustFail { sql.execSQL("INSERT INTO ledger_entry VALUES('x1','Z-1','DEBT','$cust','RECEIVABLE','YER',0,0,'d',NULL,NULL,1,NULL,NULL,'a')") }
        mustFail { sql.execSQL("INSERT INTO ledger_entry VALUES('x2','Z-2','DEBT','$cust','RECEIVABLE','YER',5,-5,'d',NULL,NULL,1,NULL,NULL,'a')") }
        mustFail { sql.execSQL("INSERT INTO ledger_entry VALUES('x3','Z-3','REVERSAL','$cust','RECEIVABLE','YER',7,-7,'d',NULL,NULL,1,'${d.id}',NULL,'a')") }
        mustFail { sql.execSQL("INSERT INTO ledger_entry VALUES('x4','Z-4','DEBT','$cust','RECEIVABLE','EUR',5,5,'d',NULL,NULL,1,NULL,NULL,'a')") }
        // allocation larger than the debt
        val p = repo.recordPayment(cust, R, "YER", Minor(5000), "2026-01-01").ok()
        mustFail { sql.execSQL("INSERT INTO payment_allocation VALUES('a1','${p.id}','${d.id}',2000,1,NULL)") }
        // audit rows cannot be changed or deleted, allocations cannot be deleted
        mustFail { sql.execSQL("UPDATE audit_log SET actor = 'evil'") }
        mustFail { sql.execSQL("DELETE FROM audit_log") }
        repo.allocate(p.id, d.id, Minor(300)).ok()
        mustFail { sql.execSQL("DELETE FROM payment_allocation") }
        mustFail { sql.execSQL("UPDATE payment_allocation SET amount_minor = 1") }
    }

    private fun mustFail(block: () -> Unit) {
        try { block(); fail("database accepted a forbidden change") } catch (_: SQLiteException) { }
    }

    @Test fun countryChangeIsAuditedAndAuditChainIsIntact() {
        repo.changeCountry("EG").ok()
        assertEquals("EG", db.ledgerDao().business()!!.country)
        val a = db.ledgerDao().auditAll().last()
        assertEquals("business.country.change", a.action)
        assertTrue(a.beforeJson!!.contains("YE") && a.afterJson!!.contains("EG"))
        assertNull(repo.auditBroken())
    }

    @Test fun auditChainDetectsAlteredAndRemovedRecords() {
        repeat(5) { repo.recordDebt(cust, R, "YER", Minor(10), "2026-01-01").ok() }
        val rows = db.ledgerDao().auditAll()
        assertNull(AuditChain.firstBroken(rows))
        val altered = rows.toMutableList().also { it[3] = it[3].copy(actor = "evil") }
        assertEquals(rows[3].seq, AuditChain.firstBroken(altered))
        val removed = rows.toMutableList().also { it.removeAt(2) }
        assertEquals(rows[3].seq, AuditChain.firstBroken(removed))
        // tail truncation is NOT detected without a stored head hash (documented limit)
        assertNull(AuditChain.firstBroken(rows.dropLast(2)))
    }

    @Test fun statement() {
        repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-10").ok()
        repo.recordPayment(cust, R, "YER", Minor(300), "2026-02-05").ok()
        repo.recordDebt(cust, R, "YER", Minor(50), "2026-02-20").ok()
        assertEquals(1000L to 750L, repo.statement(cust, R, "YER", "2026-02-01", "2026-02-28"))
    }

    /** Same random operations on the in-memory domain model and on the database must agree. */
    @Test fun databaseMatchesDomainModelOnRandomOperations() {
        for (seed in 1..8) {
            val rnd = Random(seed)
            db.close() // clearAllTables is refused by the append-only triggers, so use a fresh database
            db = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext<Context>())
            repo = LedgerRepository(db, clock = { TestClock.at(++tick) }, newId = { "id-${++idSeq}" })
            repo.setupBusiness("Shop", "YE", listOf("YER", "SAR", "USD"))
            val parties = listOf("a" to (true to true), "b" to (true to false), "c" to (true to false))
                .associate { (n, r) -> n to (repo.addParty(n, null, r.first, r.second) as Result.Ok).value }
            val model = Ledger(setOf("YER", "SAR", "USD"))
            val keys = listOf(
                Triple("a", R, "YER"), Triple("a", Side.PAYABLE, "YER"), Triple("b", R, "SAR"), Triple("c", R, "USD"),
            )
            val dbId = HashMap<String, String>() // model entry id -> db entry id
            val mAcct = HashMap<String, AccountKey>()
            val debts = ArrayList<String>(); val pays = ArrayList<String>()
            fun mk(k: Triple<String, Side, String>) = AccountKey(k.first, k.second, k.third)
            repeat(200) {
                val k = keys[rnd.nextInt(keys.size)]; val ak = mk(k); val pid = parties.getValue(k.first)
                when (rnd.nextInt(5)) {
                    0 -> { val amt = rnd.nextLong(1, 5000)
                        val m = model.recordDebt(ak, Minor(amt), "2026-01-01").ok()
                        val d = repo.recordDebt(pid, k.second, k.third, Minor(amt), "2026-01-01").ok()
                        dbId[m.id] = d.id; mAcct[m.id] = ak; debts += m.id }
                    1 -> { val amt = rnd.nextLong(1, 5000); var left = amt
                        val plan = LinkedHashMap<String, Minor>()
                        for (m in debts.filter { mAcct[it] == ak && !model.isReversed(it) }) {
                            val take = minOf(model.outstanding(m), left, rnd.nextLong(0, 3000))
                            if (take > 0) { plan[m] = Minor(take); left -= take } }
                        val m = model.recordPayment(ak, Minor(amt), "2026-01-02", plan).ok()
                        val d = repo.recordPayment(pid, k.second, k.third, Minor(amt), "2026-01-02",
                            plan.mapKeys { dbId.getValue(it.key) }).ok()
                        dbId[m.id] = d.id; mAcct[m.id] = ak; pays += m.id }
                    2 -> { val all = (debts + pays).filter { !model.isReversed(it) }
                        if (all.isNotEmpty()) { val id = all[rnd.nextInt(all.size)]
                            val mr = model.reverse(id, "2026-01-03"); val dr = repo.reverse(dbId.getValue(id), "2026-01-03")
                            assertEquals("seed $seed reverse agreement", mr is Result.Ok, dr is Result.Ok) } }
                    3 -> { val p = pays.filter { !model.isReversed(it) && mAcct[it] == ak }.randomOrNull(rnd)
                        val d = debts.filter { !model.isReversed(it) && mAcct[it] == ak }.randomOrNull(rnd)
                        if (p != null && d != null) {
                            val x = minOf(model.unallocated(p), model.outstanding(d))
                            if (x > 0) { model.allocate(p, d, Minor(x)).ok(); repo.allocate(dbId.getValue(p), dbId.getValue(d), Minor(x)).ok() } } }
                    else -> { // an invalid payment amount is refused by both
                        assertTrue(model.recordPayment(ak, Minor(0), "2026-01-01") is Result.Err)
                        assertTrue(repo.recordPayment(pid, k.second, k.third, Minor(0), "2026-01-01") is Result.Err) }
                }
                for (kk in keys) {
                    assertEquals("seed $seed balance", model.balance(mk(kk)), repo.balance(parties.getValue(kk.first), kk.second, kk.third))
                    assertTrue(repo.identityHolds(parties.getValue(kk.first), kk.second, kk.third))
                }
                for (m in debts) assertEquals(model.outstanding(m), repo.outstanding(dbId.getValue(m)).get())
                for (m in pays.filter { !model.isReversed(it) }) assertEquals(model.unallocated(m), repo.unallocated(dbId.getValue(m)).get())
            }
            assertNull(repo.auditBroken())
            assertTrue(repo.verifyAll().isEmpty())
        }
    }

    @Test fun badDatesAreRefusedOnEveryWritePath() {
        for (bad in listOf("", "d", "2026-02-30", "=1+1", "2026-1-1")) {
            assertEquals(LedgerError.InvalidDate, repo.recordDebt(cust, R, "YER", Minor(5), bad).error())
            assertEquals(LedgerError.InvalidDate, repo.recordPayment(cust, R, "YER", Minor(5), bad).error())
        }
        val d = repo.recordDebt(cust, R, "YER", Minor(100), "2026-01-01").ok()
        assertEquals(LedgerError.InvalidDate, repo.reverse(d.id, "x").error())
        assertEquals(LedgerError.InvalidDate, repo.editEntryDate(d.id, "tomorrow").error())
        assertEquals(LedgerError.InvalidDate, repo.recordDebt(cust, R, "YER", Minor(5), "2026-01-01", due = "soon").error())
        assertEquals(1, db.ledgerDao().entryCount())
    }

    @Test fun reversingAPaymentAuditsEachVoidedAllocation() {
        val d = repo.recordDebt(cust, R, "YER", Minor(1000), "2026-01-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(600), "2026-01-02", mapOf(d.id to Minor(600))).ok()
        val before = db.ledgerDao().auditAll().count { it.action == "allocation.void" }
        repo.reverse(p.id, "2026-01-03").ok()
        assertEquals(before + 1, db.ledgerDao().auditAll().count { it.action == "allocation.void" })
        assertEquals(0, db.ledgerDao().activeAllocationsOfDebt(d.id))
        assertNull(repo.auditBroken())
    }

    @Test fun partyWithoutARoleGetsTheRightError() {
        assertEquals(LedgerError.PartyNeedsRole, repo.addParty("X", null, isCustomer = false, isSupplier = false).error())
    }

    @Test fun correctionOfMustBeValid() {
        val d = repo.recordDebt(cust, R, "YER", Minor(100), "2026-01-01").ok()
        val rev = repo.reverse(d.id, "2026-01-02").ok()
        assertEquals(LedgerError.InvalidCorrection, repo.recordDebt(cust, R, "YER", Minor(5), "2026-01-03", correctionOf = "nope").error())
        assertEquals(LedgerError.InvalidCorrection, repo.recordDebt(cust, R, "YER", Minor(5), "2026-01-03", correctionOf = rev.id).error())
        repo.recordDebt(cust, R, "YER", Minor(5), "2026-01-03", correctionOf = d.id).ok()
    }

    @Test fun allocationTriggerRefusesZeroAmounts() {
        val d = repo.recordDebt(cust, R, "YER", Minor(100), "2026-01-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(50), "2026-01-02").ok()
        try {
            db.ledgerDao().insertAllocation(AllocationEntity("a0", p.id, d.id, 0, 1L, null)); fail("zero allocation accepted")
        } catch (_: SQLiteException) { }
    }

    @Test fun voidingAnAllocationTwiceReturnsADomainErrorInsteadOfADatabaseAbort() {
        val d = repo.recordDebt(cust, R, "YER", Minor(100), "2026-01-01").ok()
        val p = repo.recordPayment(cust, R, "YER", Minor(50), "2026-01-02").ok()
        val a = repo.allocate(p.id, d.id, Minor(50)).ok()
        repo.voidAllocation(a).ok()
        // Second void: the voided_at pre-check answers with a normal domain error, so the caller never
        // reaches the alloc_only_void trigger's raw SQLiteException. No UI path exists today; defensive only.
        assertEquals(LedgerError.AllocationAlreadyVoided, repo.voidAllocation(a).error())
        assertEquals(LedgerError.UnknownEntry, repo.voidAllocation("no-such-allocation").error())
        assertEquals(50L, repo.balance(cust, R, "YER")) // 100 debt - 50 voided allocation
        assertTrue(repo.verifyAll().isEmpty())
    }

    @Test fun identityHoldsAfterReversalsAndVoidedAllocations() {
        val d1 = (repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(10_000), "2026-01-01") as Result.Ok).value
        val d2 = (repo.recordDebt(cust, Side.RECEIVABLE, "YER", Minor(3_000), "2026-01-02") as Result.Ok).value
        val p1 = (repo.recordPayment(cust, Side.RECEIVABLE, "YER", Minor(4_000), "2026-01-03") as Result.Ok).value
        repo.allocate(p1.id, d1.id, Minor(4_000))
        repo.reverse(d2.id, "2026-01-04", "wrong entry")
        assertTrue(repo.identityHolds(cust, Side.RECEIVABLE, "YER"))
        assertTrue(repo.verifyAll().isEmpty())
    }

    @Test fun restoreIsRecordedInTheAuditChain() {
        repo.recordRestore(1234L)
        val last = db.ledgerDao().lastAudit()!!
        assertEquals("backup.restore", last.action)
        assertEquals("backup_meta", last.entityType)
        assertNull(repo.auditBroken())
    }

    /**
     * A normal open writes nothing. The mark matches, one trigger is taken away by hand, and the open step runs: the
     * trigger stays missing, which only happens if the step wrote nothing. Then the mark is cleared and the same step
     * puts it back. The read-only skip is not covered here (no read-only handle in this fixture).
     */
    @Test fun aMatchingMarkSkipsTheInstall() {
        val raw = db.openHelper.writableDatabase
        assertTrue(QayyidDatabase.triggersAreCurrent(raw)) // onCreate installed and marked
        raw.execSQL("DROP TRIGGER entry_no_delete")
        QayyidDatabase.installTriggersIfStale(raw)
        raw.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name = 'entry_no_delete'").use { c ->
            c.moveToFirst(); assertEquals(0, c.getInt(0))
        }
        raw.execSQL("PRAGMA application_id = 0")
        assertTrue(!QayyidDatabase.triggersAreCurrent(raw))
        QayyidDatabase.installTriggersIfStale(raw)
        assertTrue(QayyidDatabase.triggersAreCurrent(raw))
        raw.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name = 'entry_no_delete'").use { c ->
            c.moveToFirst(); assertEquals(1, c.getInt(0))
        }
    }
}
