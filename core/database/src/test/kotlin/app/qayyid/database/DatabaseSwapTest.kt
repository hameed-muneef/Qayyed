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
        DatabaseSwap.swap(tmp.root, "a.db", "s.db")
        assertEquals("new", read("a.db")); assertEquals("old", read("previous-a.db")); assertFalse(File(tmp.root, "a.db-wal").exists())
        DatabaseSwap.deletePrevious(tmp.root, "a.db")
        assertFalse(File(tmp.root, "previous-a.db").exists()); assertFalse(File(tmp.root, "swap.pending").exists())
    }

    @Test fun missingStagedFileChangesNothing() {
        f("a.db", "old")
        try { DatabaseSwap.swap(tmp.root, "a.db", "s.db"); org.junit.Assert.fail() } catch (_: IllegalStateException) { }
        assertEquals("old", read("a.db")); assertFalse(File(tmp.root, "swap.pending").exists())
    }

    @Test fun interruptedSwapIsRolledBackAtStartup() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db") // process "dies" here: marker and previous-* exist, nothing deleted
        assertTrue(DatabaseSwap.recover(tmp.root, "a.db", "s.db"))
        assertEquals("old", read("a.db")); assertFalse(File(tmp.root, "swap.pending").exists())
        assertFalse(File(tmp.root, "previous-a.db").exists())
    }

    @Test fun finishedSwapIsLeftAloneAtStartup() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(tmp.root, "a.db", "s.db"); DatabaseSwap.deletePrevious(tmp.root, "a.db")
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
}
