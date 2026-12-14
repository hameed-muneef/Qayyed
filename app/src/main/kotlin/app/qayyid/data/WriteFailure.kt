package app.qayyid.data

import app.qayyid.S
import java.io.IOException

/** What a failed write was: a value the book refused, the storage failing, or something else. */
enum class WriteFailureKind { REFUSED, STORAGE, OTHER }

/**
 * A failed write, kept as three facts instead of one: what kind of failure it was, the line the merchant sees, and a
 * log line for the record. The app never crashes on a failed write, which is right, but the reason used to be thrown
 * away: a merchant who typed an amount above the book's limit and one whose phone was full both read "could not save"
 * and did the same thing again.
 *
 * The merchant's line comes from the app's own wording: the two amount refusals keep their lines, and a phone that cannot
 * store the write has its own line, because a retry cannot clear a full disk or a corrupt file. A refusal the app has no
 * line for keeps the generic one.
 */
object WriteFailure {
    fun kindOf(t: Throwable): WriteFailureKind = when (t) {
        is CashLogNotWritten -> kindOf(t.cause ?: t)
        // A constraint is the book refusing the value after the domain checks passed: a trigger's RAISE(ABORT) or a unique
        // index, as when two saves race. It is the only database failure that is a refusal, and its own words carry which
        // trigger or index said no.
        is android.database.sqlite.SQLiteConstraintException -> WriteFailureKind.REFUSED
        is IllegalArgumentException -> WriteFailureKind.REFUSED
        // Every other SQLite failure is the phone, not the value: a full disk, a corrupt file, a file that cannot be opened
        // or read. It is a storage failure and must not be logged as a refusal, because the merchant's next move is not to
        // change what he typed. The class name in the log line is what tells a full disk from a corrupt file.
        is android.database.sqlite.SQLiteException -> WriteFailureKind.STORAGE
        // A settings write that did not reach the disk is the phone, not the value: same kind as an IOException, which is what
        // this used to be before it needed to name the setting without carrying a message.
        is PrefsCommitFailed -> WriteFailureKind.STORAGE
        // Not the value and not the disk: something the app could not do this time and may be able to do next launch.
        is TaskFailed -> WriteFailureKind.OTHER
        is IOException -> WriteFailureKind.STORAGE
        else -> WriteFailureKind.OTHER
    }

    /** The line the merchant sees. Never the exception's own words, which are written for whoever reads the code. */
    fun textOf(t: Throwable): String = when {
        t is IllegalArgumentException && t.message?.contains("above the limit") == true -> S.errTooBig
        t is IllegalArgumentException && t.message?.contains("must be positive") == true -> S.errAmount
        // The cashbook hard-deletes, so the log row is the only record of a deleted movement. When that row cannot be written
        // the delete has already been stopped, and the merchant needs a different sentence from "the save failed": nothing was
        // deleted, and trying again is the safe move.
        t is CashLogNotWritten -> S.errCashLogNotWritten
        // The phone, not the value: the same save fails the same way until there is space or the file is readable again, so
        // the line asks for that instead of promising that a retry will help.
        kindOf(t) == WriteFailureKind.STORAGE -> S.errStorageSave
        else -> S.errGeneric
    }

    /** A cashbook audit row that could not be written. Its cause is what the log records, and its kind is the cause's kind. */
    class CashLogNotWritten(cause: Throwable) : Exception(cause)

    /**
     * A failure the app states itself, with no exception message worth carrying: [code] is a fixed literal from the companion, never a value,
     * so a line built from it can be stored unencrypted like every other.
     *
     * One startup task has no exception of its own to report: arming the reminder alarm. The platform reports nothing for an inexact alarm, so
     * the only observable fact is that the call threw, and that is what the code says. The book-not-opened case deliberately does NOT get a code:
     * there the real exception and its class are the more useful fact, and a code would cost them.
     */
    class TaskFailed(val code: String) : Exception() {
        companion object {
            /**
             * The call that arms the reminder alarm threw. Named for the observable fact and nothing more: the app arms an inexact alarm
             * (setAndAllowWhileIdle), and Android reports no result and offers no readback for it - there is no "did I get a slot" answer to
             * record, and a code that described one would be a claim the platform cannot support. What can be observed is the throw.
             */
            const val SCHEDULE_THREW = "schedule_threw"
        }
    }

    /**
     * A settings write that did not reach the disk, for the named setting ([setting] is a fixed literal in this app, never a
     * value). It exists so the log can still say which switch failed without carrying the message text that used to say it.
     */
    class PrefsCommitFailed(val setting: String) : Exception()

