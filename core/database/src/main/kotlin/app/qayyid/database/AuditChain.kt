package app.qayyid.database

import java.security.MessageDigest

/**
 * Tamper-evident audit chain (ADR-008): hash = SHA-256(prev_hash || canonical fields).
 * Detects edits and removals in the middle. It does NOT detect truncation of the tail unless the
 * head hash is stored elsewhere (backup and statements, later).
 */
object AuditChain {
    val GENESIS = ByteArray(32)

    /**
     * [reason] is hashed only when it is present, so every row written before the reason column existed still
     * verifies against its stored hash, while a reason, once recorded, cannot be changed without breaking the chain.
     */
    fun hash(prev: ByteArray, at: Long, actor: String, action: String, type: String, id: String, before: String?, after: String?, reason: String? = null): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(prev)
        val fields = listOf(at.toString(), actor, action, type, id, before ?: "\u0000null", after ?: "\u0000null") + listOfNotNull(reason)
        val canonical = fields.joinToString("\u001f") { it.length.toString() + ":" + it }
        md.update(canonical.toByteArray(Charsets.UTF_8))
        return md.digest()
    }

    /** Returns the seq of the first broken record, or null when the chain is intact. */
    fun firstBroken(rows: List<AuditEntity>): Long? {
        var prev = GENESIS
        for (r in rows) {
            if (!r.prevHash.contentEquals(prev)) return r.seq
            val h = hash(prev, r.at, r.actor, r.action, r.entityType, r.entityId, r.beforeJson, r.afterJson, r.reason)
            if (!h.contentEquals(r.hash)) return r.seq
            prev = r.hash
        }
        return null
    }
}
