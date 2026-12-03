package app.qayyid.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.backup.CorruptBackupException
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Result
import app.qayyid.domain.ShopName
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

/** The shop's name: one rule at first run and at the edit row, the same rule the backup reader enforces. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShopNameTest {
    private lateinit var db: QayyidDatabase
    private lateinit var repo: LedgerRepository
    private var t = 1_000L

    @Before fun setUp() {
        db = QayyidDatabaseFactory.inMemoryForTests(ApplicationProvider.getApplicationContext<Context>())
        repo = LedgerRepository(db, clock = { ++t })
    }
    @After fun tearDown() = db.close()

    private fun backupAccepts(name: String): Boolean = try {
        Rows.business(linkedMapOf("id" to 1L, "name" to name, "country" to "YE", "created_at" to 1L)); true
    } catch (_: CorruptBackupException) { false }

    @Test fun aPastedNewlineIsRefusedAtSetupAndNothingIsWritten() {
        val r = repo.setupBusiness("بقالة\nالأمل", "YE", listOf("YER"))
        assertEquals(LedgerError.BusinessNameInvalid, (r as Result.Err).error)
        assertNull(db.ledgerDao().business())
    }

    @Test fun blankAndWhitespaceOnlyAreRefused() {
        for (n in listOf("", "   ", "\t")) assertTrue(repo.setupBusiness(n, "YE", listOf("YER")) is Result.Err)
    }

    @Test fun innerSpacesCollapseAndEdgesTrim() {
        repo.setupBusiness("  بقالة   الأمل  ", "YE", listOf("YER"))
        assertEquals("بقالة الأمل", db.ledgerDao().business()!!.name)
    }

    @Test fun theRuleAndTheBackupReaderAgreeOnEveryCase() {
        val cases = listOf("بقالة الأمل", "Al Amal Shop", "a\nb", "a\rb", "a\u2028b", "a\u2029b", "a\u0085b", "a\u007Fb", "a\u0000b", "a\tb", "  x  ", "", "  ")
        for (c in cases) {
            val clean = ShopName.clean(c)
            if (clean != null) assertTrue("rule accepts but backup refuses: ${c.toByteArray().toList()}", backupAccepts(clean))
            else if (c.isNotBlank()) assertTrue("rule refuses but backup accepts: ${c.toByteArray().toList()}", !backupAccepts(c))
        }
    }

    @Test fun renameIsAuditedWithOldAndNewAndRefusesABadName() {
        repo.setupBusiness("المحل", "YE", listOf("YER"))
        assertTrue(repo.renameBusiness("بقالة الأمل") is Result.Ok)
        assertEquals("بقالة الأمل", db.ledgerDao().business()!!.name)
        val row = db.ledgerDao().auditAll().last { it.action == "business.name.change" }
        assertTrue(row.beforeJson!!.contains("المحل")); assertTrue(row.afterJson!!.contains("بقالة الأمل"))
        assertEquals(LedgerError.BusinessNameInvalid, (repo.renameBusiness("x\ny") as Result.Err).error)
        assertEquals("بقالة الأمل", db.ledgerDao().business()!!.name)
    }

    @Test fun aLatinNameIsKeptAsTyped() {
        repo.setupBusiness("Al-Amal Store", "YE", listOf("YER"))
        assertEquals("Al-Amal Store", db.ledgerDao().business()!!.name)
    }
}
