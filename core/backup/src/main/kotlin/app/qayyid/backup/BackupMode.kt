package app.qayyid.backup

/**
 * The mode a backup file or a run belongs to. A type, not a string, so a typo does not compile. [key] is what the container header
 * carries for PERSONAL (container 6); a BUSINESS file carries no mode key at all and stays at container 5.
 */
enum class BackupMode(val key: String) {
    BUSINESS("business"),
    PERSONAL("personal");

    companion object {
        fun fromKey(k: Any?): BackupMode? = values().firstOrNull { it.key == k }
    }
}
