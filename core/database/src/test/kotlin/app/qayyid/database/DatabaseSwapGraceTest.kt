package app.qayyid.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * L1 follow-up: the 7-day undo grace is one marker (previous-<db>.grace) for the main file and its -wal, -shm and -journal
 * sidecars together. Plain files and plain JUnit, no Android.
 */
class DatabaseSwapGraceTest {
    private val dir: File = Files.createTempDirectory("swap").toFile().also { it.deleteOnExit() }
    private val week = DatabaseSwap.PREVIOUS_GRACE_MILLIS
    private fun f(n: String, text: String = n) = File(dir, n).also { it.writeText(text) }
    private fun has(n: String) = File(dir, n).exists()
    private fun all(prefix: String) = listOf("", "-wal", "-shm", "-journal").map { prefix + "a.db" + it }
    private fun restoreWithSidecars() {
        f("a.db", "old"); f("a.db-wal", "oldwal"); f("a.db-shm", "oldshm"); f("a.db-journal", "oldjournal"); f("s.db", "new")
        DatabaseSwap.swap(dir, "a.db", "s.db", keyStagedHere = false); DatabaseSwap.finish(dir)
    }
    private fun stamp() = File(dir, "previous-a.db.grace").readText().trim().toLong()

    @Test fun swapMovesTheSidecarsAndWritesOneMarker() {
        val before = System.currentTimeMillis()
        restoreWithSidecars()
        all("previous-").forEach { assertTrue(it, has(it)) }
        assertTrue(stamp() in before..System.currentTimeMillis())
        assertFalse(has("a.db-wal"))
    }

    @Test fun nothingIsDeletedInsideTheGraceEvenIfFileTimesAreAncient() {
        restoreWithSidecars()
        all("previous-").forEach { File(dir, it).setLastModified(1_000L) } // copied, or the clock was wrong: file times lie
        assertFalse(DatabaseSwap.expirePrevious(dir, "a.db", now = stamp() + week - 1))
        all("previous-").forEach { assertTrue(it, has(it)) }
    }

    @Test fun theWholeSetGoesTogetherOnceTheGraceIsOver() {
        restoreWithSidecars()
        assertTrue(DatabaseSwap.expirePrevious(dir, "a.db", now = stamp() + week))
        all("previous-").forEach { assertFalse(it, has(it)) }
        assertFalse(has("previous-a.db.grace"))
    }

    @Test fun oneYoungSidecarDoesNotKeepTheSetAndOneOldFileDoesNotKillIt() {
        restoreWithSidecars()
        File(dir, "previous-a.db-wal").setLastModified(System.currentTimeMillis() + 100 * week) // newer than everything
        File(dir, "previous-a.db").setLastModified(1_000L)                                       // older than everything
        assertFalse(DatabaseSwap.expirePrevious(dir, "a.db", now = stamp() + 1000))
        all("previous-").forEach { assertTrue(it, has(it)) }
        assertTrue(DatabaseSwap.expirePrevious(dir, "a.db", now = stamp() + week + 1))
        all("previous-").forEach { assertFalse(it, has(it)) }
    }

    @Test fun clockGoingBackKeepsTheSet() {
        restoreWithSidecars()
        assertFalse(DatabaseSwap.expirePrevious(dir, "a.db", now = stamp() - 5 * week))
        all("previous-").forEach { assertTrue(it, has(it)) }
    }

    @Test fun setWithoutMarkerFromAnOlderBuildUsesTheNewestFileTime() {
        f("previous-a.db", "old"); f("previous-a.db-wal", "w")
        val t = System.currentTimeMillis()
        File(dir, "previous-a.db").setLastModified(t - 30 * week)
        File(dir, "previous-a.db-wal").setLastModified(t - 1000) // the sidecar is young: the set is young
        assertFalse(DatabaseSwap.expirePrevious(dir, "a.db", now = t))
        assertTrue(has("previous-a.db") && has("previous-a.db-wal"))
        assertTrue(DatabaseSwap.expirePrevious(dir, "a.db", now = t - 1000 + week))
        assertFalse(has("previous-a.db") || has("previous-a.db-wal"))
    }

