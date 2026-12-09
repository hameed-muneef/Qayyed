package app.qayyid.database

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Two databases in one folder (business and personal): neither one's swap, recovery or key work may touch the other's files. */
class DbSlotTest {
    @get:Rule val tmp = TemporaryFolder()
    private val dbDir by lazy { tmp.newFolder("databases") }
    private val keyDir by lazy { tmp.newFolder("nobackup") }
    private val b = DbSlot.BUSINESS
    private val p = DbSlot.PERSONAL
    private fun d(n: String) = File(dbDir, n)
    private fun k(n: String) = File(keyDir, n)
    private fun put(f: File, t: String) = f.also { it.writeText(t) }
    private fun read(f: File) = f.readText()

    private class Fake : KeyWrapper {
        override fun wrap(plain: ByteArray) = byteArrayOf(7) + plain.reversedArray()
        override fun unwrap(blob: ByteArray): ByteArray = blob.copyOfRange(1, blob.size).reversedArray()
    }
    private fun keys(slot: DbSlot) = DatabaseKeyFile(k(slot.keyFile), Fake()) { d(slot.db).exists() }

    /** A database and its key, set up the way an install has them. */
    private fun install(slot: DbSlot, data: String): ByteArray { val key = keys(slot).getOrCreate(); put(d(slot.db), data); return key }

    @Test fun theBusinessSlotKeepsTheNamesAnExistingInstallHas() {
        assertEquals("qayyid.db", b.db); assertEquals("db_key.bin", b.keyFile); assertEquals("swap.pending", b.marker)
        assertEquals("db_key.new", b.companion(keyDir).staged.name); assertEquals("previous-db_key.bin", b.companion(keyDir).previous.name)
        assertEquals("older-previous-db_key.bin", b.companion(keyDir).older.name)
    }

    @Test fun stagedKeyNameFollowsTheKeyFileName() {
        assertEquals("db_key.personal.new", keys(p).stagedFile.name)
        assertEquals("db_key.new", keys(b).stagedFile.name)
        assertEquals(p.companion(keyDir).staged, keys(p).stagedFile)
        assertEquals(b.companion(keyDir).staged, keys(b).stagedFile)
    }

    @Test fun twoModesUseDifferentDatabaseFilesAndKeyFiles() {
        install(b, "biz"); install(p, "per")
        assertEquals(4, setOf(d(b.db), d(p.db), k(b.keyFile), k(p.keyFile)).size)
        assertEquals("biz", read(d(b.db))); assertEquals("per", read(d(p.db)))
        assertFalse(keys(b).getOrCreate().contentEquals(keys(p).getOrCreate()))
    }

    @Test fun lostKeyRecoveryOfOneModeLeavesTheOtherReadable() {
        val bizKey = install(b, "biz-old"); install(p, "per-old")
        // personal's key is lost: the recovery stages a new key and a restored database, then swaps
        k(p.keyFile).delete()
        val newKey = keys(p).stageNew(); put(d(p.staging), "per-restored")
        p.swap(dbDir, keyDir, keyStagedHere = true); p.finish(dbDir, keyDir)
        assertEquals("per-restored", read(d(p.db)))
        assertArrayEquals("personal now opens with the new key", newKey, keys(p).getOrCreate())
        assertEquals("business database untouched", "biz-old", read(d(b.db)))
        assertArrayEquals("business key untouched", bizKey, keys(b).getOrCreate())
        assertFalse("business has no undo files", d("previous-qayyid.db").exists() || k("previous-db_key.bin").exists())
        assertFalse("the recovery did not stage into business's companion", k("db_key.new").exists())
    }

    @Test fun startOverDropsTheStagedKeySoALaterRestoreCannotMoveItOverTheFreshOne() {
        // The route that breaks it: a leftover staged key plus an ordinary restore later = the leftover moved over the fresh active key. Start over abandons
        // the staged copy, so its key goes with it.
        install(b, "biz"); keys(b).stageNew()
        assertTrue("the staged key is there before start over", k("db_key.new").exists())
        b.setAside(dbDir, keyDir)
        assertFalse("start over dropped the staged key", k("db_key.new").exists())
        assertTrue("the book itself was set aside, never deleted", dbDir.listFiles()!!.any { it.name.startsWith("unreadable-") })
        assertFalse("and the mode no longer exists", d(b.db).exists())
    }

    @Test fun aPersonalRecoveryRestoreWhileABusinessRecoveryIsHalfStagedKeepsBusinessDbKeyNew() {
        install(b, "biz"); install(p, "per")
        // business recovery half staged: a staged key and a staging copy exist, nothing swapped yet
        k(b.keyFile).delete(); val bizStaged = keys(b).stageNew(); put(d(b.staging), "biz-restored")
        k(p.keyFile).delete(); keys(p).stageNew(); put(d(p.staging), "per-restored")
        p.swap(dbDir, keyDir, keyStagedHere = true); p.finish(dbDir, keyDir)
        assertTrue("business staged key still there", k("db_key.new").exists())
        assertArrayEquals(bizStaged, Fake().unwrap(k("db_key.new").readBytes()))
        assertEquals("business staging copy still there", "biz-restored", read(d(b.staging)))
        // and discarding personal's staged files leaves business's alone
        put(d(p.staging), "x"); keys(p).stageNew()
        p.discardStaged(dbDir, keyDir)
        assertTrue(k("db_key.new").exists() && d(b.staging).exists())
        assertFalse(k("db_key.personal.new").exists() || d(p.staging).exists())
    }

