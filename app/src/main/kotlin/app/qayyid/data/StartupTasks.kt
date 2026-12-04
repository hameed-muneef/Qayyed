package app.qayyid.data

/**
 * The three things the app does at every open besides opening the book: refresh the licence, schedule the reminders,
 * schedule the nightly backup. None of them may stop the book from opening, so each one used to be wrapped in an empty
 * catch, and an alarm manager that refused to schedule left the reminder switch on with nothing behind it and no trace
 * anywhere.
 *
 * Each task now reports its own failure through [record] and the app still opens. The record is what a screen would read;
 * nothing shows it yet, because a line in settings is new wording and that is not this fix.
 */
object StartupTasks {
    /** Runs one startup task. True when it finished, false when it threw, which is recorded and never rethrown. */
    suspend fun attempt(name: String, record: (String) -> Unit, block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: Exception) {
            record(name + " " + WriteFailure.logLine(e, System.currentTimeMillis()))
            false
        }
}
