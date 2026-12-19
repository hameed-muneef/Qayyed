package app.qayyid.data

/**
 * The one place a budget write is decided, so the refusal can be proved instead of read.
 *
 * [readable] asks the file whether it can be read at the moment of writing - not when the screen opened - and [save] is only called when
 * it can. The screen's add, edit and delete all go through here, which is what lets a JVM case hand it an unreadable file and assert that
 * nothing was written: the old code called the save directly and would fail that case (audit, 19 Dec 2026).
 */
const val BUDGET_UNREADABLE = 0
const val BUDGET_SAVED = 1
const val BUDGET_WRITE_FAILED = 2

/**
 * The answer says which failure it was, not only that it failed: a file that cannot be read is not a write that did not happen, and the
 * merchant is owed the difference - trying again will not help the first, and it will help the second (audit, 19 Dec 2026).
 */
fun budgetWrite(readable: () -> Boolean, save: () -> Boolean): Int =
    if (!readable()) BUDGET_UNREADABLE else if (save()) BUDGET_SAVED else BUDGET_WRITE_FAILED
