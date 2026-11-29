package app.qayyid.backup

/** Raised when a restore could not be staged because the phone is out of storage. Nothing was changed. */
class DiskFullException(cause: Throwable) : Exception("not enough storage", cause)

object DiskFull {
    /** True when [e] or anything it was caused by is an out-of-storage failure (ENOSPC, "No space left", SQLiteFullException). */
    fun isDiskFull(e: Throwable?): Boolean {
        var t = e
        var depth = 0
        while (t != null && depth < 10) {
            val m = t.message ?: ""
            if (t.javaClass.simpleName == "SQLiteFullException" || m.contains("ENOSPC") ||
                m.contains("No space left", ignoreCase = true) || m.contains("database or disk is full", ignoreCase = true)) return true
            t = t.cause; depth++
        }
        return false
    }
}
