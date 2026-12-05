package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A background run (a reminder, a scheduled backup) must never make a mode. The only creator is [QayyidApp.createMode], on the
 * owner's own action. These check the two guards a background caller meets: [QayyidApp.store] and [QayyidApp.db] of a mode that
 * is not on the phone throw and leave nothing behind, and the first-entry prompt is offered once and only on first entry.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModeCreationTest {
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

    @Test fun thePersonalModeStartsWithAutomaticBackupOffAndNoFolder() {
        // nothing is inherited: the business switch and folder are not copied, and the personal ones read as off and none
        app.prefsOf(Mode.BUSINESS).autoBackupOn = true
        app.prefsOf(Mode.BUSINESS).autoBackupTree = "content://business/tree"
        assertFalse(app.prefsOf(Mode.PERSONAL).autoBackupOn)
        assertTrue(app.prefsOf(Mode.PERSONAL).autoBackupTree == null)
    }
}