    @Test fun damagedMarkerFallsBackToFileTimesAndIsCleanedUp() {
        restoreWithSidecars()
        File(dir, "previous-a.db.grace").writeText("not a number")
        assertFalse(DatabaseSwap.expirePrevious(dir, "a.db"))
        assertTrue(has("previous-a.db"))
        assertTrue(DatabaseSwap.expirePrevious(dir, "a.db", now = System.currentTimeMillis() + week + 1000))
        assertFalse(has("previous-a.db") || has("previous-a.db.grace"))
    }

    @Test fun cleanUpInterruptedHalfWayIsFinishedByTheNextCall() {
        restoreWithSidecars()
        val s = stamp()
        File(dir, "previous-a.db-wal").delete(); File(dir, "previous-a.db-shm").delete() // died after deleting two sidecars
        assertTrue(DatabaseSwap.expirePrevious(dir, "a.db", now = s + week))
        all("previous-").forEach { assertFalse(it, has(it)) }
        assertFalse(has("previous-a.db.grace"))
    }

    @Test fun leftoverMarkerWithNoFilesIsRemoved() {
        f("previous-a.db.grace", "123")
        assertFalse(DatabaseSwap.expirePrevious(dir, "a.db"))
        assertFalse(has("previous-a.db.grace"))
    }

    @Test fun secondRestoreMovesTheFirstMarkerAsideAndFinishDropsIt() {
        restoreWithSidecars()
        val first = stamp()
        Thread.sleep(5)
        f("s.db", "new2")
        DatabaseSwap.swap(dir, "a.db", "s.db", keyStagedHere = false)
        assertTrue(has("older-previous-a.db.grace"))
        assertEquals(first, File(dir, "older-previous-a.db.grace").readText().trim().toLong())
        assertTrue(stamp() > first) // the newest undo copy counts from the second restore
        DatabaseSwap.finish(dir)
        assertFalse(has("older-previous-a.db.grace")); assertFalse(has("older-previous-a.db"))
    }

    @Test fun failedSecondRestoreBringsTheFirstMarkerBackAndLeavesNoStrayMarker() {
        restoreWithSidecars()
        val first = stamp()
        Thread.sleep(5)
        f("s.db", "new2")
        DatabaseSwap.swap(dir, "a.db", "s.db", keyStagedHere = false)
        DatabaseSwap.rollback(dir, "a.db") // the new database would not open
        assertEquals(first, stamp())
        assertFalse(has("older-previous-a.db.grace")); assertFalse(has("a.db.grace"))
        assertEquals("new", File(dir, "a.db").readText())
    }

    @Test fun rollbackOfTheOnlyRestoreRemovesItsMarker() {
        f("a.db", "old"); f("s.db", "new")
        DatabaseSwap.swap(dir, "a.db", "s.db", keyStagedHere = false)
        DatabaseSwap.rollback(dir, "a.db")
        assertEquals("old", File(dir, "a.db").readText())
        assertFalse(has("previous-a.db.grace")); assertFalse(has("a.db.grace"))
    }

    @Test fun interruptedSecondRestoreIsRolledBackAtStartupWithTheFirstMarker() {
        restoreWithSidecars()
        val first = stamp()
        Thread.sleep(5)
        f("s.db", "new2")
        DatabaseSwap.swap(dir, "a.db", "s.db", keyStagedHere = false) // process dies here
        assertTrue(DatabaseSwap.recover(dir, "a.db", "s.db"))
        assertEquals(first, stamp())
        assertEquals("new", File(dir, "a.db").readText())
    }

    @Test fun deletePreviousRemovesTheMarkerToo() {
        restoreWithSidecars()
        DatabaseSwap.deletePrevious(dir, "a.db")
        all("previous-").forEach { assertFalse(it, has(it)) }
        assertFalse(has("previous-a.db.grace"))
    }
}
