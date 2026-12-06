package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The two entry points every screen and background caller goes through. [QayyidApp.mode] reads the saved mode and
 * [QayyidApp.prefs] is the active mode's settings: if either is written in terms of the other, the first call recurses
 * until the stack ends. Compile-only checks and the other JVM tests never touch them, so they are pinned here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppModeAccessTest {
    private val app: QayyidApp = ApplicationProvider.getApplicationContext()

    @After fun tearDown() {
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun appModeReadsTheSavedModeWithoutRecursing() {
        assertEquals(Mode.BUSINESS, app.mode())
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().putString("mode", "personal").commit()
        // no personal database on this phone, so the fallback applies; the point is that the call returns at all
        assertEquals(Mode.BUSINESS, app.mode())
    }

    @Test fun theFallbackWritesThePointerSoTheNextLaunchIsQuiet() {
        raw().edit().putString("mode", "personal").commit()
        assertEquals(Mode.BUSINESS, app.mode())
        assertEquals("the pointer is corrected, not just returned around", "business", raw().getString("mode", null))
        // No record is written here: a missing database is not a failure of the book that is open, and the ring must not fill with one
        // line per screen. The pointer is the whole record of this case.
        val recorded = app.prefsOf(Mode.BUSINESS).startupFailures.size
        assertEquals(Mode.BUSINESS, app.mode())
        assertEquals("a second call writes nothing", recorded, app.prefsOf(Mode.BUSINESS).startupFailures.size)
    }

    @Test fun aPersonalModeThatExistsOpensAsPersonal() {
        // One byte at the personal database path is enough for the pointer question this test asks; the encrypted book itself is
        // covered by the instrumented tests.
        val f = app.getDatabasePath(Mode.PERSONAL.slot.db)
        f.parentFile?.mkdirs()
        f.writeBytes(byteArrayOf(1))
        try {
            raw().edit().putString("mode", "personal").commit()
            assertEquals(Mode.PERSONAL, app.mode())
        } finally {
            f.delete()
        }
    }

    private fun raw() = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)

    @Test fun appPrefsReturnsTheActiveModesSettingsWithoutRecursing() {
        assertEquals("system", app.prefs.theme)
        app.prefs.theme = "dark"
        assertEquals("dark", app.prefsOf(Mode.BUSINESS).theme)
    }
}
