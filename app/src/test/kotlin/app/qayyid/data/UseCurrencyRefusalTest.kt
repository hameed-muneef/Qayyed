package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.StorageRefusals
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Switching a currency on is the first write of a save. When the database refuses it, the save stops with that result;
 * it used to be dropped and the debt or payment written on top of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UseCurrencyRefusalTest {
    private lateinit var db: QayyidDatabase
    private lateinit var store: Store
    private lateinit var allocations: PaymentAllocations
    private lateinit var cust: String
    private val seen = mutableListOf<Throwable>()

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext<Context>())
        store = Store(db, Mode.BUSINESS)
        // The hand-placed path goes through PaymentAllocations, which carries its own book tag: without it the refusal is filed
        // under the unnamed book and the listener for this book never sees it. Production passes the mode key (QayyidApp.kt:347).
        allocations = PaymentAllocations(db, bookTag = Mode.BUSINESS.key)
        store.setup("Shop", "YE", listOf("YER"))
        cust = (store.addParty("Ali", null, true, false) as Result.Ok).value
        // USD is not enabled yet, so using it is a write; the database refuses that write.
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_currency BEFORE INSERT ON currency BEGIN SELECT RAISE(ABORT, 'refused'); END")
        // The refusal is attributed to the book that made it, so the case listens on that book's own tag: Store files under
        // its mode key, and a listener for any other name would never be handed the line.
        StorageRefusals.listen(Mode.BUSINESS.key) { seen.add(it) }
    }

    @After fun tearDown() { StorageRefusals.forget(Mode.BUSINESS.key); db.close() }

    private fun assertStopped(r: Result<*>) {
        assertEquals(LedgerError.RefusedByBook, (r as Result.Err).error)
        assertEquals("the refusal was reported once", 1, seen.size)
        // Same assertion, but it says WHAT it found when it fails: a row here would mean a refused write landed, and the next reader needs its
        // id, type, currency and date to tell that from a case counting a row it made itself.
        val rows = db.ledgerDao().allEntries()
        assertEquals("nothing was written on top of it; found " + rows.joinToString(" | ") { it.id + " " + it.type + " " + it.currency + " " + it.entryDate + " effect=" + it.effectMinor }, 0, rows.size)
    }

    @Test fun aRefusedCurrencyStopsAnAddedDebt() = assertStopped(store.addDebt(cust, Side.RECEIVABLE, "USD", 1_000, null, "2026-01-01"))

    @Test fun aRefusedCurrencyStopsAnAddedPayment() = assertStopped(store.addPayment(cust, Side.RECEIVABLE, "USD", 1_000, null, "2026-01-01"))

    @Test fun aRefusedCurrencyStopsAHandPlacedPayment() =
        assertStopped(allocations.recordPayment(cust, Side.RECEIVABLE, "USD", 1_000, null, "2026-01-01", emptyMap()))

    @Test fun anEnabledCurrencyStillSavesNormally() {
        assertTrue(store.addDebt(cust, Side.RECEIVABLE, "YER", 1_000, null, "2026-01-01") is Result.Ok)
        assertEquals(0, seen.size)
    }

    @Test fun aFailedEntryLeavesNoCurrencyActiveBehindIt() {
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_currency")
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER refuse_entry BEFORE INSERT ON ledger_entry BEGIN SELECT RAISE(ABORT, 'refused'); END")
        val r = store.addDebt(cust, Side.RECEIVABLE, "USD", 1_000, null, "2026-01-01")
        assertEquals(LedgerError.RefusedByBook, (r as Result.Err).error)
        assertEquals("the currency was added in the same transaction as the entry, so it was rolled back with it", null, db.ledgerDao().currency("USD"))
    }

    @Test fun aRefusedAmountLeavesNoCurrencyActiveBehindIt() {
        val r = store.addPayment(cust, Side.RECEIVABLE, "EUR", 0, null, "2026-01-01")
        assertEquals(LedgerError.AmountNotPositive, (r as Result.Err).error)
        assertEquals(null, db.ledgerDao().currency("EUR"))
    }
}
