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
import java.io.IOException

/**
 * A create is all or nothing, and the decision is the OPEN's, not the file's: a database file of non-zero length already reads as present
 * before anything has proved that it opens, so a guard keyed on the file keeps exactly the half-made book it has to take back.
 *
 * The opener is injected ([QayyidApp.openBook]) because Robolectric has neither the AndroidKeyStore nor the SQLCipher native library. The
 * files are real files on the phone's own database path, and the open is the one step that is faked, so the take-back is the real code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModeCreateAtomicTest {
    private lateinit var app: QayyidApp

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Mode.values().forEach { m -> dbFiles(m).forEach { it.delete() } }
    }

    @After fun tearDown() {
        Mode.values().forEach { m -> dbFiles(m).forEach { it.delete() } }
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun dbFiles(m: Mode): List<java.io.File> {
        val path = app.getDatabasePath(m.slot.db)
        return listOf("", "-wal", "-shm", "-journal").map { java.io.File(path.path + it) }
    }

    /** The open writes a real, non-zero database file and its journals, then fails: the state the guard has to take back. */
    private fun openerThatMakesTheBookAndFails(calls: () -> Int) = { c: Context, m: Mode ->
        val path = c.getDatabasePath(m.slot.db)
        path.parentFile?.mkdirs()
        path.writeText("half-made book " + calls())
        java.io.File(path.path + "-wal").writeText("wal")
        java.io.File(path.path + "-shm").writeText("shm")
        throw IOException("cannot open the book that was just made")
    }

    @Test fun aBookThatWasMadeAndDidNotOpenIsTakenBack() {
        var calls = 0
        app.openBook = { c, m -> openerThatMakesTheBookAndFails { ++calls }.invoke(c, m) }
        assertTrue("the file is really there before the open proves anything: modeExists reads it", run {
            // the precondition the old guard got wrong, checked on the same files the open leaves
            val path = app.getDatabasePath(Mode.PERSONAL.slot.db)
            path.parentFile?.mkdirs(); path.writeText("half-made book")
            val present = app.modeExists(Mode.PERSONAL)
            path.delete()
            present
        })
        try { app.createMode(Mode.PERSONAL); fail("a create whose open failed must throw") }
        catch (e: QayyidApp.ModeOpenFailedException) { assertTrue(e.mode == Mode.PERSONAL) }
        val left = dbFiles(Mode.PERSONAL).filter { it.exists() }.map { it.name }
        assertTrue("nothing is left on disk: $left", left.isEmpty())
        assertFalse("and the book does not exist", app.modeExists(Mode.PERSONAL))
        assertTrue("and it is recorded, not silent", app.prefsOf(Mode.PERSONAL).startupFailures.any { it.contains("failed and was taken back") })
    }

    @Test fun theAttemptAfterATakenBackCreateStartsFromNothingAndReachesTheOpenAgain() {
        var calls = 0
        app.openBook = { c, m ->
            calls++
            val path = c.getDatabasePath(m.slot.db)
            path.parentFile?.mkdirs()
            path.writeText("half-made book " + calls)
            throw IOException("open attempt " + calls)
        }
        try { app.createMode(Mode.PERSONAL); fail("the first attempt must throw") } catch (e: QayyidApp.ModeOpenFailedException) { }
        assertFalse("nothing was left for the second attempt to find", dbFiles(Mode.PERSONAL).any { it.exists() })
        try { app.createMode(Mode.PERSONAL); fail("the second attempt must open again, not hand back a cached half state") }
        catch (e: QayyidApp.ModeOpenFailedException) {
            assertTrue("the second attempt reached the open itself: " + (e.cause?.message ?: ""), (e.cause?.message ?: "").contains("open attempt 2"))
        }
        assertTrue("the opener was reached on both attempts: $calls", calls == 2)
        assertFalse("and nothing was left behind", dbFiles(Mode.PERSONAL).any { it.exists() })
    }
}
