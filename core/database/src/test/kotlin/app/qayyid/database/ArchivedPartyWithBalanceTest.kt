package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A customer is never archived while any side or currency shows a non-zero balance. An import that leaves an archived
 * customer, which the file touched, with a balance brings that customer back active, logged in the normal audit chain.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchivedPartyWithBalanceTest {
    private lateinit var dbA: QayyidDatabase
    private lateinit var dbB: QayyidDatabase
    private lateinit var a: LedgerRepository
    private lateinit var b: LedgerRepository
    private var now = 1_000_000L
    private var idSeq = 0
    private val R = Side.RECEIVABLE
    private val box = "box-1"

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx)
        dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        a = LedgerRepository(dbA, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        b = LedgerRepository(dbB, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        for (r in listOf(a, b)) { r.setupBusiness("Shop", "YE", listOf("YER")); r.ensureBox(box, "دفتر المحل") }
        now += 1000
    }

    @After fun tearDown() { dbA.close(); dbB.close() }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun exportOf(r: LedgerRepository, device: String) = r.exportBox(box, device, device, now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)
    private fun reactivations(db: QayyidDatabase) = db.ledgerDao().auditAll().count { it.action == "party.reactivate" }

    /** Phone A archived X at zero; phone B, not yet synced, recorded a debt for X. */
    private fun setUpTheOfflineDebt(): String {
        val x = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        assertTrue(b.importBox(exportOf(a, "dev-a"), box, "dev-b", "ب", now).ok); now += 1000   // B knows X
        assertTrue(a.deleteParty(x) is Result.Ok); now += 1000                                  // A archives X at zero
        b.recordDebt(x, R, "YER", Minor(6_000), "2026-12-02"); now += 1000                      // B owes-to-it a real debt
        return x
    }

    @Test fun anOfflineDebtForAnArchivedCustomerBringsTheCustomerBackAndNamesHim() {
        val x = setUpTheOfflineDebt()
        val o = a.importBox(exportOf(b, "dev-b"), box, "dev-a", "أ", now)
        assertTrue("the file was not refused: ${o.refusal}", o.ok)
        assertEquals(listOf("علي"), o.reactivated)
        assertNull("active again", dbA.ledgerDao().party(x)!!.archivedAt)
        assertEquals(6_000L, dbA.ledgerDao().balance(x, "RECEIVABLE", "YER"))
        assertEquals("one reactivation row in the normal audit chain", 1, reactivations(dbA))
        assertNull("and the chain still links", a.auditBroken())
    }

    @Test fun theReactivationIsStampedSoTheActiveCopyWinsTheNextMerge() {
        val x = setUpTheOfflineDebt()
        a.importBox(exportOf(b, "dev-b"), box, "dev-a", "أ", now); now += 1000
        // A's next file carries X active; B takes it without being refused, and X stays active there
        val o = b.importBox(exportOf(a, "dev-a"), box, "dev-b", "ب", now)
        assertTrue("B accepted A's file: ${o.refusal}", o.ok)
        assertNull(dbB.ledgerDao().party(x)!!.archivedAt)
    }

    @Test fun importingTheSameFileTwiceDoesNotReactivateAgain() {
        val x = setUpTheOfflineDebt()
        val file = exportOf(b, "dev-b")
        a.importBox(file, box, "dev-a", "أ", now); now += 1000
        val again = a.importBox(file, box, "dev-a", "أ", now)
        assertTrue(again.ok)
        assertTrue("nothing reactivated the second time", again.reactivated.isEmpty())
        assertEquals(1, reactivations(dbA))
        assertNull(dbA.ledgerDao().party(x)!!.archivedAt)
    }

    @Test fun anArchivedCustomerTouchedWithAZeroResultStaysArchived() {
        val x = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        assertTrue(b.importBox(exportOf(a, "dev-a"), box, "dev-b", "ب", now).ok); now += 1000
        assertTrue(a.deleteParty(x) is Result.Ok); now += 1000
        // B records a debt and an equal payment for X: touched, but the result is zero
        b.recordDebt(x, R, "YER", Minor(3_000), "2026-12-02"); now += 1000
        b.recordPayment(x, R, "YER", Minor(3_000), "2026-12-02"); now += 1000
        val o = a.importBox(exportOf(b, "dev-b"), box, "dev-a", "أ", now)
        assertTrue(o.ok); assertTrue(o.reactivated.isEmpty())
        assertNotNull(dbA.ledgerDao().party(x)!!.archivedAt)
        assertEquals(0, reactivations(dbA))
    }

    @Test fun aPartyTheFileBringsBackActiveIsNamedByTheImporter() {
        val x = a.addParty("مريم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        assertTrue(b.importBox(exportOf(a, "dev-a"), box, "dev-b", "ب", now).ok); now += 1000
        assertTrue(b.deleteParty(x) is Result.Ok); now += 1000       // B archives X at zero
        val oldArchiveFile = exportOf(b, "dev-b"); now += 1000       // the archived day, as a file
        a.editParty(x, "مريم علي", null); now += 1000                // A edits X later: an active copy, newer
        val o = b.importBox(exportOf(a, "dev-a"), box, "dev-b", "ب", now)
        assertTrue(o.ok)
        assertEquals(listOf("مريم علي"), o.cameBack)
        assertNull(dbB.ledgerDao().party(x)!!.archivedAt)
        assertEquals("the status change is in the log", 1, reactivations(dbB))
        now += 1000
        // the old archived file, imported again, does not archive it again and does not name it again
        val again = b.importBox(oldArchiveFile, box, "dev-b", "ب", now)
        assertTrue(again.ok); assertTrue(again.cameBack.isEmpty()); assertTrue(again.reactivated.isEmpty())
        assertNull(dbB.ledgerDao().party(x)!!.archivedAt)
        assertEquals("no second row", 1, reactivations(dbB))
        assertNull("and the chain still links", b.auditBroken())
    }

    @Test fun twoPartiesWithOneNameAreToldApartByIdNotByName() {
        // X and Y share a name. A holds a debt on X while B archives X: X stays active (kept active). A archived Y at zero while B
        // holds a debt on Y: Y comes back (reactivated). A imports B's file. Matching by name would drop Y from the reactivated list.
        val x = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val y = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        assertTrue(b.importBox(exportOf(a, "dev-a"), box, "dev-b", "ب", now).ok); now += 1000
        b.recordDebt(x, R, "YER", Minor(6_000), "2026-12-02"); now += 1000                      // the debt on X is B's, first
        assertTrue(a.importBox(exportOf(b, "dev-b"), box, "dev-a", "أ", now).ok); now += 1000    // A now holds it too
        dbA.ledgerDao().archiveParty(y, now); now += 1000                                      // A archives Y at zero
        b.recordDebt(y, R, "YER", Minor(4_000), "2026-12-02"); now += 1000                      // B has a second debt, on Y
        dbB.ledgerDao().archiveParty(x, now); now += 1000                                      // B archives X
        val o = a.importBox(exportOf(b, "dev-b"), box, "dev-a", "أ", now)
        assertTrue("the file was not refused: ${o.refusal}", o.ok)
        assertNull("X stays active", dbA.ledgerDao().party(x)!!.archivedAt)
        assertNull("Y is active again", dbA.ledgerDao().party(y)!!.archivedAt)
        assertEquals("X is the one kept active", listOf("علي"), o.keptActive)
        assertEquals("Y is the one that came back, not lost to the same name", listOf("علي"), o.reactivated)
    }
}
