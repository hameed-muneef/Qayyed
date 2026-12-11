package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test fun aLaunchNeverRewritesTheSavedModeAndRecordsTheMissingBook() {
        raw().edit().putString("mode", "personal").commit()
        // The saved book is not on the phone: the app opens business only so a screen can be drawn.
        assertEquals(Mode.BUSINESS, app.mode())
        assertEquals("the launch leaves the pointer alone", "personal", raw().getString("mode", null))
        val missing = app.fallback
        assertNotNull("the missing book is recorded so a screen can name it", missing)
        assertEquals(Mode.PERSONAL, missing!!.saved)
        assertFalse("a file that is simply not there is not an unreadable one", missing.unreadable)
        // A second call changes nothing and writes no failure line per screen.
        val recorded = app.prefsOf(Mode.BUSINESS).startupFailures.size
        assertEquals(Mode.BUSINESS, app.mode())
        assertEquals("personal", raw().getString("mode", null))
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
