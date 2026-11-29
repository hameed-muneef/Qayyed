package app.qayyid.backup

import java.io.ByteArrayInputStream
import java.security.MessageDigest

/**
 * The self-check run on a freshly built backup BEFORE it is written and called "verified" (security review finding 3).
 *
 * A backup file holds the data key wrapped twice: under the password and under the recovery key. The check used to open only the
 * password wrap, so a broken recovery wrap would still have been reported as verified, and the user would find out only on the
 * day the password is forgotten. Now both wraps are opened, the way a restore would open them, and the result must be identical:
 * the recovery key is used in the exact text form the user is shown ([RecoveryKey.format]), so a typo in that format also fails here.
 *
 * Per opened wrap: every chunk must authenticate (reordering or cutting fails), the manifest must be present, the row counts per type must
 * equal both [expectedCounts] and the manifest's own counts, and the SHA-256 of the whole plaintext must equal the other wrap's.
 * Returns false for any problem, never throws.
 */
object BackupCheck {
    fun verify(bytes: ByteArray, password: CharArray, recoveryKey: ByteArray, expectedCounts: Map<String, Long>): Boolean = try {
        val byPassword = open(bytes, Secret.Password(password.copyOf()), expectedCounts)
        val byRecovery = open(bytes, Secret.Recovery(RecoveryKey.format(recoveryKey)), expectedCounts)
        byPassword != null && byRecovery != null && byPassword.contentEquals(byRecovery)
    } catch (e: Exception) { false }

    /** The plaintext hash when this secret opens the file and the content matches [expected]; otherwise null. */
    private fun open(bytes: ByteArray, secret: Secret, expected: Map<String, Long>): ByteArray? {
        val counts = HashMap<String, Long>()
        var manifest: Map<String, Any?>? = null
        val md = MessageDigest.getInstance("SHA-256")
        val plain = Qyb.decrypt(ByteArrayInputStream(bytes), secret)
        val buf = ByteArray(8192)
        val all = java.io.ByteArrayOutputStream()
        while (true) { val n = plain.read(buf); if (n < 0) break; md.update(buf, 0, n); all.write(buf, 0, n) }
        String(all.toByteArray(), Charsets.UTF_8).split('\n').forEach { l ->
            if (l.isEmpty()) return@forEach
            val o = MiniJson.parseObject(l)
            if (o["t"] == "manifest") { @Suppress("UNCHECKED_CAST") manifest = o["r"] as Map<String, Any?> }
            else counts.merge(o["t"] as String, 1L, Long::plus)
        }
        @Suppress("UNCHECKED_CAST") val mc = (manifest?.get("counts") as? Map<String, Any?>)?.mapValues { it.value as Long } ?: return null
        val ok = expected.all { (k, v) -> (counts[k] ?: 0L) == v && (mc[k] ?: 0L) == v } && counts.keys.all { it in expected }
        return if (ok) md.digest() else null
    }
}
