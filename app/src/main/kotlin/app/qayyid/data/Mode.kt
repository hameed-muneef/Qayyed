package app.qayyid.data

import app.qayyid.database.DbSlot

/**
 * The two modes of the app. Each has its OWN database, key file, cashbook files and prefs keys; nothing is shared between them
 * except the install-level settings (PIN, license, language, theme). [key] is what is saved in prefs and in the saved route stack.
 * The business mode has exactly the names an install already has, so an existing install is the business mode with no migration.
 */
enum class Mode(
    val key: String,
    val slot: DbSlot,
    val cashStem: String,
    val prefPrefix: String,
    val backup: app.qayyid.backup.BackupMode,
    /** The budgets file stem: one file per book, for the same reason the cashbook has one. */
    val budgetStem: String,
) {
    BUSINESS("business", DbSlot.BUSINESS, "cashbook", "", app.qayyid.backup.BackupMode.BUSINESS, "budgets"),
    PERSONAL("personal", DbSlot.PERSONAL, "cashbook.personal", "p_", app.qayyid.backup.BackupMode.PERSONAL, "budgets.personal");

    companion object {
        /** An unknown or missing value reads as business: that is what an install without the pref is. */
        fun fromKey(k: String?): Mode = values().firstOrNull { it.key == k } ?: BUSINESS
    }
}
