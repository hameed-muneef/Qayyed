package app.qayyid.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Restore after a reinstall. Nothing the app keeps on the device survives: the Keystore key that wraps the
 * scheduled-backup key is gone with the old install, so the only way in is the file in the shared folder plus the
 * recovery key the merchant wrote down. These tests hold that the file needs nothing else: no password, no device
 * material, and the same bytes open on a build that has never seen this device.
 */
class ScheduledRestoreReinstallTest {
    private val meta = mapOf("created_at" to 1764800000000L, "app_version" to "1.0.0", "db_schema_version" to 4)
    private val written = RecoveryKey.generate() // what the merchant wrote down

    private val ledgerLine = "{\"t\":\"ledger_entry\",\"r\":{\"id\":\"e1\"}}\n"
    private val manifestLine = "{\"t\":\"manifest\",\"r\":{\"counts\":{\"ledger_entry\":1}}}\n"

    private fun scheduledFile(key: ByteArray = written): ByteArray {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, null, key, meta, iterations = 1000).use {
            it.write(ledgerLine.toByteArray())
            it.write(manifestLine.toByteArray())
        }
        return bo.toByteArray()
    }

    /** A fresh install: same file bytes and the written key, nothing else carried over from the old install. */
    @Test fun freshInstallOpensTheSharedFileWithTheWrittenKeyOnly() {
        val plain = Qyb.decrypt(ByteArrayInputStream(scheduledFile()), Secret.Recovery(RecoveryKey.format(written))).readBytes()
        assertContentEquals((ledgerLine + manifestLine).toByteArray(), plain)
    }

    @Test fun theFileCarriesNoPasswordAndNoDeviceMaterial() {
        val header = Qyb.readHeader(ByteArrayInputStream(scheduledFile()))
        assertNull(header["password"])
        assertEquals(1764800000000L, header["created_at"])
        val forbidden = listOf("device", "android_id", "keystore", "serial")
        header.keys.map { it.lowercase() }.forEach { k ->
            assertTrue(forbidden.none { k.contains(it) }, "header carries device material: $k")
        }
    }

    @Test fun aWrongWrittenKeyFailsCleanly() {
        assertFailsWith<Exception> {
            Qyb.decrypt(ByteArrayInputStream(scheduledFile()), Secret.Recovery(RecoveryKey.format(RecoveryKey.generate()))).readBytes()
        }
    }

    @Test fun aPasswordCannotOpenItEvenWhenGuessedFromTheRecoveryKey() {
        assertFailsWith<Exception> {
            Qyb.decrypt(ByteArrayInputStream(scheduledFile()), Secret.Password(RecoveryKey.format(written).toCharArray())).readBytes()
        }
    }

    @Test fun theWrittenKeyRestoresTheSameBytesTwice() {
        val file = scheduledFile()
        val a = Qyb.decrypt(ByteArrayInputStream(file), Secret.Recovery(RecoveryKey.format(written))).readBytes()
        val b = Qyb.decrypt(ByteArrayInputStream(file), Secret.Recovery(RecoveryKey.format(written))).readBytes()
        assertContentEquals(a, b)
        assertContentEquals((ledgerLine + manifestLine).toByteArray(), a)
    }
}
