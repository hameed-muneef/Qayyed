package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A background run (a reminder, a scheduled backup) must never make a mode, and a mode must never look absent while it is really there.
 * What is pinned here: [QayyidApp.store] and [QayyidApp.db] of a mode that is not on the phone throw and leave nothing behind; a swap
 * marker counts as the mode existing (the next open finishes that restore) while an undo copy alone does not; an abandoned staged
 * restore is discarded with a record; a key file with no database is harmless; and a new personal mode inherits nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModeExistenceTest {
    private lateinit var app: QayyidApp

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        // start from a phone with no personal mode at all
        Mode.values().forEach { m -> app.getDatabasePath(m.slot.db).delete() }
    }

    @After fun tearDown() {
        Mode.values().forEach { m -> app.getDatabasePath(m.slot.db).delete() }
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun aPhoneWithNoPersonalModeHasNoPersonalDatabase() {
        assertFalse(app.modeExists(Mode.PERSONAL))
        assertFalse(app.getDatabasePath(Mode.PERSONAL.slot.db).exists())
    }

    @Test fun theStoreOfAMissingModeThrowsAndCreatesNothing() {
        try { app.store(Mode.PERSONAL); fail("the personal mode was made without the owner asking") }
        catch (e: QayyidApp.ModeMissingException) { assertTrue(e.mode == Mode.PERSONAL) }
        assertFalse(app.modeExists(Mode.PERSONAL))
        assertFalse(app.getDatabasePath(Mode.PERSONAL.slot.db).exists())
        val keyFiles = app.noBackupFilesDir.listFiles()?.map { it.name }.orEmpty()
        assertFalse("no key file was made either: $keyFiles", keyFiles.any { it.contains(Mode.PERSONAL.slot.keyFile) })
    }

    @Test fun theDatabaseOfAMissingModeThrowsAndCreatesNothing() {
        try { app.db(Mode.PERSONAL); fail("opening the personal database made the mode") }
        catch (e: QayyidApp.ModeMissingException) { }
        assertFalse(app.modeExists(Mode.PERSONAL))
    }

    @Test fun anUndoCopyAloneDoesNotMakeTheModeExist() {
        // After "start over", previous-<db> is the old book waiting out its grace period. Counting it as existing would undo the
        // start over and strand the phone on the key screen.
        val dir = app.getDatabasePath(Mode.PERSONAL.slot.db).parentFile!!
        dir.mkdirs()
        java.io.File(dir, "previous-" + Mode.PERSONAL.slot.db).writeText("old")
        try { assertFalse(app.modeExists(Mode.PERSONAL)) } finally { java.io.File(dir, "previous-" + Mode.PERSONAL.slot.db).delete() }
    }

    @Test fun aSwapMarkerMakesTheModeExistBecauseTheNextOpenFinishesThatRestore() {
        val dir = app.getDatabasePath(Mode.PERSONAL.slot.db).parentFile!!
        dir.mkdirs()
        val marker = java.io.File(dir, Mode.PERSONAL.slot.marker)
        marker.writeText("")
        try { assertTrue(app.modeExists(Mode.PERSONAL)) } finally { marker.delete() }
    }

    @Test fun anAbandonedStagedRestoreIsDiscardedWithARecordInsteadOfLookingLikeAMode() {
        val dir = app.getDatabasePath(Mode.PERSONAL.slot.db).parentFile!!
        dir.mkdirs()
        val staged = java.io.File(dir, Mode.PERSONAL.slot.staging)
        val stagedKey = Mode.PERSONAL.slot.companion(app.noBackupFilesDir).staged
        staged.writeText("staged")
        stagedKey.writeText("key")
        try {
            try { app.store(Mode.PERSONAL); fail("an abandoned staged restore must not open as a mode") }
            catch (e: QayyidApp.ModeMissingException) { }
            assertFalse("the abandoned staged database is gone", staged.exists())
            assertFalse("and its staged key", stagedKey.exists())
            assertTrue("and it is recorded, not silent", app.prefsOf(Mode.PERSONAL).startupFailures.any { it.contains("abandoned staged restore") })
            assertFalse(app.modeExists(Mode.PERSONAL))
        } finally { staged.delete(); stagedKey.delete() }
    }

    @Test fun aKeyFileWithoutADatabaseIsHarmless() {
        // stage() of a personal restore makes the key before any database exists. If that restore is abandoned, the key file is left
        // alone: it is not a mode, it opens nothing, and the missing-key rule only fires when a database exists.
        val key = Mode.PERSONAL.slot.companion(app.noBackupFilesDir).active
        key.parentFile?.mkdirs()
        key.writeText("key-with-no-book")
        try {
            assertFalse(app.modeExists(Mode.PERSONAL))
            try { app.store(Mode.PERSONAL); fail("a key file alone must not open a mode") } catch (e: QayyidApp.ModeMissingException) { }
            assertTrue("the key file is left where it was, not deleted behind the owner's back", key.exists())
            assertFalse(app.getDatabasePath(Mode.PERSONAL.slot.db).exists())
        } finally { key.delete() }
    }

    @Test fun anOrdinaryAbandonedStagedRestoreIsRecordedEvenThoughItStagesNoKey() {
        // Only a lost-key recovery stages a key. An ordinary restore that never committed stages the database alone, and it must be
        // recorded just the same, not deleted silently.
        val dir = app.getDatabasePath(Mode.PERSONAL.slot.db).parentFile!!
        dir.mkdirs()
        val staged = java.io.File(dir, Mode.PERSONAL.slot.staging)
        staged.writeText("staged")
        try {
            try { app.store(Mode.PERSONAL); fail("an abandoned staged restore must not open as a mode") }
            catch (e: QayyidApp.ModeMissingException) { }
            assertTrue("the ordinary abandonment is recorded too", app.prefsOf(Mode.PERSONAL).startupFailures.any { it.contains("abandoned staged restore") })
            assertFalse(staged.exists())
        } finally { staged.delete() }
    }

    @Test fun aModeWhoseCompletionFailsFallsBackForThisLaunchAndStillThrowsOnItsOwnStore() {
        // A restore completion that keeps failing (here: the staged key cannot be moved) must not crash the app at launch, and must not let
        // the owner write into the business book in its place.
        val dir = app.getDatabasePath(Mode.PERSONAL.slot.db).parentFile!!
        dir.mkdirs()
        val marker = java.io.File(dir, Mode.PERSONAL.slot.marker)
        val staged = java.io.File(dir, Mode.PERSONAL.slot.staging)
        val companion = Mode.PERSONAL.slot.companion(app.noBackupFilesDir)
        marker.writeText("")
        staged.writeText("staged")
        companion.staged.parentFile?.mkdirs()
        companion.staged.writeText("key")
        companion.active.mkdirs() // the key cannot be moved onto a directory: the completion fails
        try {
            var firstFailure: QayyidApp.ModeOpenFailedException? = null
            try { app.store(Mode.PERSONAL); fail("a failing completion must throw, not open") } catch (e: QayyidApp.ModeMissingException) { fail("wrong refusal") } catch (e: QayyidApp.ModeOpenFailedException) {
                firstFailure = e
            }
            assertTrue("the FIRST failure already carries its mode and its cause, so the screen names the failing book",
                firstFailure != null && firstFailure.mode == Mode.PERSONAL &&
                    (firstFailure.cause as? app.qayyid.database.SwapIncompleteException) != null)
            assertTrue("the failure is recorded against the mode",
                app.prefsOf(Mode.PERSONAL).startupFailures.any { it.contains("restore completion FAILED") })
            raw().edit().putString("mode", "personal").commit()
            assertEquals("the app still opens, in business", Mode.BUSINESS, app.mode())
            assertEquals("the saved pointer is untouched, so the next launch reads personal again and retries the completion",
                "personal", raw().getString("mode", null))
            val lines = app.prefsOf(Mode.BUSINESS).startupFailures
            // That line is store()'s, not mode()'s: mode() writes no record (the ring is install-level and ten lines long).
            assertTrue("and the record says it was not opened, never that it was repaired",
                lines.any { it.contains("was not opened this launch") })
            val countAfterFirst = lines.size
            app.mode(); app.mode()
            assertEquals("mode() is read from every screen: the fallback is recorded once per mode per launch", countAfterFirst, app.prefsOf(Mode.BUSINESS).startupFailures.size)
            // modeExists does not lie: the mode's own store still throws, so nothing can be written into the business book in its place
            var first: QayyidApp.ModeOpenFailedException? = null
            try { app.store(Mode.PERSONAL); fail("store(personal) must keep throwing in this run") } catch (e: QayyidApp.ModeOpenFailedException) { first = e }
            val second = try { app.store(Mode.PERSONAL); null } catch (e: QayyidApp.ModeOpenFailedException) { e }
            assertTrue("store() rethrows the same failure the launch classified, wrapped with the mode it belongs to",
                first != null && second != null && first.mode == Mode.PERSONAL && second.mode == Mode.PERSONAL && first.cause === second.cause)
            assertEquals("and it does not run the completion again or log another line", countAfterFirst, app.prefsOf(Mode.BUSINESS).startupFailures.size)
            assertEquals("nor a second line against the mode",
                1, app.prefsOf(Mode.PERSONAL).startupFailures.count { it.contains("restore completion FAILED") })
            assertTrue("the marker, the staged database and the staged key are all still there for the next launch",
                marker.exists() && staged.exists() && companion.staged.exists())
            // The retry the screen offers: the obstacle is gone, so the next attempt finishes the completion instead of giving up again.
            companion.active.delete()
            app.retryUnopenable(Mode.PERSONAL)
            try { app.store(Mode.PERSONAL) } catch (_: Exception) {
                // The staged key in this test is not a real wrapped key, so opening the book can fail after the completion; what this asserts
                // is that the completion itself ran again, which is the file state below.
            }
            assertFalse("the retry finished the completion: the marker is gone", marker.exists())
            assertFalse("and the staged copy moved in", staged.exists())
            assertTrue("the mode has its database now", java.io.File(dir, Mode.PERSONAL.slot.db).exists())
        } finally {
            marker.delete(); staged.delete(); companion.staged.delete(); companion.active.delete()
            raw().edit().remove("mode").commit()
        }
    }

    private fun raw() = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)

    @Test fun thePersonalModeStartsWithAutomaticBackupOffAndNoFolder() {
        // nothing is inherited: the business switch and folder are not copied, and the personal ones read as off and none
        app.prefsOf(Mode.BUSINESS).autoBackupOn = true
        app.prefsOf(Mode.BUSINESS).autoBackupTree = "content://business/tree"
        assertFalse(app.prefsOf(Mode.PERSONAL).autoBackupOn)
        assertTrue(app.prefsOf(Mode.PERSONAL).autoBackupTree == null)
    }
}
