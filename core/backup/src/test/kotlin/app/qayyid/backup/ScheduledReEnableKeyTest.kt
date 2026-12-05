package app.qayyid.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Re-enabling scheduled backup after a reinstall: the app has no stored key any more, so it generates a NEW one and
 * shows it. The files already in the shared folder were written under the key from before the reinstall, and their
 * names carry nothing but a date, so nothing on the device says which key opens which file. This pins that down:
 * the new key cannot open the old files, and the old written key still can.
 */
class ScheduledReEnableKeyTest {
    private val meta = mapOf("created_at" to 1764800000000L, "app_version" to "1.0.0", "db_schema_version" to 4)

    private fun write(key: ByteArray, marker: String): ByteArray {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, null, key, meta, iterations = 1000).use { it.write(marker.toByteArray()) }
        return bo.toByteArray()
    }

    @Test fun aNewKeyCannotOpenTheFilesWrittenUnderTheOldKey() {
        val oldKey = RecoveryKey.generate() // written down before the reinstall
        val newKey = RecoveryKey.generate() // what the app generates when the merchant re-enables
        val oldFile = write(oldKey, "before-reinstall")

        assertContentEquals("before-reinstall".toByteArray(), Qyb.decrypt(ByteArrayInputStream(oldFile), Secret.Recovery(RecoveryKey.format(oldKey))).readBytes())
        assertFailsWith<Exception> {
            Qyb.decrypt(ByteArrayInputStream(oldFile), Secret.Recovery(RecoveryKey.format(newKey))).readBytes()
        }
    }

    @Test fun theFileNameCarriesNoKeyIdentity() {
        // Two files written under different keys are named the same way: a date and nothing else. There is no
        // marker in the name, and the header is unreadable before a secret is given, so the folder cannot tell the
        // merchant which key opens which file.
        val a = AutoBackup.fileName("2026-12-02", BackupMode.BUSINESS)
        val b = AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS)
        assertEquals("qayyid-auto-2026-12-02.qyb", a)
        assertEquals("qayyid-auto-2026-12-03.qyb", b)
        listOf(a, b).forEach { assertTrue(Regex("^qayyid-auto-\\d{4}-\\d{2}-\\d{2}\\.qyb$").matches(it), it) }
    }

    @Test fun rotationWouldDeleteTheOldKeyFilesBeforeTheNewKeyCanOpenThem() {
        // Once the new key is in place, the files the old key wrote are still the newest of ours for a while, but
        // rotation only counts files: after KEEP more runs they are gone, and with them the only copies the old
        // written key could open.
        val files = (1..9).map { AutoBackup.Entry("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), it.toLong()) }
        val del = AutoBackup.toDelete(files, BackupMode.BUSINESS)
        assertEquals(2, del.size)
        assertTrue("d1" in del && "d2" in del)
    }
}
