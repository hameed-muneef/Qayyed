package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.SharedBox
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

/** A rename or an archive travels on its own, and an archive never lands on a customer who still owes money here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedBoxPartiesTest {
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
        dbA = QayyidDatabaseFactory.inMemoryForTests(ctx); dbB = QayyidDatabaseFactory.inMemoryForTests(ctx)
        a = LedgerRepository(dbA, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        b = LedgerRepository(dbB, clock = { TestClock.at(now) }, newId = { "id-${++idSeq}" })
        for (r in listOf(a, b)) { r.setupBusiness("Shop", "YE", listOf("YER")); r.ensureBox(box, "دفتر المحل") }
        now += 1000
    }
    @After fun tearDown() { dbA.close(); dbB.close() }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun exportA(from: Long, to: Long = Long.MAX_VALUE) = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", from, to)
    private fun partiesIn(text: String) = SharedBox.decode(text, box).file!!.parties

    @Test fun aDayWithOnlyARenameExportsTheCustomer() {
        val cust = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok()
        now += 1000
        b.importBox(exportA(0L), box, "dev-b", "هاتف ب", now)
        now += 1000
        val dayStart = now
        a.editParty(cust, "علي الجديد", null).ok()
        now += 1000
        val parties = partiesIn(exportA(dayStart))
        assertEquals(listOf("علي الجديد"), parties.map { it.name })
        b.importBox(exportA(dayStart), box, "dev-b", "هاتف ب", now)
        assertEquals("علي الجديد", dbB.ledgerDao().party(cust)?.name)
    }

    @Test fun aDayWithOnlyAnArchiveExportsTheCustomer() {
        val cust = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok()
        now += 1000
        val dayStart = now
        dbA.ledgerDao().archiveParty(cust, now)
        now += 1000
        val parties = partiesIn(exportA(dayStart))
        assertEquals(1, parties.size)
        assertEquals(dayStart, parties.single().archivedAt)
    }

    @Test fun anImportedArchiveWhileThisPhoneHoldsABalanceKeepsTheCustomerActiveAndTheFileIsNotRefused() {
        val cust = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok()
        now += 1000
        b.importBox(exportA(0L), box, "dev-b", "هاتف ب", now)
        now += 1000
        b.recordDebt(cust, R, "YER", Minor(5_000), "2026-12-01").ok()
        now += 1000
        val dayStart = now
        dbA.ledgerDao().archiveParty(cust, now)
        now += 1000
        val out = b.importBox(exportA(dayStart), box, "dev-b", "هاتف ب", now)
        assertNull("the file is not refused", out.refusal)
        assertTrue(out.ok)
        assertNull("the customer who owes money here stays active", dbB.ledgerDao().party(cust)?.archivedAt)
        assertEquals("and is named apart from the others", listOf("علي"), out.keptActive)
        assertTrue(out.reactivated.isEmpty())
        val reactRows = dbB.ledgerDao().auditAll().count { it.action == "party.reactivate" && it.entityId == cust }
        assertEquals("one audit row for the reactivation", 1, reactRows)
    }

    @Test fun anImportedArchiveOfASettledCustomerIsApplied() {
        val cust = a.addParty("علي", null, isCustomer = true, isSupplier = false).ok()
        now += 1000
        b.importBox(exportA(0L), box, "dev-b", "هاتف ب", now)
        now += 1000
        val dayStart = now
        dbA.ledgerDao().archiveParty(cust, now)
        now += 1000
        val out = b.importBox(exportA(dayStart), box, "dev-b", "هاتف ب", now)
        assertTrue(out.ok)
        assertTrue(dbB.ledgerDao().party(cust)?.archivedAt != null)
    }
}
