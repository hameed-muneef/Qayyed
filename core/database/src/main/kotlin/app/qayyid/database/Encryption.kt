package app.qayyid.database

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Database key handling (ADR-005, proposal): a random 256-bit key is generated once, wrapped by an
 * Android Keystore AES-GCM key (not exportable) and stored in no-backup storage. The PIN is not
 * involved. Backups use their own password-based wrap (BACKUP_AND_RESTORE_DESIGN), never this key.
 */
/**
 * The wrapped database key file is damaged or cannot be opened. The data cannot be read without it.
 * [temporary] is true when the failure looks like a passing Keystore problem (provider busy, device locked): the key may
 * work again on a retry, so nothing must be deleted or replaced because of it.
 */
class DatabaseKeyUnreadableException(cause: Throwable? = null, val temporary: Boolean = false) : Exception("database key file is unreadable", cause)

/** A database file exists but the key file for it does not. A new key would never open it, so none is created. */
class DatabaseKeyMissingException : Exception("database exists but its key file is missing")

/** Which kind of key trouble an error is, for the screen that explains it. Anything else (for example a database that will not open with a good key) is not a key problem. */
enum class DbKeyProblem {
    TEMPORARY, UNREADABLE, MISSING,
    /**
     * The key is fine; a restore that was being finished could not be finished. Nothing was changed and nothing was deleted, and reopening
     * the app (or the retry on the screen) runs the same completion again. The screen must not offer restore or start over for this: start
     * over would move the files aside while the marker stays, and the next launch would run the same failing completion again.
     */
    UNFINISHED_RESTORE;
    companion object {
        fun classify(t: Throwable?): DbKeyProblem? {
            var e = t; var depth = 0
            while (e != null && depth++ < 6) {
                when (e) {
                    is SwapIncompleteException -> return UNFINISHED_RESTORE
                    is DatabaseKeyMissingException -> return MISSING
                    is DatabaseKeyUnreadableException -> return if (e.temporary) TEMPORARY else UNREADABLE
                }
                e = e.cause
            }
            return null
        }
    }
}

/** Wraps and unwraps the database key with a key that never leaves the secure hardware. Unwrap throws [DatabaseKeyUnreadableException]. */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(blob: ByteArray): ByteArray
}

/** Android Keystore AES-GCM wrapper. A missing or permanently invalid wrap key is "unreadable"; a provider or keystore fault is "temporary" and the alias is left alone. */
class AndroidKeyWrapper(private val alias: String) : KeyWrapper {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun createKey(): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(k: SecretKey, plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k)
        return c.iv + c.doFinal(plain)
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val ks = store()
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing == null) return encrypt(createKey(), plain)
        try { return encrypt(existing, plain) }
        catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
            // The wrap key can never be used again: replace it. (Only a permanent error does this; temporary ones propagate.)
            ks.deleteEntry(alias); return encrypt(createKey(), plain)
        }
    }

    override fun unwrap(blob: ByteArray): ByteArray {
        if (blob.size < 12 + 16) throw DatabaseKeyUnreadableException()
        try {
            val k = store().getKey(alias, null) as? SecretKey ?: throw DatabaseKeyUnreadableException() // the wrap key is gone: permanent
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, blob.copyOfRange(0, 12)))
            return c.doFinal(blob, 12, blob.size - 12)
        } catch (e: DatabaseKeyUnreadableException) { throw e
        } catch (e: java.security.KeyStoreException) { throw DatabaseKeyUnreadableException(e, temporary = true)
        } catch (e: java.security.ProviderException) { throw DatabaseKeyUnreadableException(e, temporary = true)
        } catch (e: java.security.GeneralSecurityException) { throw DatabaseKeyUnreadableException(e)
        }
    }
}

/**
 * The key file logic, free of Android so it runs in JVM tests. A key is created only when no database file exists:
 * if a database exists and the key file does not, [DatabaseKeyMissingException] is thrown instead of making a key that cannot open it.
 */
class DatabaseKeyFile(val file: File, private val wrapper: KeyWrapper, private val databaseExists: () -> Boolean) {
    /** The staged key for a recovery restore, next to the key file. It becomes the key file only through the restore swap. */
    val stagedFile: File get() = File(file.parentFile, file.name.removeSuffix(".bin") + ".new") // from the key file's own name: db_key.bin gives db_key.new, db_key.personal.bin gives db_key.personal.new

    private fun store(target: File, key: ByteArray) {
        val tmp = File(file.parentFile, target.name + ".tmp")
        // Write, flush to disk, then rename, so a power cut never leaves a half-written key file in place.
        java.io.FileOutputStream(tmp).use { it.write(wrapper.wrap(key)); it.fd.sync() }
        check(tmp.renameTo(target)) { "could not store wrapped key" }
        try { java.io.FileInputStream(file.parentFile).use { it.fd.sync() } } catch (_: Exception) { }
    }

