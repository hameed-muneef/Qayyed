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

    @Test fun appPrefsReturnsTheActiveModesSettingsWithoutRecursing() {
        assertEquals("system", app.prefs.theme)
        app.prefs.theme = "dark"
        assertEquals("dark", app.prefsOf(Mode.BUSINESS).theme)
    }
}
