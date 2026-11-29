package app.qayyid.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Security review finding 3: "verified" must mean the backup opens with the password AND with the recovery key. */
class BackupCheckTest {
    private val meta = mapOf("created_at" to 1L, "app_version" to "0.0.1", "db_schema_version" to 1)
    private val pw = "correct horse".toCharArray()
    private val rk = RecoveryKey.generate()
    private val counts = linkedMapOf("party" to 3L, "ledger_entry" to 2L)

    private fun lines(n: Map<String, Long>, manifestCounts: Map<String, Long>? = n, withManifest: Boolean = true): ByteArray {
        val sb = StringBuilder()
        for ((t, c) in n) repeat(c.toInt()) { i -> sb.append(MiniJson.write(linkedMapOf("t" to t, "r" to linkedMapOf("id" to i.toLong(), "pad" to "x".repeat(40))))).append('\n') }
        if (withManifest) sb.append(MiniJson.write(linkedMapOf("t" to "manifest", "r" to linkedMapOf("counts" to manifestCounts)))).append('\n')
        return sb.toString().toByteArray()
    }
    private fun seal(plain: ByteArray, key: ByteArray = rk, password: CharArray = pw): ByteArray {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, password, key, meta, iterations = 1000).use { it.write(plain) }
        return bo.toByteArray()
    }
    private fun good() = seal(lines(counts))

    @Test fun backupThatOpensBothWaysIsVerified() {
        assertTrue(BackupCheck.verify(good(), pw, rk, counts))
    }

    @Test fun manyChunksStillVerify() {
        val big = linkedMapOf("party" to 3000L, "ledger_entry" to 1000L)
        val f = seal(lines(big)); assertTrue(f.size > Qyb.CHUNK * 2)
        assertTrue(BackupCheck.verify(f, pw, rk, big))
    }

    @Test fun recoveryKeyThatDoesNotOpenTheBackupIsNotVerified() {
        // The file was written with another recovery key than the one the user is shown. The password still opens it,
        // so the old password-only check would have said "verified".
        val file = seal(lines(counts), key = RecoveryKey.generate())
        assertEquals(6, Qyb.decrypt(ByteArrayInputStream(file), Secret.Password(pw.copyOf())).bufferedReader().readLines().size) // 5 rows + manifest: the password opens it
        assertFalse(BackupCheck.verify(file, pw, rk, counts))
    }

    @Test fun editedRecoveryWrapInTheHeaderIsNotVerified() {
        val file = good()
        val headerLen = java.nio.ByteBuffer.wrap(file, 8, 4).int
        val header = String(file, 12, headerLen, Charsets.UTF_8)
        val at = header.lastIndexOf("\"wrapped_key\":\"") + "\"wrapped_key\":\"".length // the last wrap is the recovery one
        assertTrue(header.contains("recovery"))
        val bad = file.copyOf(); val pos = 12 + header.substring(0, at).toByteArray().size
        bad[pos] = if (bad[pos] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte()
        assertFalse(BackupCheck.verify(bad, pw, rk, counts))
    }

    @Test fun wrongPasswordIsNotVerified() {
        assertFalse(BackupCheck.verify(good(), "other".toCharArray(), rk, counts))
    }

    @Test fun rowCountsMustMatchTheSummary() {
        assertFalse(BackupCheck.verify(good(), pw, rk, linkedMapOf("party" to 3L, "ledger_entry" to 3L)))
        assertFalse(BackupCheck.verify(good(), pw, rk, linkedMapOf("party" to 3L)))             // file has a type the summary lacks
        assertFalse(BackupCheck.verify(good(), pw, rk, linkedMapOf("party" to 3L, "ledger_entry" to 2L, "audit_log" to 1L)))
    }

    @Test fun manifestCountsMustMatchToo() {
        val file = seal(lines(counts, manifestCounts = linkedMapOf("party" to 3L, "ledger_entry" to 9L)))
        assertFalse(BackupCheck.verify(file, pw, rk, counts))
    }

    @Test fun missingManifestIsNotVerified() {
        assertFalse(BackupCheck.verify(seal(lines(counts, withManifest = false)), pw, rk, counts))
    }

    @Test fun truncatedOrDamagedFileIsNotVerified() {
        val f = good()
        assertFalse(BackupCheck.verify(f.copyOf(f.size - 5), pw, rk, counts))
        val d = f.copyOf(); d[d.size - 3] = (d[d.size - 3] + 1).toByte()
        assertFalse(BackupCheck.verify(d, pw, rk, counts))
        assertFalse(BackupCheck.verify(ByteArray(0), pw, rk, counts))
    }

    @Test fun emptyDatabaseBackupVerifies() {
        assertTrue(BackupCheck.verify(seal(lines(emptyMap())), pw, rk, emptyMap()))
    }

    @Test fun theCallersPasswordArrayIsLeftAlone() {
        val p = pw.copyOf(); BackupCheck.verify(good(), p, rk, counts)
        assertEquals(String(pw), String(p))
    }
}
