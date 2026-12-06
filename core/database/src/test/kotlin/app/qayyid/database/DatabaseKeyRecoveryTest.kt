package app.qayyid.database

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Key file rules, the key-problem mapping and the key-aware swap. Plain files and a fake wrapper: no Android, no Keystore. */
class DatabaseKeyRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db by lazy { tmp.newFolder("db") }
    private val keys by lazy { tmp.newFolder("keys") }
    private fun d(n: String) = File(db, n)
    private fun k(n: String) = File(keys, n)
    private fun put(f: File, t: String) = f.also { it.writeText(t) }

    /** Wrap = reverse bytes plus a tag; [fail] makes unwrap throw the given exception. */
    private class Fake(var fail: DatabaseKeyUnreadableException? = null) : KeyWrapper {
        override fun wrap(plain: ByteArray) = byteArrayOf(7) + plain.reversedArray()
        override fun unwrap(blob: ByteArray): ByteArray { fail?.let { throw it }; if (blob.isEmpty() || blob[0] != 7.toByte()) throw DatabaseKeyUnreadableException(); return blob.copyOfRange(1, blob.size).reversedArray() }
    }
    private fun kf(w: KeyWrapper = Fake(), dbExists: () -> Boolean = { d("qayyid.db").exists() }) = DatabaseKeyFile(k("db_key.bin"), w, dbExists)

    // ---- mapping ----
    @Test fun classifyMapsEachKind() {
        assertEquals(DbKeyProblem.MISSING, DbKeyProblem.classify(DatabaseKeyMissingException()))
        assertEquals(DbKeyProblem.UNREADABLE, DbKeyProblem.classify(DatabaseKeyUnreadableException()))
        assertEquals(DbKeyProblem.TEMPORARY, DbKeyProblem.classify(DatabaseKeyUnreadableException(null, temporary = true)))
        assertEquals(DbKeyProblem.UNREADABLE, DbKeyProblem.classify(RuntimeException("x", DatabaseKeyUnreadableException())))
    }
    @Test fun otherErrorsAreNotKeyProblems() {
        assertNull(DbKeyProblem.classify(IllegalStateException("db will not open with a good key")))
        assertNull(DbKeyProblem.classify(null))
    }

    // ---- guard ----
    @Test fun noDatabaseAndNoKeyCreatesAKeyAndKeepsIt() {
        val a = kf().getOrCreate(); assertEquals(32, a.size); assertTrue(k("db_key.bin").exists())
        assertArrayEquals(a, kf().getOrCreate())
    }
    @Test fun databaseWithoutKeyFileNeverCreatesAKey() {
        put(d("qayyid.db"), "data")
        try { kf().getOrCreate(); org.junit.Assert.fail() } catch (_: DatabaseKeyMissingException) { }
        assertFalse(k("db_key.bin").exists())
    }
    @Test fun damagedKeyFileIsUnreadableAndLeftInPlace() {
        put(d("qayyid.db"), "data"); put(k("db_key.bin"), "")
        try { kf().getOrCreate(); org.junit.Assert.fail() } catch (e: DatabaseKeyUnreadableException) { assertFalse(e.temporary) }
        assertTrue(k("db_key.bin").exists())
    }
    @Test fun temporaryFailureKeepsTheKeyFileAndSaysTemporary() {
        val key = kf().getOrCreate(); put(d("qayyid.db"), "data")
        try { kf(Fake(DatabaseKeyUnreadableException(null, true))).getOrCreate(); org.junit.Assert.fail() } catch (e: DatabaseKeyUnreadableException) { assertTrue(e.temporary) }
        assertArrayEquals(key, kf().getOrCreate()) // the same file still opens once the fault is gone
    }
    @Test fun stageNewWritesOnlyTheStagedFile() {
        val k1 = kf().getOrCreate(); val before = k("db_key.bin").readBytes()
        val k2 = kf().stageNew()
        assertEquals(32, k2.size); assertFalse(k1.contentEquals(k2))
        assertArrayEquals(before, k("db_key.bin").readBytes()); assertTrue(k("db_key.new").exists())
        assertFalse(k("db_key.new.tmp").exists())
    }

    // ---- key-aware swap ----
    private fun comp() = DatabaseSwap.Companion(k("db_key.bin"), k("db_key.new"), k("previous-db_key.bin"))
    private fun set(withStagedKey: Boolean) {
        put(d("a.db"), "old"); put(d("s.db"), "new"); put(k("db_key.bin"), "K1")
        if (withStagedKey) put(k("db_key.new"), "K2")
    }

    @Test fun recoverySwapMovesDatabaseAndKeyTogether() {
        set(true)
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        assertEquals("new", d("a.db").readText()); assertEquals("old", d("previous-a.db").readText())
        assertEquals("K2", k("db_key.bin").readText()); assertEquals("K1", k("previous-db_key.bin").readText())
        assertFalse(k("db_key.new").exists())
        assertEquals("key", d("swap.pending").readText())
    }
    @Test fun normalRestoreNeverTouchesTheActiveKey() {
        set(false)
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        assertEquals("K1", k("db_key.bin").readText()); assertFalse(k("previous-db_key.bin").exists())
        assertEquals("", d("swap.pending").readText())
        DatabaseSwap.rollback(db, "a.db", companion = comp())
        assertEquals("old", d("a.db").readText()); assertEquals("K1", k("db_key.bin").readText())
    }
    @Test fun rollbackAfterRecoverySwapRestoresBoth() {
        set(true)
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        DatabaseSwap.rollback(db, "a.db", companion = comp())
        assertEquals("old", d("a.db").readText()); assertEquals("K1", k("db_key.bin").readText())
        assertFalse(k("previous-db_key.bin").exists())
    }
    @Test fun interruptedRecoverySwapIsUndoneByRecover() {
        set(true)
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true) // marker stays: finish() was never called
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText()); assertEquals("K1", k("db_key.bin").readText())
        assertFalse(d("swap.pending").exists()); assertFalse(k("db_key.new").exists())
    }
    @Test fun crashAfterOnlyTheActiveKeyMovedIsUndone() {
        set(true)
        // state: DB set aside and staged DB in place, marker "key", key moved to previous but staged key not yet in place
        put(d("previous-a.db"), "old"); put(d("a.db"), "new"); d("s.db").delete()
        put(d("swap.pending"), "key"); k("db_key.bin").renameTo(k("previous-db_key.bin"))
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText()); assertEquals("K1", k("db_key.bin").readText())
    }
    @Test fun crashBeforeAnyKeyMoveLeavesTheWorkingKeyAlone() {
        set(true); put(k("previous-db_key.bin"), "K0") // an earlier recovery's undo key
        put(d("swap.pending"), "") // died right after the marker; nothing moved
        assertFalse(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("K1", k("db_key.bin").readText()); assertEquals("K0", k("previous-db_key.bin").readText())
    }
    @Test fun crashAfterEarlierUndoKeyMovedAsideButBeforeFlagPutsItBack() {
        set(true); put(k("older-previous-db_key.bin"), "K0"); put(d("swap.pending"), "")
        DatabaseSwap.recover(db, "a.db", "s.db", companion = comp())
        assertEquals("K1", k("db_key.bin").readText()); assertEquals("K0", k("previous-db_key.bin").readText())
        assertFalse(k("older-previous-db_key.bin").exists())
    }
    @Test fun finishDropsTheOlderKeyAndKeepsThePreviousOne() {
        set(true); put(k("previous-db_key.bin"), "K0"); put(d("previous-a.db"), "older db")
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        assertEquals("K0", k("older-previous-db_key.bin").readText())
        DatabaseSwap.finish(db, comp())
        assertFalse(k("older-previous-db_key.bin").exists()); assertEquals("K1", k("previous-db_key.bin").readText())
        assertFalse(d("swap.pending").exists())
    }
    @Test fun graceExpiryDropsThePreviousKeyWithTheOldData() {
        set(true)
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true); DatabaseSwap.finish(db, comp())
        val soon = System.currentTimeMillis() + 1000
        assertFalse(DatabaseSwap.expirePrevious(db, "a.db", now = soon, companion = comp()))
        assertTrue(k("previous-db_key.bin").exists())
        val late = System.currentTimeMillis() + DatabaseSwap.PREVIOUS_GRACE_MILLIS + 1000
        assertTrue(DatabaseSwap.expirePrevious(db, "a.db", now = late, companion = comp()))
        assertFalse(d("previous-a.db").exists()); assertFalse(k("previous-db_key.bin").exists())
        assertEquals("K2", k("db_key.bin").readText()); assertEquals("new", d("a.db").readText())
    }
    @Test fun deletePreviousDropsKeysToo() {
        set(true); DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        DatabaseSwap.deletePrevious(db, "a.db", companion = comp())
        assertFalse(k("previous-db_key.bin").exists()); assertEquals("K2", k("db_key.bin").readText())
    }

    // ---- the lost-key recovery: no active key to put aside, so rollback has to take the new key back out ----
    /** Lost-key recovery staging: a database, a staged copy and a staged key, and NO active key at all. */
    private fun setLostKey() { put(d("a.db"), "old"); put(d("s.db"), "new"); put(k("db_key.new"), "K2") }

    @Test fun lostKeySwapMarksTheMarkerAndPutsTheStagedKeyInPlace() {
        setLostKey()
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        assertEquals("key-new", d("swap.pending").readText())
        assertEquals("new", d("a.db").readText()); assertEquals("old", d("previous-a.db").readText())
        assertEquals("K2", k("db_key.bin").readText()); assertFalse(k("db_key.new").exists())
        assertFalse(k("previous-db_key.bin").exists()) // there was no key to keep
    }

    @Test fun lostKeyCrashBeforeAnyMoveComesBackToTheRecoveryScreen() {
        setLostKey(); put(d("swap.pending"), "key-new") // died right after the marker
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText()); assertFalse(k("db_key.bin").exists())
        assertFalse(d("swap.pending").exists())
    }

    @Test fun lostKeyCrashAfterTheOldDatabaseWasSetAsideComesBackToTheRecoveryScreen() {
        setLostKey()
        put(d("previous-a.db"), "old"); d("a.db").delete(); put(d("swap.pending"), "key-new")
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText()); assertFalse(k("db_key.bin").exists())
    }

    @Test fun lostKeyCrashAfterTheStagedDatabaseMovedComesBackToTheRecoveryScreen() {
        setLostKey()
        put(d("previous-a.db"), "old"); put(d("a.db"), "new"); d("s.db").delete(); put(d("swap.pending"), "key-new")
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText()); assertFalse(k("db_key.bin").exists())
    }

    /**
     * The dead end Fateh found: the process died after the staged key became active but before the restore was verified. The rollback
     * puts the old database back, so the new key must come back out with it; otherwise the new key sits on a database it cannot open,
     * nothing can classify the failure, and the person gets "cannot open" with no restore and no start over.
     */
    @Test fun lostKeyCrashAfterTheNewKeyBecameActiveDoesNotLeaveTheNewKeyOnTheOldDatabase() {
        setLostKey()
        put(d("previous-a.db"), "old"); put(d("a.db"), "new"); d("s.db").delete()
        k("db_key.new").renameTo(k("db_key.bin")); put(d("swap.pending"), "key-new")
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText())
        assertFalse(k("db_key.bin").exists()) // no key: the app opens on the restore/start-over screen, not on a dead end
        assertFalse(k("previous-db_key.bin").exists())
        assertFalse(d("swap.pending").exists())
    }

    @Test fun lostKeySwapThatWasVerifiedKeepsTheNewKey() {
        setLostKey()
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true); DatabaseSwap.finish(db, comp())
        assertEquals("new", d("a.db").readText()); assertEquals("K2", k("db_key.bin").readText())
        assertFalse(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp())) // nothing to undo: the restore was checked
        assertEquals("new", d("a.db").readText()); assertEquals("K2", k("db_key.bin").readText())
    }

    /**
     * A lost-key restore that is rolled back (its database would not open) must not leave the "key-new" marker on disk. The marker
     * is what tells a later rollback which key rule to apply, so a stale one is inherited by the next swap in the same process.
     */
    @Test fun rollbackAfterALostKeySwapRemovesTheMarkerAndKeepsTheKeyStaged() {
        setLostKey()
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        DatabaseSwap.rollback(db, "a.db", companion = comp())
        assertEquals("old", d("a.db").readText())
        assertEquals("K2", k("db_key.new").readText()) // the only copy of that key goes back to staging, never deleted
        assertFalse(k("db_key.bin").exists())
        assertFalse(d("swap.pending").exists())
    }

    /**
     * A normal restore must write its own marker, never inherit "key-new" from an earlier swap that failed. With the stale value the
     * rollback of the next interrupted restore moves the working key aside, and recover() then deletes the staging it was moved to:
     * a database nothing can open.
     */
    @Test fun aNormalRestoreNeverInheritsAStaleKeyMarker() {
        set(false) // a keyed database and no staged key: a normal restore
        put(d("swap.pending"), "key-new") // what a failed lost-key restore left behind
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        assertEquals("", d("swap.pending").readText()) // this swap's own marker, not the old one
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp())) // the process died before the restore was verified
        assertEquals("old", d("a.db").readText())
        assertEquals("K1", k("db_key.bin").readText()) // the working key was never moved aside
        assertFalse(k("db_key.new").exists())
    }

    /** The whole chain in one process: a lost-key restore fails and is rolled back, a key is made again, then a normal restore is interrupted. */
    @Test fun aNormalRestoreAfterAFailedLostKeyRestoreKeepsTheWorkingKey() {
        setLostKey()
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        DatabaseSwap.rollback(db, "a.db", companion = comp()) // its database would not open
        assertEquals("K2", k("db_key.new").readText())
        assertFalse(d("swap.pending").exists())
        // back on "no key": a key is made and the book starts empty, then the person restores a normal backup
        k("db_key.new").delete()
        put(k("db_key.bin"), "K1"); put(d("a.db"), "old"); put(d("s.db"), "new")
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true) // killed before it was verified
        assertTrue(DatabaseSwap.recover(db, "a.db", "s.db", companion = comp()))
        assertEquals("old", d("a.db").readText())
        assertEquals("K1", k("db_key.bin").readText())
    }

    @Test fun normalRestoreRollbackIsUnchangedByTheNewMarker() {
        set(true) // a database that has a key
        DatabaseSwap.swap(db, "a.db", "s.db", companion = comp(), keyStagedHere = true)
        assertEquals("key", d("swap.pending").readText())
        DatabaseSwap.rollback(db, "a.db", companion = comp())
        assertEquals("old", d("a.db").readText()); assertEquals("K1", k("db_key.bin").readText())
    }

    // ---- start over ----
    @Test fun setAsideMovesEverythingAndDeletesNothing() {
        put(d("a.db"), "x"); put(d("a.db-wal"), "w"); put(k("db_key.bin"), "K1")
        val p = DatabaseSwap.setAside(db, "a.db", k("db_key.bin"), now = 42)
        assertEquals("unreadable-42-", p)
        assertEquals("x", d("unreadable-42-a.db").readText()); assertEquals("w", d("unreadable-42-a.db-wal").readText())
        assertEquals("K1", k("unreadable-42-db_key.bin").readText())
        assertFalse(d("a.db").exists()); assertFalse(k("db_key.bin").exists())
    }
    @Test fun noCleanUpEverTouchesSetAsideFiles() {
        put(d("a.db"), "x"); put(k("db_key.bin"), "K1")
        DatabaseSwap.setAside(db, "a.db", k("db_key.bin"), now = 42)
        val far = System.currentTimeMillis() + 10 * DatabaseSwap.PREVIOUS_GRACE_MILLIS
        DatabaseSwap.recover(db, "a.db", "s.db", now = far, companion = comp())
        DatabaseSwap.expirePrevious(db, "a.db", now = far, companion = comp())
        DatabaseSwap.finish(db, comp()); DatabaseSwap.deletePrevious(db, "a.db", companion = comp())
        assertTrue(d("unreadable-42-a.db").exists()); assertTrue(k("unreadable-42-db_key.bin").exists())
    }
    @Test fun afterSetAsideANewKeyIsCreated() {
        put(d("qayyid.db"), "x"); put(k("db_key.bin"), "K1")
        DatabaseSwap.setAside(db, "qayyid.db", k("db_key.bin"), now = 1)
        assertEquals(32, kf().getOrCreate().size) // no database any more, so a fresh key is allowed
    }
}
