package app.qayyid.data

import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import app.qayyid.database.QayyidDatabase
import app.qayyid.database.QayyidDatabaseFactory
import app.qayyid.database.StorageRefusals
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The old rates in the prefs are moved once. A refused move must leave the flag unset so the next start tries again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FxImportRetryTest {
    private lateinit var db: QayyidDatabase
    private lateinit var store: Store
    private lateinit var prefs: Prefs

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<QayyidApp>()
        db = QayyidDatabaseFactory.inMemoryForTests(app)
        store = Store(db, Mode.BUSINESS)
        store.setup("Shop", "YE", listOf("YER"))
        prefs = Prefs(app, Mode.BUSINESS)
        prefs.fxImported = false
        prefs.setFx("SAR", 1_000_000L, "2026-01-01", "YER")
    }

    @After fun tearDown() { StorageRefusals.forget(Mode.BUSINESS.key); db.close() }

    @Test fun aRefusedImportLeavesTheFlagUnsetAndTheNextStartImports() {
        val trigger = "CREATE TRIGGER refuse_fx BEFORE INSERT ON fx_rate BEGIN SELECT RAISE(ABORT, 'refused'); END"
        db.openHelper.writableDatabase.execSQL(trigger)
        val seen = mutableListOf<Throwable>()
        // The refusal is attributed to the book that made it, so the case listens on that book's own tag.
        StorageRefusals.listen(Mode.BUSINESS.key) { seen.add(it) }
        val threw = try { store.importFxFromPrefs(prefs); false } catch (_: Exception) { true }
        assertTrue("the refusal is not turned into a normal answer", threw)
        assertFalse("the flag is not written, so the migration is not over", prefs.fxImported)
        assertEquals(1, seen.size)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse_fx")
        assertTrue("the next start imports", store.importFxFromPrefs(prefs))
        assertTrue(prefs.fxImported)
        assertEquals(1_000_000L, store.fxRates()["SAR"])
    }
}
