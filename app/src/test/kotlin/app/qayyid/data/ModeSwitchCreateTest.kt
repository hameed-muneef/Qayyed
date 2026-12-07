package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The first switch to a book that is not on the phone yet. The owner asked for two books and for the switch between them to work after the
 * first run, so the switch MAKES the target (createMode) instead of refusing it, and the book it makes is a real one: its own database,
 * its own key, its own store, and the active mode untouched until the screen moves it. A create that cannot write its key must leave no
 * book behind, because that is what makes the switch refuse with its real message and change nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModeSwitchCreateTest {
    private lateinit var app: QayyidApp

    private fun removeEveryMode() {
        Mode.values().forEach { m ->
            app.closeForSwap(m)
            app.getDatabasePath(m.slot.db).delete()
            File(app.noBackupFilesDir, m.slot.keyFile).delete()
        }
    }

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        removeEveryMode()
    }

    @After fun tearDown() {
        removeEveryMode()
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun aSwitchToAMissingPersonalBookMakesItAndItOpensOnItsOwnFile() {
        assertFalse("the phone starts with the business book only", app.modeExists(Mode.PERSONAL))
        app.createMode(Mode.PERSONAL) // what switchMode does before it opens the target
        assertTrue("the book the switch made must be on disk", app.modeExists(Mode.PERSONAL))
        val opened = app.store(Mode.PERSONAL, create = false) // what switchMode opens next
        assertEquals("the store the switch opens is the new book's own", Mode.PERSONAL, opened.mode)
        assertTrue(opened.snapshot().entries.isEmpty())
        assertTrue("its own key file", File(app.noBackupFilesDir, Mode.PERSONAL.slot.keyFile).exists())
        assertEquals("making a book must not switch by itself: the screen writes the pref", Mode.BUSINESS, app.mode())
    }

    @Test fun theSameHoldsForTheBusinessBookOnAPhoneThatHasOnlyThePersonalOne() {
        app.createMode(Mode.PERSONAL)
        app.writeModePref(Mode.PERSONAL)
        assertEquals(Mode.PERSONAL, app.mode())
        assertFalse("no business book yet", app.modeExists(Mode.BUSINESS))
        app.createMode(Mode.BUSINESS)
        assertTrue(app.modeExists(Mode.BUSINESS))
        assertEquals("the personal book is still the active one until the screen moves it", Mode.PERSONAL, app.mode())
        assertEquals(Mode.BUSINESS, app.store(Mode.BUSINESS, create = false).mode)
    }

    @Test fun aCreateThatCannotWriteItsKeyMakesNoBookSoTheSwitchRefuses() {
        // A directory where the personal key file has to be written: the book cannot be made.
        app.noBackupFilesDir.mkdirs()
        File(app.noBackupFilesDir, Mode.PERSONAL.slot.keyFile).mkdir()
        runCatching { app.createMode(Mode.PERSONAL) }
        assertFalse("a book that could not be made must not look made", app.modeExists(Mode.PERSONAL))
        assertFalse("and no half book is left on disk", app.getDatabasePath(Mode.PERSONAL.slot.db).exists())
        assertEquals(Mode.BUSINESS, app.mode())
    }

    /**
     * Two taps in a row must not make two books, and the second one must not report a failure caused by the first one succeeding. store and
     * createMode are synchronized, so the second call finds the book already there and hands back the same store.
     */
    @Test fun aSecondCreateFindsTheBookTheFirstOneMadeAndSaysNothing() {
        val first = app.createMode(Mode.PERSONAL)
        val second = app.createMode(Mode.PERSONAL) // a second tap arriving after the first finished
        assertEquals("one book, one store", first.mode, second.mode)
        assertTrue(app.modeExists(Mode.PERSONAL))
        assertEquals("still one personal database on disk", 1, app.getDatabasePath(Mode.PERSONAL.slot.db).parentFile!!.listFiles()!!.count { it.name == Mode.PERSONAL.slot.db })
        assertEquals(Mode.BUSINESS, app.mode())
    }

    /**
     * A book that was made but cannot be opened is taken back off the disk: the mode must not look present while every store of it throws,
     * which is how a one-tap switch could strand the phone on the other book for good.
     */
    @Test fun aBookThatCannotBeOpenedIsRemovedInsteadOfLookingLikeAMode() {
        // The database path is a directory, so the file cannot be opened as a book.
        val dbPath = app.getDatabasePath(Mode.PERSONAL.slot.db)
        dbPath.delete(); dbPath.mkdirs()
        val failed = runCatching { app.createMode(Mode.PERSONAL) }
        assertTrue("the create must report the failure, not hand back a store", failed.isFailure)
        assertFalse("and the mode must not look present afterwards", app.modeExists(Mode.PERSONAL))
        assertFalse("the half-made file is gone", dbPath.exists())
        assertEquals(Mode.BUSINESS, app.mode())
        dbPath.delete()
        // the next attempt starts clean: with the cause gone the book is made and opens
        app.createMode(Mode.PERSONAL)
        assertTrue(app.modeExists(Mode.PERSONAL))
        assertEquals(Mode.PERSONAL, app.store(Mode.PERSONAL, create = false).mode)
    }
}
