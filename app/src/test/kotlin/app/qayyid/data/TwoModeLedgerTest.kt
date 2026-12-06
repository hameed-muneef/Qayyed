package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Two modes means two databases. These run on the JVM (Robolectric, two in-memory Room databases) through the same Store API.
 * The real encrypted files and the Keystore wrapper are covered by instrumented tests, not here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TwoModeLedgerTest {
    private lateinit var biz: QayyidDatabase
    private lateinit var per: QayyidDatabase
    private lateinit var bizStore: Store
    private lateinit var perStore: Store

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        biz = QayyidDatabaseFactory.inMemoryForTests(ctx)
        per = QayyidDatabaseFactory.inMemoryForTests(ctx)
        bizStore = Store(biz, Mode.BUSINESS).also { it.setup("Shop", "YE", listOf("YER")) }
        perStore = Store(per, Mode.PERSONAL).also { it.setup("Me", "YE", listOf("YER")) }
    }

    @After fun tearDown() { biz.close(); per.close() }

    private fun party(s: Store, name: String): String = (s.addParty(name, null, true, false) as Result.Ok).value

    @Test fun databasesAreDistinctObjects() = assertNotSame(biz, per)

    @Test fun aDebtWrittenInOneModeIsAbsentFromTheOther() {
        val p = party(bizStore, "Ali")
        bizStore.addDebt(p, Side.RECEIVABLE, "YER", 500, null, "2026-12-01")
        assertEquals(1, bizStore.snapshot().customersWithBalance())
        assertEquals(0, perStore.snapshot().customersWithBalance())
        assertTrue(perStore.snapshot().parties.isEmpty())
    }

    @Test fun samePartyNameInBothModesStaysSeparate() {
        val a = party(bizStore, "Sami")
        val b = party(perStore, "Sami")
        bizStore.addDebt(a, Side.RECEIVABLE, "YER", 100, null, "2026-12-01")
        perStore.addDebt(b, Side.RECEIVABLE, "YER", 900, null, "2026-12-01")
        assertEquals(1, bizStore.snapshot().customersWithBalance())
        assertEquals(1, perStore.snapshot().customersWithBalance())
        assertEquals(1, bizStore.snapshot().parties.size)
        assertEquals(1, perStore.snapshot().parties.size)
    }

    @Test fun closingOneDatabaseLeavesTheOtherUsable() {
        val p = party(perStore, "Omar")
        biz.close()
        perStore.addDebt(p, Side.PAYABLE, "YER", 70, null, "2026-12-01")
        assertEquals(1, perStore.snapshot().parties.size)
    }
}
