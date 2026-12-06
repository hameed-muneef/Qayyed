package app.qayyid.database

import java.io.File

/**
 * The names that belong to ONE database: its file, its key file, its staging copy, and from them the swap marker, the undo-copy
 * names and the key companions. Everything that swaps, recovers or sets aside a database goes through its slot, so a caller can
 * not mix one database's files with another's by forgetting an argument. The business slot has exactly the names an existing install
 * already has (qayyid.db, db_key.bin, db_key.new, previous-db_key.bin, swap.pending); any other slot derives its own.
 */
class DbSlot(val db: String, val keyFile: String, val staging: String) {
    val marker: String = DatabaseSwap.markerFor(db)
    /** Undo copies of an earlier restore of THIS database; finish() sweeps only these. */
    val olderPrefix: String = "older-previous-$db"

    /** The key file's companions, from the key file's own name (db_key.bin gives db_key.new; db_key.personal.bin gives db_key.personal.new). */
    fun companion(keyDir: File) = DatabaseSwap.Companion(
        File(keyDir, keyFile),
        File(keyDir, keyFile.removeSuffix(".bin") + ".new"),
        File(keyDir, "previous-$keyFile"),
    )

    /** [keyStagedHere] says THIS restore staged a key (the recovery path). A leftover staged key of an earlier restore is never moved by it. */
    fun swap(dbDir: File, keyDir: File, keyStagedHere: Boolean) =
        DatabaseSwap.swap(dbDir, db, staging, companion = companion(keyDir), marker = marker, keyStagedHere = keyStagedHere)
    fun rollback(dbDir: File, keyDir: File) = DatabaseSwap.rollback(dbDir, db, companion = companion(keyDir), marker = marker)
    fun finish(dbDir: File, keyDir: File) = DatabaseSwap.finish(dbDir, companion(keyDir), marker, olderPrefix, db)
    fun recover(dbDir: File, keyDir: File): Boolean = DatabaseSwap.recover(dbDir, db, staging, companion = companion(keyDir), marker = marker)
    fun expirePrevious(dbDir: File, keyDir: File): Boolean = DatabaseSwap.expirePrevious(dbDir, db, companion = companion(keyDir))
    fun deletePrevious(dbDir: File, keyDir: File) = DatabaseSwap.deletePrevious(dbDir, db, companion = companion(keyDir), marker = marker)
    /** "Start over": sets aside this database and this database's key file only, and drops the staged key: start over abandons the staged copy. */
    fun setAside(dbDir: File, keyDir: File): String {
        val prefix = DatabaseSwap.setAside(dbDir, db, File(keyDir, keyFile))
        // The staged copy is abandoned by start over, so its key goes with it. A leftover would otherwise be moved over the fresh active key by a
        // later ordinary restore, which reads a key move from that file merely existing.
        companion(keyDir).staged.delete()
        return prefix
    }
    /**
     * A restore of THIS database is staged or in flight: its staging copy or its swap marker is on disk. A mode switch is refused while
     * this is true for either mode, because a restore finishes in the mode that started it and the staged result is bound to that mode.
     * A staged KEY on its own does not count: that is the kept state, not a restore that is still going.
     */
    fun restoreStagedOrInFlight(dbDir: File): Boolean = File(dbDir, staging).exists() || File(dbDir, marker).exists()
    /** Removes only this database's staged key and staging copy. */
    fun discardStaged(dbDir: File, keyDir: File) {
        companion(keyDir).staged.delete()
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbDir, staging + it).delete() }
    }

    companion object {
        val BUSINESS = DbSlot("qayyid.db", "db_key.bin", "qayyid-staging.db")
        val PERSONAL = DbSlot("qayyid-personal.db", "db_key.personal.bin", "qayyid-personal-staging.db")
    }
}
