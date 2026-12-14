package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The shared-box import is held to the same date rule as every other path that can put a row in the book.
 *
 * It used to validate nothing: applyEntry wrote the incoming entryDate and dueDate as they arrived, on the insert branch and on the
 * update branch. A file carrying an unreadable date put a row in the book whose amount is in the balance but which falls out of (or is
 * misclassified in) every date-filtered period, and aging reads the bad date as today. That is money the merchant can see in a total
 * and cannot find in a statement. Format and order are checked now, by the same domain rule the direct write, the date edit and the
 * restore use (EntryDates), and the refused row is named in the import's audit line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportDateValidationTest {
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
        for (r in listOf(a, b)) {
            r.setupBusiness("Shop", "YE", listOf("YER"))
            r.ensureBox(box, "دفتر المحل")
        }
        now += 1000
    }

    @After fun tearDown() { dbA.close(); dbB.close() }

    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun exportA(): String = a.exportBox(box, "dev-a", "هاتف أ", now, "2026-12-01", "2026-12-01", 0L, Long.MAX_VALUE)

    /** One row of the file with its dates replaced, everything else untouched. */
    private fun app.qayyid.domain.SharedBox.Op.withDates(entry: String, due: String?) =
        app.qayyid.domain.SharedBox.Op(id, type, partyId, side, currency, amountMinor, effectMinor, entry, reference, due,
            description, reversesEntryId, correctionOfId, actor, purpose, createdAt, updatedAt, deviceId)

    /**
     * The exported file with one row's dates rewritten AND the checksum recomputed, and an assertion that it really changed.
     *
     * A text replace is not enough here, and that is what run 49286633480 proved: the file carries a checksum over its sections, so
     * editing a date in the text makes the file fail as CHECKSUM and the import refuses the WHOLE file before any row rule runs. All
     * three cases failed on the same line, "the import itself is not a failure: CHECKSUM null", which is the harness talking, not the
     * rule under test. So the file is decoded, one row's dates are replaced, and it is encoded again, which is what a phone that
     * really sent this row would have produced. Every assertion below is unchanged.
     */
    private fun rewritten(text: String, change: (app.qayyid.domain.SharedBox.Op) -> app.qayyid.domain.SharedBox.Op): String {
        val read = app.qayyid.domain.SharedBox.decode(text, box)
        assertTrue("the exported file did not read back: ${read.error}", read.ok)
        val f = read.file!!
        val h = f.header
        val out = app.qayyid.domain.SharedBox.encode(h.boxId, h.deviceId, h.deviceName, h.exportedAt, h.from, h.to,
            f.ops.map(change), f.parties, f.allocations)
        assertNotEquals("the file did not change, so this case would pass for the wrong reason", text, out)
        return out
    }

    @Test fun aNewRowWithAnUnreadableDateIsRefusedAndNotWritten() {
        val p = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        a.recordDebt(p, R, "YER", Minor(1_000), "2026-12-02").ok(); now += 1000

        val o = b.importBox(rewritten(exportA()) { it.withDates("2026-13-45", it.dueDate) }, box, "dev-b", "هاتف ب", now)
        assertTrue("the import itself is not a failure: ${o.readError} ${o.refusal}", o.ok)
        assertEquals("no row was written", 0, dbB.ledgerDao().allEntries().size)
        assertEquals("the row is counted as rejected, not as added", 0, o.counts!!.entriesAdded)
        assertTrue("the refusal is visible in the import's own numbers", o.counts!!.entriesRejectedFuture >= 1)
    }

    @Test fun anUpdateThatWouldWriteAnUnreadableDateIsRefusedAndTheLocalRowKeepsItsDate() {
        val p = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = a.recordDebt(p, R, "YER", Minor(1_000), "2026-12-02").ok(); now += 1000
        assertTrue(b.importBox(exportA(), box, "dev-b", "هاتف ب", now).ok); now += 1000
        assertEquals("2026-12-02", dbB.ledgerDao().entry(debt.id)!!.entryDate)

        // A change on A makes the incoming row newer than B's copy, so the import takes the UPDATE branch.
        assertTrue(a.editEntryDate(debt.id, "2026-12-05") is Result.Ok); now += 1000
        val o = b.importBox(rewritten(exportA()) { it.withDates("2026-13-45", it.dueDate) }, box, "dev-b", "هاتف ب", now)
        assertTrue("the import itself is not a failure: ${o.readError} ${o.refusal}", o.ok)
        assertEquals("B kept the date it had", "2026-12-02", dbB.ledgerDao().entry(debt.id)!!.entryDate)
        assertEquals("and nothing was added", 1, dbB.ledgerDao().allEntries().size)
    }

    @Test fun aDueDateBeforeTheEntryDateIsRefusedOnImportToo() {
        val p = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        a.recordDebt(p, R, "YER", Minor(1_000), "2026-12-02", due = "2026-12-10").ok(); now += 1000

        val o = b.importBox(rewritten(exportA()) { it.withDates(it.entryDate, "2026-12-01") }, box, "dev-b", "هاتف ب", now)
        assertTrue(o.ok)
        assertEquals("the row whose due date precedes it was not written", 0, dbB.ledgerDao().allEntries().size)
    }

    /** The other item from the same batch: a manual void now says what reopened, not only which allocation row it was. */
    @Test fun aManualVoidRecordsWhatItVoided() {
        val p = a.addParty("سالم", null, isCustomer = true, isSupplier = false).ok(); now += 1000
        val debt = a.recordDebt(p, R, "YER", Minor(1_000), "2026-12-02").ok(); now += 1000
        a.recordPayment(p, R, "YER", Minor(400), "2026-12-03", allocs = mapOf(debt.id to Minor(400))).ok(); now += 1000
        val alloc = dbA.ledgerDao().allAllocations().single()

        assertTrue(a.voidAllocation(alloc.id) is Result.Ok)
        val row = dbA.ledgerDao().auditAll().last { it.action == "allocation.void" }
        assertNotNull("the void names the payment and the debt", row.beforeJson)
        assertTrue("the payment it was on: ${row.beforeJson}", row.beforeJson!!.contains(alloc.paymentEntryId))
        assertTrue("the debt it covered: ${row.beforeJson}", row.beforeJson!!.contains(alloc.debtEntryId))
        assertTrue("and by how much: ${row.beforeJson}", row.beforeJson!!.contains("400"))
        assertTrue("the after side says when it was voided: ${row.afterJson}", row.afterJson!!.contains("voided_at"))
    }
}