    private fun random() = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }

    /** Returns the 32-byte database key, creating and storing it on first use (only when there is no database yet). */
    fun getOrCreate(): ByteArray {
        if (file.exists()) return wrapper.unwrap(file.readBytes())
        if (databaseExists()) throw DatabaseKeyMissingException()
        return random().also { store(file, it) }
    }

    /**
     * A new key written to [stagedFile] only; the current key file is not touched. For a recovery restore.
     * A leftover staged key from an earlier restore is cleared first: swap() decides to move a key by that file merely existing, so a stale
     * one would be moved over the active key by a later ordinary restore.
     */
    fun stageNew(): ByteArray = random().also { stagedFile.delete(); store(stagedFile, it) }
}

/** A key problem that belongs to ONE mode. The mode key travels with it, so a screen or a log line can name the book whose key is the trouble. */
class KeyProblem(val modeKey: String, val kind: DbKeyProblem, cause: Throwable? = null) :
    Exception("key problem in mode " + modeKey + ": " + kind, cause)

/**
 * The key an ORDINARY restore of this mode may use. The kept state (database present, active key absent) is exactly where this throws: no key
 * exists that opens the book, so the caller is told which mode's key is the problem instead of being handed a raw throw. A recovery restore does
 * not come here: it stages a new key with [DatabaseKeyFile.stageNew].
 */
fun ordinaryRestoreKey(modeKey: String, keys: DatabaseKeyFile): ByteArray =
    try { keys.getOrCreate() } catch (e: Exception) {
        throw DbKeyProblem.classify(e)?.let { KeyProblem(modeKey, it, e) } ?: e
    }

/**
 * [dbName] and [keyFileName] have no default on purpose: the database-exists rule and the key file belong to one database, and a store that
 * fell back to the business names would answer for the wrong one (a personal store would see business's database, find no personal key and
 * throw "missing" on its first run). Business: [BUSINESS_DB] / [BUSINESS_KEY_FILE].
 */
class DatabaseKeyStore(private val context: Context, alias: String = "qayyid_db_wrap", dbName: String, keyFileName: String) {
    companion object {
        const val BUSINESS_DB = "qayyid.db"
        const val BUSINESS_KEY_FILE = "db_key.bin"
    }
    private val keys = DatabaseKeyFile(File(context.noBackupFilesDir, keyFileName), AndroidKeyWrapper(alias)) {
        context.getDatabasePath(dbName).let { it.exists() && it.length() > 0L }
    }
    val keyFile: File get() = keys.file
    val stagedKeyFile: File get() = keys.stagedFile
    fun getOrCreate(): ByteArray = keys.getOrCreate()
    fun stageNew(): ByteArray = keys.stageNew()

    /** For an ordinary restore: the mode's own key, or a [KeyProblem] naming [modeKey]. The app layer only maps it to its launch exception. */
    fun getOrCreateForRestore(modeKey: String): ByteArray = ordinaryRestoreKey(modeKey, keys)
}

object QayyidDatabaseFactory {
    private val triggerCallback = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) = QayyidDatabase.installTriggers(db)
        // A book made by an older build keeps that build's trigger bodies unless they are installed again here.
        override fun onOpen(db: SupportSQLiteDatabase) = QayyidDatabase.installTriggersIfStale(db)
    }

    /** Encrypted database (SQLCipher) with the given key. */
    fun openEncrypted(context: Context, name: String, key: ByteArray): QayyidDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, QayyidDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(key))
            .addCallback(triggerCallback)
            .addMigrations(*QayyidDatabase.ALL_MIGRATIONS)
            .build()
    }

    /**
     * Staging database for a restore: encrypted with the key of THIS phone, created WITHOUT triggers.
     * Triggers are installed only after the restored data passed verification (see [BackupService]).
     */
    fun openEncryptedStaging(context: Context, name: String, key: ByteArray): QayyidDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, QayyidDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(key))
            .addMigrations(*QayyidDatabase.ALL_MIGRATIONS)
            .build()
    }

    fun inMemoryStagingForTests(context: Context): QayyidDatabase =
        Room.inMemoryDatabaseBuilder(context, QayyidDatabase::class.java).allowMainThreadQueries()
            .addMigrations(*QayyidDatabase.ALL_MIGRATIONS).build()

    /**
     * Plain FILE-backed database for JVM tests only, at [file]. Same triggers and migrations as the app's database, so a test can close it,
     * reopen the same bytes and read what a restart really leaves behind. Never use in the app: this one is not encrypted.
     */
    fun fileForTests(context: Context, file: File): QayyidDatabase =
        Room.databaseBuilder(context, QayyidDatabase::class.java, file.absolutePath)
            .allowMainThreadQueries()
            .addCallback(triggerCallback)
            .addMigrations(*QayyidDatabase.ALL_MIGRATIONS)
            .build()

    /** Plain in-memory database for JVM tests only. Never use in the app. */
    fun inMemoryForTests(context: Context): QayyidDatabase =
        Room.inMemoryDatabaseBuilder(context, QayyidDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(triggerCallback)
            .addMigrations(*QayyidDatabase.ALL_MIGRATIONS)
            .build()
}
