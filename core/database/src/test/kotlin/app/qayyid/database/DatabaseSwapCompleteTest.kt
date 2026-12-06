package app.qayyid.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The file states an interrupted restore can leave behind, with no encryption involved: these are the cases that decide whether a
 * restore's data is finished, rolled back, or (before this test) deleted. The encrypted end-to-end case stays instrumented.
 */
class DatabaseSwapCompleteTest {
    @get:Rule val tmp = TemporaryFolder()

    private val db = "qayyid-personal.db"
    private val staging = "qayyid-personal-staging.db"
    private val marker = DatabaseSwap.markerFor(db)

    private fun put(f: File, text: String): File = f.also { it.writeText(text) }
    private fun read(f: File) = f.readText()

    @Test fun aSwapKilledAfterTheMarkerAndBeforeAnyRenameFinishesInsteadOfDeletingTheOnlyCopy() {
        val dir = tmp.newFolder()
        put(File(dir, staging), "restored")
        put(File(dir, "$staging-wal"), "restored-wal")
        put(File(dir, marker), "") // written, nothing moved: no active file (the mode was new), no undo copy
        assertTrue("the recovery reports that it put files in order", DatabaseSwap.recover(dir, db, staging, marker = marker))
        assertEquals("the restored data is in place", "restored", read(File(dir, db)))
        assertEquals("and its -wal came with it", "restored-wal", read(File(dir, "$db-wal")))
        assertFalse("the scratch copy is gone because it was moved, not because it was deleted", File(dir, staging).exists())
        assertFalse(File(dir, marker).exists())
    }