    /** Records [t] with [record] and returns the line the merchant sees for it. Every failed write goes through here, so none is shown without being logged. */
    fun report(t: Throwable, record: (Throwable) -> Unit): String { record(t); return textOf(t) }

    /**
     * A stable code for a failure, from its class and nothing else.
     *
     * The buffers that hold these lines are stored unencrypted, and an exception message can carry an amount, a customer's
     * name or a row value: "allocation exceeds debt amount" is fine, "amount 125000 above the limit for Salem" is not. So the
     * message never reaches the buffer. What is kept is what a reader needs to tell a full disk from a corrupt file from a
     * refusal: the kind, the exception's class, and this code.
     */
    fun codeOf(t: Throwable): String = when (t) {
        is CashLogNotWritten -> "cash_log_not_written" +
            (t.cause?.takeIf { it !== t }?.let { ":" + codeOf(it) } ?: "")
        is PrefsCommitFailed -> "prefs_commit:" + t.setting
        // The code is one of the companion's literals, so this can never carry a value the merchant typed.
        is TaskFailed -> "task:" + t.code
        // A restore the reader refused: WHICH refusal, from the closed set in BackupService.RestoreRefusal. Without this every reader refusal
        // reached the ring as "other", so two different refusals were indistinguishable in the field: the enum was closed and tested, and the
        // one place that would tell them apart collapsed them all. A refusal carrying none says so rather than borrowing another's name.
        is app.qayyid.database.RestoreFailedException -> "restore_refused:" + t.code
        // The swap did not finish, and which of the two shapes it was matters on the next start: in one the files on disk are the restored
        // ones, in the other they are not.
        is app.qayyid.database.SwapIncompleteException ->
            if (t.restoreFinished) "swap_incomplete:finished" else "swap_incomplete:not_finished"
        is android.database.sqlite.SQLiteConstraintException -> "db_constraint"
        is android.database.sqlite.SQLiteException -> "db_storage"
        is IllegalArgumentException -> "value_refused"
        is IOException -> "io"
        else -> "other"
    }

    /**
     * One log line: the kind, the time, the exception's class and its stable code, on one line so a list can hold it. Never the
     * exception's message - see [codeOf].
     */
    fun logLine(t: Throwable, at: Long): String =
        (kindOf(t).name + " " + at + " " + t::class.java.simpleName + " " + codeOf(t))
            .replace('\n', ' ').replace('\r', ' ').trim()

    /**
     * The one line a failed cash-book hand-over writes, from a closed-set code and never a message, a path or a file name.
     *
     * Both paths use it - the hand-over straight after a restore, and the retry at the next start - so the ring says which failure it was in the
     * same words either way. Before this the retry path wrote nothing at all. It builds the line through startupLine, so the sentence the
     * hand-over path already wrote is unchanged to the byte.
     */
    fun handOverLine(bookKey: String, code: String, at: Long = System.currentTimeMillis()): String =
        startupLine("mode " + bookKey + " cashbook hand-over did not apply; the book was restored and the cash book is kept for the next start", TaskFailed(code), at)

    /**
     * A startup line for a task that threw: what the task was, then the same class-and-code line a failed write gets. The
     * callers that used to paste the exception's message into the line use this instead, so the two buffers agree on what a
     * line may contain.
     */
    fun startupLine(task: String, t: Throwable, at: Long = System.currentTimeMillis()): String =
        task + " " + logLine(t, at)

    /**
     * [log] with [line] at the front, keeping only the newest [max]. The oldest falls off, so the list cannot grow. A line
     * that is the same as the newest line apart from its time is not added: a refusal that repeats on every start would
     * otherwise fill the list with copies of itself. Only the newest line is compared, so failures that alternate (A, B, A,
     * B) are all kept until the ten lines are full. A startup line carries its task name in front ("license REFUSED ..."),
     * and the name is compared too, so the same failure in two tasks is two lines.
     */
    fun appended(log: List<String>, line: String, max: Int = 10): List<String> =
        if (log.firstOrNull()?.let { untimed(it) == untimed(line) } == true) log.take(max)
        else (listOf(line) + log).filter { it.isNotBlank() }.take(max)

    /** A log line without its time: "KIND 1700000000000 Class: message" becomes "KIND Class: message", with or without a lowercase task name in front. */
    private fun untimed(line: String) = line.replaceFirst(Regex("^((?:[a-z][a-z ]* )?[A-Z]+) \\d+ "), "$1 ")
}
