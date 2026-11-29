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
/** The wrapped database key file is damaged or cannot be opened with this phone's key. The data cannot be read without it. */
class DatabaseKeyUnreadableException(cause: Throwable? = null) : Exception("database key file is unreadable", cause)

class DatabaseKeyStore(private val context: Context, private val alias: String = "qayyid_db_wrap") {
    private val file = File(context.noBackupFilesDir, "db_key.bin")

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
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

    /** Returns the 32-byte database key, creating and storing it on first use. */
    fun getOrCreate(): ByteArray {
        if (file.exists()) {
            val blob = file.readBytes()
            if (blob.size < 12 + 16) throw DatabaseKeyUnreadableException()
            try {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
                return c.doFinal(blob, 12, blob.size - 12)
            } catch (e: java.security.GeneralSecurityException) { throw DatabaseKeyUnreadableException(e) }
        }
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, wrapKey())
        val tmp = File(file.parentFile, "db_key.tmp")
        // Write, flush to disk, then rename, so a power cut never leaves a half-written key file in place.
        java.io.FileOutputStream(tmp).use { it.write(c.iv + c.doFinal(key)); it.fd.sync() }
        check(tmp.renameTo(file)) { "could not store wrapped key" }
        try { java.io.FileInputStream(file.parentFile).use { it.fd.sync() } } catch (_: Exception) { }
        return key
    }
}

object QayyidDatabaseFactory {
    private val triggerCallback = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) = QayyidDatabase.installTriggers(db)
    }

    /** Encrypted database (SQLCipher) with the given key. */
    fun openEncrypted(context: Context, name: String, key: ByteArray): QayyidDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, QayyidDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(key))
            .addCallback(triggerCallback)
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
            .build()
    }

    fun inMemoryStagingForTests(context: Context): QayyidDatabase =
        Room.inMemoryDatabaseBuilder(context, QayyidDatabase::class.java).allowMainThreadQueries().build()

    /** Plain in-memory database for JVM tests only. Never use in the app. */
    fun inMemoryForTests(context: Context): QayyidDatabase =
        Room.inMemoryDatabaseBuilder(context, QayyidDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(triggerCallback)
            .build()
}