    @Test fun aStagedKeyMovesInWithTheDatabaseItBelongsTo() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, staging), "restored")
        put(companion.staged, "new-key")
        put(File(dir, marker), "")
        assertTrue(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("restored", read(File(dir, db)))
        assertEquals("the staged key is the key of the restored book", "new-key", read(companion.active))
        assertFalse(companion.staged.exists())
    }

    @Test fun aFailedCompletionDeletesNothingAndLeavesTheMarkerSoTheNextStartRetries() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, staging), "restored")
        put(companion.staged, "new-key")
        put(File(dir, marker), "")
        companion.active.mkdirs() // the key cannot be moved onto a directory: the completion fails part way
        val threw = try { DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker); false } catch (_: Exception) { true }
        assertTrue("the completion is reported as a failure", threw)
        assertTrue("the staged key survives: it is the only key for the restored book", companion.staged.exists())
        assertTrue("the staged database survives", File(dir, staging).exists())
        assertTrue("the marker stays, so the next start tries the completion again", File(dir, marker).exists())
    }

    @Test fun completeDeletesTheMarkerAndALaterRecoverLeavesTheActiveKeyAlone() {
        // complete() itself must clear the marker, not recover() after it. Otherwise a death between the main file moving and the marker
        // going would leave marker + active + no undo copy, and the next start's rollback branch would replace the restored book's key.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, staging), "restored")
        put(companion.staged, "new-key")
        put(File(dir, marker), "")
        DatabaseSwap.complete(dir, db, staging, companion, marker)
        assertEquals("restored", read(File(dir, db)))
        assertEquals("new-key", read(companion.active))
        assertFalse("complete() itself deleted the marker", File(dir, marker).exists())
        assertFalse("the staged key was moved, not copied", companion.staged.exists())
        // A later recover() over the finished state is a no-op: no rollback, no second key, nothing re-created.
        DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker)
        assertEquals("the active key is still the restored one", "new-key", read(companion.active))
        assertFalse(File(dir, marker).exists())
        assertFalse("the undo copy was never made", File(keys, "previous-db_key.personal.bin").exists())
        assertEquals("restored", read(File(dir, db)))
    }

    @Test fun anUnfinishedRestoreIsItsOwnProblemKind() {
        assertEquals(DbKeyProblem.UNFINISHED_RESTORE, DbKeyProblem.classify(SwapIncompleteException("x")))
        assertEquals("found through a wrapper, the way store() carries it",
            DbKeyProblem.UNFINISHED_RESTORE, DbKeyProblem.classify(RuntimeException("store", SwapIncompleteException("x"))))
    }

    @Test fun aFinishedSwapWhoseMarkerWasLeftBehindIsNotRolledBack() {
        // The state a failed marker delete leaves: marker, active main file, NO staged file, the restored key in place, a previous key present.
        // Rolling back here would delete the restored book's key and put the previous one under a book it cannot open.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored")
        put(File(dir, marker), "")
        put(companion.active, "new-key")
        put(companion.previous, "old-key")
        assertFalse("nothing is rolled back", DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the restored book is still the active one", "restored", read(File(dir, db)))
        assertEquals("its key is still the active key", "new-key", read(companion.active))
        assertEquals("the previous key was not put back", "old-key", read(companion.previous))
        assertFalse("the marker is cleared", File(dir, marker).exists())
        assertFalse("no undo copy was invented", File(dir, "previous-$db").exists())
    }

    @Test fun aFinishWhoseMarkerCannotBeClearedDropsTheUndoCopySoTheNextStartCannotRollBack() {
        // finish() is the only place the marker is cleared on the ordinary restore path. If that delete fails while the undo copy is still
        // there, the next start sees marker + active + previous and takes the ROLLBACK branch, which deletes the book the restore just put in
        // place. So a failed delete must drop the undo copy and report the failure, leaving the finished shape the next start can clear.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored")
        put(File(dir, "previous-$db"), "old")
        put(companion.active, "new-key"); put(companion.previous, "old-key")
        File(dir, marker).mkdirs(); File(File(dir, marker), "x").writeText("") // delete() cannot remove a non-empty directory
        val threw = try { DatabaseSwap.finish(dir, companion, marker, "older-previous-$db"); false } catch (_: Exception) { true }
        assertTrue("finish() reports that it could not clear the marker", threw)
        assertFalse("the undo copy is dropped, so the next start has nothing to roll back to", File(dir, "previous-$db").exists())
        assertFalse("and its key goes with it", companion.previous.exists())
        assertEquals("the restored book is untouched", "restored", read(File(dir, db)))
        File(File(dir, marker), "x").delete(); File(dir, marker).delete() // the blocker is gone: the marker can be cleared again
        assertFalse("the next start does not roll back", DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the restored book is still the active one", "restored", read(File(dir, db)))
        assertEquals("its key is still the active key", "new-key", read(companion.active))
    }

    @Test fun aFinishThatCouldNotClearItsMarkerSaysTheRestoreItselfFinished() {
        // The screen has to tell a restore that IS in place from one that failed: the type is the same either way, so the flag carries it.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored")
        File(dir, marker).mkdirs(); File(File(dir, marker), "x").writeText("") // delete() cannot remove a non-empty directory
        val e: SwapIncompleteException? = try { DatabaseSwap.finish(dir, companion, marker, "older-previous-$db"); null } catch (x: SwapIncompleteException) { x }
        assertTrue("finish() failed as expected", e != null)
        assertTrue("the restored files are in place, so the restore itself finished", e!!.restoreFinished)
        assertFalse("and the flag is off when nothing was finished", SwapIncompleteException("cannot complete the swap: $db").restoreFinished)
        File(File(dir, marker), "x").delete(); File(dir, marker).delete()
    }

    @Test fun aFinishedSwapWhoseMarkerCannotBeClearedFailsAndStillDoesNotRollBack() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored")
        File(dir, marker).mkdirs(); File(File(dir, marker), "x").writeText("")
        put(companion.active, "new-key"); put(companion.previous, "old-key")
        val threw = try { DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker); false } catch (_: Exception) { true }
        assertTrue("a marker that cannot be cleared is reported, not swallowed", threw)
        assertEquals("the restored book's key is untouched", "new-key", read(companion.active))
        assertEquals("restored", read(File(dir, db)))
    }

    @Test fun aFreshModeSwapKilledBeforeFinishKeepsTheRestoredKey() {
        // What this covers: swap() RETURNED and finish() never ran. It does not cover the ordering inside swap(), because it runs swap() to
        // completion, so it passes under either ordering. The ordering itself is covered by the mid-swap tests above, which build the state
        // directly.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, staging), "new")
        put(companion.staged, "new-key")
        DatabaseSwap.swap(dir, db, staging, companion = companion, marker = marker, keyStagedHere = true)
        assertEquals("new", read(File(dir, db)))
        assertEquals("the key moved in with the database", "new-key", read(companion.active))
        assertTrue("the process died before finish(): the marker is still there", File(dir, marker).exists())
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the restored book is still the active one", "new", read(File(dir, db)))
        assertEquals("and its key is untouched", "new-key", read(companion.active))
        assertFalse("the marker is cleared", File(dir, marker).exists())
    }

    @Test fun anOrdinaryRestoreNeverMovesALeftoverStagedKeyAndAFailedOneLeavesIt() {
        // A leftover staged key is not this restore's, so swap() must not move it: intent is false on the ordinary path. The failure lands after
        // staging started (the -journal move aside cannot land), and the leftover must still be there afterwards: it is the only key that opens
        // the book already on disk, so nothing may destroy it before a restore has succeeded.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "old"); put(File(dir, staging), "new")
        put(companion.active, "old-key"); put(companion.staged, "leftover-key") // left by an earlier restore, not this one
        put(File(dir, "previous-$db"), "undo-main"); put(File(dir, "previous-$db-wal"), "undo-wal")
        File(dir, "previous-$db-journal").mkdirs(); File(File(dir, "previous-$db-journal"), "blocker").writeText("x")
        File(dir, "older-previous-$db-journal").mkdirs(); File(File(dir, "older-previous-$db-journal"), "blocker").writeText("x")
        val threw = try { DatabaseSwap.swap(dir, db, staging, companion = companion, marker = marker, keyStagedHere = false); false } catch (_: Exception) { true }
        assertTrue("swap() reports the failure", threw)
        assertEquals("the leftover staged key is untouched", "leftover-key", read(companion.staged))
        assertEquals("the active key is untouched", "old-key", read(companion.active))
        assertFalse("and it was never moved aside", companion.previous.exists())
        assertEquals("the old book is back", "old", read(File(dir, db)))
    }

    @Test fun anOrdinaryRestoreThatSucceedsLeavesTheLeftoverGoneAndTheFreshKeyInPlace() {
        // The same leftover, with a restore that finishes: the fresh active key is what the app wrote, and the leftover is dropped by the clean-up
        // that runs after the active key is in place (keptStagedKey reads false then).
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "old"); put(File(dir, staging), "new")
        put(companion.active, "fresh-key"); put(companion.staged, "leftover-key")
        DatabaseSwap.swap(dir, db, staging, companion = companion, marker = marker, keyStagedHere = false)
        assertEquals("the restored book is in place", "new", read(File(dir, db)))
        assertEquals("the app's own key never moved", "fresh-key", read(companion.active))
        assertFalse("the leftover was never moved over it", companion.previous.exists())
        // The app opens the restored book and calls finish(), which clears the marker; the next launch's recover() is then clean-up only.
        DatabaseSwap.finish(dir, companion, marker)
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("new", read(File(dir, db)))
        assertEquals("fresh-key", read(companion.active))
        assertFalse("the leftover is gone once the active key is in place", companion.staged.exists())
    }

    @Test fun aStagedKeyIsKeptOnlyWhenTheDatabaseIsThereAndItsKeyIsNot() {
        // No marker, active database present, active key absent, staged key present: the staged key is the only key that opens the restored book,
        // so the clean-up keeps it for a human instead of deleting it. The abandoned staged restore (no active database) is the other side of the
        // guard: there the key is orphaned and still goes.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored"); put(companion.staged, "new-key")
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the only key that opens the book is still there", "new-key", read(companion.staged))
        assertFalse("no active key was invented", companion.active.exists())
        assertEquals("restored", read(File(dir, db)))
    }

    @Test fun aDeathBetweenTheKeyMoveAndTheDatabaseMoveIsFinished() {
        // The key is in place, the staged database is the only copy, and nothing was set aside: the swap must be finished, not undone.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, staging), "new"); put(File(dir, marker), "key-new")
        put(companion.active, "new-key")
        assertTrue("the swap is finished, and says so", DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("new", read(File(dir, db)))
        assertFalse("the staged copy moved in", File(dir, staging).exists())
        assertEquals("the key stays", "new-key", read(companion.active))
        assertFalse(companion.staged.exists())
        assertFalse(File(dir, marker).exists())
    }

    @Test fun aDatabaseMoveThatFailsInsideSwapIsUndoneAndLeavesTheOldBook() {
        // The failure has to land AFTER a database file has moved, or the catch's undo of a database file never runs. swap() runs in this order:
        // marker, earlier previous-* to older-*, earlier undo key to older-, marker flag, the active files set aside, grace stamp, the keys, the
        // staged sidecars, the staged main file. What can be made to fail with the filesystem alone is the move-aside of an EARLIER undo copy: a
        // non-empty directory at both the previous- and the older- name cannot be renamed (a directory alone would just be moved out of the way).
        // So the undo copy's main file and -wal move aside, its -journal fails, and the catch has to put both back. The active book's own
        // move-aside cannot be failed this way: its destinations were cleared by the first loop.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "old"); put(File(dir, staging), "new")
        put(File(dir, "previous-$db"), "undo-main"); put(File(dir, "previous-$db-wal"), "undo-wal")
        File(dir, "previous-$db-journal").mkdirs(); File(File(dir, "previous-$db-journal"), "blocker").writeText("x")
        File(dir, "older-previous-$db-journal").mkdirs(); File(File(dir, "older-previous-$db-journal"), "blocker").writeText("x")
        put(companion.active, "old-key"); put(companion.staged, "new-key")
        val threw = try { DatabaseSwap.swap(dir, db, staging, companion = companion, marker = marker, keyStagedHere = true); false } catch (_: Exception) { true }
        assertTrue("swap() reports the failure", threw)
        assertEquals("the undo copy's main file is back, with its contents", "undo-main", read(File(dir, "previous-$db")))
        assertEquals("the undo copy's -wal is back, with its contents", "undo-wal", read(File(dir, "previous-$db-wal")))
        assertFalse("nothing was left at the older names", File(dir, "older-previous-$db").exists())
        assertTrue("the blocked destination is still the directory this test made", File(File(dir, "previous-$db-journal"), "blocker").exists())
        assertEquals("the active book was never touched", "old", read(File(dir, db)))
        assertEquals("the staged database is still the only new data", "new", read(File(dir, staging)))
        assertEquals("the old key is where it started", "old-key", read(companion.active))
        assertEquals("the staged key is where it started", "new-key", read(companion.staged))
        assertFalse("swap() cleared its marker on a clean undo", File(dir, marker).exists())
        // The undo runs newest-first, so -wal is put back before the main file. Both end at the same names with the same contents either way,
        // so this test does NOT observe the order and it is recorded as unobserved rather than implied: observing it needs a seam in production
        // code, which this project does not allow.
        // The next launch: nothing is pending, so the scratch copy and its key go and both the old book and its undo copy stay.
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertFalse(File(dir, staging).exists())
        assertFalse(companion.staged.exists())
        assertEquals("old", read(File(dir, db)))
        assertEquals("old-key", read(companion.active))
        assertEquals("undo-main", read(File(dir, "previous-$db")))
    }

    @Test fun anUpgradeFromTheOldOrderingFinishesWithTheStagedKeyMovedIn() {
        // An install that died mid-swap under the old ordering (database files first, key after) and then upgraded: the database is in place,
        // the key that opens it is still under the staged name. The finished branch must move it in, not clear the marker and leave no key.
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored"); put(File(dir, marker), "key-new")
        put(companion.staged, "new-key")
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the key that opens the restored book is now the active key", "new-key", read(companion.active))
        assertFalse("it was moved, not copied and deleted", companion.staged.exists())
        assertEquals("restored", read(File(dir, db)))
        assertFalse(File(dir, marker).exists())
    }

    @Test fun anUpgradeWithBothKeysPresentNeverOverwritesTheActiveKey() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored"); put(File(dir, marker), "key")
        put(companion.active, "active-key"); put(companion.staged, "other-key")
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the active key is left alone", "active-key", read(companion.active))
        assertFalse("and it was not moved aside either", companion.previous.exists())
        assertFalse(File(dir, marker).exists())
    }

    @Test fun aFinishedSwapWithAReadableKeyFlagIsNotRolledBack() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored"); put(File(dir, marker), "key")
        put(companion.active, "new-key"); put(companion.previous, "old-key")
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the restored book keeps its own key", "new-key", read(companion.active))
        assertEquals("old-key", read(companion.previous))
        assertFalse("and the marker is cleared", File(dir, marker).exists())
    }

    @Test fun aFinishedLostKeyRecoveryWithItsKeyNewFlagIsNotRolledBack() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, db), "restored"); put(File(dir, marker), "key-new")
        put(companion.active, "new-key")
        assertFalse(DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker))
        assertEquals("the key the recovery made stays the active key", "new-key", read(companion.active))
        assertFalse("it is not moved back out to the staged name", companion.staged.exists())
        assertFalse(File(dir, marker).exists())
    }

    @Test fun aMarkerThatCannotBeDeletedFailsTheCompletionAndLeavesTheKeyInPlace() {
        val dir = tmp.newFolder(); val keys = tmp.newFolder()
        val companion = DatabaseSwap.Companion(File(keys, "db_key.personal.bin"), File(keys, "db_key.personal.new"), File(keys, "previous-db_key.personal.bin"))
        put(File(dir, staging), "restored")
        put(companion.staged, "new-key")
        // A NON-EMPTY directory at the marker path: File.delete() removes an empty one, so this is what a delete() that really fails looks like.
        File(dir, marker).mkdirs()
        File(File(dir, marker), "x").writeText("")
        val threw = try { DatabaseSwap.complete(dir, db, staging, companion, marker); false } catch (_: Exception) { true }
        assertTrue("a completion that cannot clear the marker is a failure, not a success", threw)
        assertEquals("the key that was already moved stays where it is", "new-key", read(companion.active))
        assertEquals("restored", read(File(dir, db)))
        assertTrue("the marker is still there, so the next launch retries the completion", File(dir, marker).exists())
        // The next launch: the marker is an unreadable directory, so recover() must fail again rather than treat this as finished.
        val again = try { DatabaseSwap.recover(dir, db, staging, companion = companion, marker = marker); false } catch (_: Exception) { true }
        assertTrue("and the next launch fails the same way instead of guessing", again)
        assertEquals("new-key", read(companion.active))
    }

    @Test fun aSidecarFailureLeavesTheMainFileUnmovedAndTheNextAttemptCompletes() {
        val dir = tmp.newFolder()
        put(File(dir, staging), "restored")
        put(File(dir, "$staging-wal"), "restored-wal")
        put(File(dir, marker), "")
        File(dir, "$db-wal").mkdirs() // the destination sidecar cannot be written: the completion fails after moving the key (none here)
        val threw = try { DatabaseSwap.recover(dir, db, staging, marker = marker); false } catch (_: Exception) { true }
        assertTrue("the completion is reported as a failure", threw)
        assertFalse("the main file did not move, so 'active exists' still means 'not finished'", File(dir, db).exists())
        assertTrue(File(dir, staging).exists())
        assertTrue(File(dir, "$staging-wal").exists())
        assertTrue("the marker stays for the next attempt", File(dir, marker).exists())
        File(dir, "$db-wal").delete()
        assertTrue(DatabaseSwap.recover(dir, db, staging, marker = marker))
        assertEquals("restored", read(File(dir, db)))
        assertEquals("restored-wal", read(File(dir, "$db-wal")))
        assertFalse(File(dir, marker).exists())
    }

    @Test fun aSwapKilledAfterTheOldFilesWereSetAsideIsRolledBackAndTheStagedCopyIsNotKept() {
        val dir = tmp.newFolder()
        put(File(dir, "previous-$db"), "old")
        put(File(dir, staging), "restored")
        put(File(dir, marker), "")
        assertTrue(DatabaseSwap.recover(dir, db, staging, marker = marker))
        assertEquals("the book the owner had is back", "old", read(File(dir, db)))
        assertFalse(File(dir, staging).exists())
        assertFalse(File(dir, marker).exists())
    }

    @Test fun anUndoCopyAloneIsRolledBackOnlyWhenTheActiveFileIsGone() {
        val dir = tmp.newFolder()
        put(File(dir, "previous-$db"), "old")
        assertTrue(DatabaseSwap.recover(dir, db, staging, marker = marker))
        assertEquals("old", read(File(dir, db)))
        // with the active file in place, an undo copy alone is left for its grace period and nothing is touched
        val dir2 = tmp.newFolder()
        put(File(dir2, db), "current"); put(File(dir2, "previous-$db"), "old")
        assertFalse(DatabaseSwap.recover(dir2, db, staging, marker = marker))
        assertEquals("current", read(File(dir2, db)))
        assertEquals("old", read(File(dir2, "previous-$db")))
    }

    @Test fun startOverDropsThisSlotsUndoCopySoItCannotComeBack() {
        val dir = tmp.newFolder()
        put(File(dir, db), "unreadable")
        put(File(dir, "previous-$db"), "older book")
        put(File(dir, "older-previous-$db"), "even older")
        DatabaseSwap.setAside(dir, db, key = null)
        assertFalse("the undo copy is gone, so a later start cannot restore the book the owner set aside", File(dir, "previous-$db").exists())
        assertFalse(File(dir, "older-previous-$db").exists())
        assertTrue("the old files themselves are kept aside, never deleted", dir.listFiles()!!.any { it.name.startsWith("unreadable-") })
    }
}
