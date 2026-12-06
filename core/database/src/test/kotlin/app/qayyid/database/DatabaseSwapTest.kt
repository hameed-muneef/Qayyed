package app.qayyid.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Plain files stand in for the database files: the swap logic does not care what is inside. */
class DatabaseSwapTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun f(n: String, text: String) = File(tmp.root, n).also { it.writeText(text) }
    private fun read(n: String) = File(tmp.root, n).readText()

    @Test fun swapReplacesAndKeepsPreviousUntilDeleted() {
        f("a.db", "old"); f("a.db-wal", "oldwal"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false)
        assertEquals("new", read("a.db")); assertEquals("old", read("previous-a.db")); assertFalse(File(tmp.root, "a.db-wal").exists())
        DatabaseSwap.deletePrevious(tmp.root, "a.db")
        assertFalse(File(tmp.root, "previous-a.db").exists()); assertFalse(File(tmp.root, "swap.pending").exists())
    }

    @Test fun missingStagedFileChangesNothing() {
        f("a.db", "old")
        try { DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false); org.junit.Assert.fail() } catch (_: IllegalStateException) { }
        assertEquals("old", read("a.db")); assertFalse(File(tmp.root, "swap.pending").exists())
    }

    @Test fun interruptedSwapIsRolledBackAtStartup() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false) // process "dies" here: marker and previous-* exist, nothing deleted
        assertTrue(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("old", read("a.db")); assertFalse(File(tmp.root, "swap.pending").exists())
        assertFalse(File(tmp.root, "previous-a.db").exists())
    }

    @Test fun finishedSwapIsLeftAloneAtStartup() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false); DatabaseSwap.deletePrevious(tmp.root, "a.db")
        assertFalse(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("new", read("a.db"))
    }

    @Test fun activeMissingButPreviousPresentIsRestored() {
        f("previous-a.db", "old")
        assertTrue(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("old", read("a.db"))
    }

    @Test fun abandonedStagingIsRemoved() {
        f("a.db", "cur"); f("s.db", "half"); f("s.db-wal", "w")
        assertFalse(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertFalse(File(tmp.root, "s.db").exists()); assertFalse(File(tmp.root, "s.db-wal").exists()); assertEquals("cur", read("a.db"))
    }

    @Test fun previousFilesAreKeptForTheGracePeriod() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false)
        val prev = File(tmp.root, "previous-a.db")
        assertTrue(prev.exists())
        // A restore that just succeeded keeps the old files: the next check must not delete them yet.
        assertFalse(DatabaseSwap.expirePrevious(tmp.root, "a.db", now = prev.lastModified() + 60_000L))
        assertTrue(prev.exists())
        // Once the grace period is over the replaced files go.
        assertTrue(DatabaseSwap.expirePrevious(tmp.root, "a.db", now = prev.lastModified() + DatabaseSwap.PREVIOUS_GRACE_MILLIS))
        assertFalse(prev.exists())
        assertFalse(DatabaseSwap.expirePrevious(tmp.root, "a.db"))
    }

    @Test fun startupRecoveryExpiresOnlyPreviousFilesOlderThanTheGrace() {
        f("a.db", "cur"); f("previous-a.db", "old")
        val prev = File(tmp.root, "previous-a.db")
        assertFalse(DatabaseSwap.recover(tmp.root, "a.db", "s.db", now = prev.lastModified() + 60_000L))
        assertTrue(prev.exists())
        assertFalse(DatabaseSwap.recover(tmp.root, "a.db", "s.db", now = prev.lastModified() + DatabaseSwap.PREVIOUS_GRACE_MILLIS))
        assertFalse(prev.exists())
        assertEquals("cur", read("a.db"))
    }

    @Test fun finishedRestoreIsNotRolledBackAtNextStart() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false)
        DatabaseSwap.finish(tmp.root)
        DatabaseSwap.expirePrevious(tmp.root, "a.db")
        assertTrue(File(tmp.root, "previous-a.db").exists())
        assertFalse(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("new", read("a.db")); assertTrue(File(tmp.root, "previous-a.db").exists())
    }

    @Test fun unfinishedRestoreIsStillRolledBackAtNextStart() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false)
        assertTrue(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("old", read("a.db"))
    }

    @Test fun graceCountsFromTheRestoreNotFromTheOldFilesAge() {
        f("a.db", "old"); f("s.db", "new")
        File(tmp.root, "a.db").setLastModified(System.currentTimeMillis() - 90L * 24 * 3600 * 1000)
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false); DatabaseSwap.finish(tmp.root)
        assertFalse(DatabaseSwap.expirePrevious(tmp.root, "a.db"))
        assertTrue(File(tmp.root, "previous-a.db").exists())
    }

    @Test fun secondRestoreKeepsTheFirstUndoCopyUntilItIsVerified() {
        f("a.db", "v1"); f("s.db", "v2")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false); DatabaseSwap.finish(tmp.root) // first restore done: previous = v1
        f("s.db", "v3")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false) // second restore, not verified yet
        assertEquals("v3", read("a.db")); assertEquals("v2", read("previous-a.db")); assertEquals("v1", read("older-previous-a.db"))
        DatabaseSwap.finish(tmp.root) // verified: the first undo copy goes, the newest stays
        assertFalse(File(tmp.root, "older-previous-a.db").exists()); assertEquals("v2", read("previous-a.db"))
    }

    @Test fun failedSecondRestoreBringsTheFirstUndoCopyBack() {
        f("a.db", "v1"); f("s.db", "v2")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false); DatabaseSwap.finish(tmp.root)
        f("s.db", "v3")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false)
        DatabaseSwap.rollback(tmp.root, "a.db") // the new database would not open
        assertEquals("v2", read("a.db")); assertEquals("v1", read("previous-a.db")); assertFalse(File(tmp.root, "older-previous-a.db").exists())
    }

    @Test fun interruptedSecondRestoreIsRolledBackAtStartupWithTheOldUndoCopy() {
        f("a.db", "v1"); f("s.db", "v2")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false); DatabaseSwap.finish(tmp.root)
        f("s.db", "v3")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db", keyStagedHere = false) // process dies here
        assertTrue(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("v2", read("a.db")); assertEquals("v1", read("previous-a.db"))
    }
}