    @Test fun interruptedRestoreOfOneModeDoesNotRollBackTheOthersFinishedRestore() {
        install(b, "biz-old"); install(p, "per-old")
        put(d(b.staging), "biz-new"); b.swap(dbDir, keyDir, keyStagedHere = true)              // business restore dies after the swap: marker and undo copy stay
        put(d(p.staging), "per-new"); p.swap(dbDir, keyDir, keyStagedHere = true); p.finish(dbDir, keyDir) // personal restore finishes
        assertTrue("personal's finish did not delete business's marker", d("swap.pending").exists())
        assertFalse(d("swap.pending.qayyid-personal.db").exists())
        // restart: each mode runs its own recovery
        assertTrue(p.recover(dbDir, keyDir).not())                        // personal had nothing pending
        assertEquals("personal's finished restore stays", "per-new", read(d(p.db)))
        assertTrue(b.recover(dbDir, keyDir))                              // business's half swap is rolled back
        assertEquals("biz-old", read(d(b.db)))
        assertEquals("per-new", read(d(p.db)))
    }

    @Test fun finishOfOneModeKeepsTheOthersUndoCopy() {
        install(b, "biz-1"); install(p, "per-1")
        // two restores each, so each has an older-previous copy at its second finish
        put(d(b.staging), "biz-2"); b.swap(dbDir, keyDir, keyStagedHere = true); b.finish(dbDir, keyDir)
        put(d(p.staging), "per-2"); p.swap(dbDir, keyDir, keyStagedHere = true)
        put(d(b.staging), "biz-3"); b.swap(dbDir, keyDir, keyStagedHere = true)                 // business's older-previous now exists, its finish has not run
        assertTrue(d("older-previous-qayyid.db").exists())
        p.finish(dbDir, keyDir)                                           // personal finishes: must not sweep business's older copy
        assertTrue("business's undo copy of the earlier restore survives personal's finish", d("older-previous-qayyid.db").exists())
        b.finish(dbDir, keyDir)
        assertFalse(d("older-previous-qayyid.db").exists())
        assertEquals("biz-2", read(d("previous-qayyid.db"))); assertEquals("per-1", read(d("previous-qayyid-personal.db")))
    }

    @Test fun twoInterleavedSwapsUnderTheirOwnMarkersEndConsistent() {
        install(b, "biz-old"); install(p, "per-old")
        put(d(b.staging), "biz-new"); put(d(p.staging), "per-new")
        b.swap(dbDir, keyDir, keyStagedHere = true); p.swap(dbDir, keyDir, keyStagedHere = true)
        assertTrue(d("swap.pending").exists() && d("swap.pending.qayyid-personal.db").exists())
        b.finish(dbDir, keyDir)
        assertFalse(d("swap.pending").exists()); assertTrue("personal still pending", d("swap.pending.qayyid-personal.db").exists())
        assertTrue(p.recover(dbDir, keyDir))                              // the interrupted one is rolled back, the finished one stays
        assertEquals("biz-new", read(d(b.db))); assertEquals("per-old", read(d(p.db)))
    }

    @Test fun startOverOfOneModeLeavesTheOtherReadable() {
        val bizKey = install(b, "biz"); install(p, "per")
        val prefix = p.setAside(dbDir, keyDir)
        assertFalse(d(p.db).exists() || k(p.keyFile).exists())
        assertTrue(d(prefix + p.db).exists() && k(prefix + p.keyFile).exists())
        assertEquals("biz", read(d(b.db))); assertArrayEquals(bizKey, keys(b).getOrCreate())
    }

    @Test fun aPersonalKeyStoreCreatesItsKeyWhileBusinessHasADatabase() {
        put(d(b.db), "biz-data")                                          // business database exists, personal has none
        val key = keys(p).getOrCreate()
        assertEquals(32, key.size); assertTrue(k(p.keyFile).exists())
        assertFalse("business's key file was not created by the personal store", k(b.keyFile).exists())
    }

    @Test fun discardStagedOfPersonalLeavesBusinessStagedKey() {
        keys(b).stageNew(); put(d(b.staging), "b-stage"); keys(p).stageNew(); put(d(p.staging), "p-stage")
        p.discardStaged(dbDir, keyDir)
        assertTrue(k("db_key.new").exists() && d(b.staging).exists())
        assertFalse(k("db_key.personal.new").exists() || d(p.staging).exists())
    }
}
