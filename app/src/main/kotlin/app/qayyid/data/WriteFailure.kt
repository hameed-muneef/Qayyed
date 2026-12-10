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

    /** Records [t] with [record] and returns the line the merchant sees for it. Every failed write goes through here, so none is shown without being logged. */
    fun report(t: Throwable, record: (Throwable) -> Unit): String { record(t); return textOf(t) }

    /** One log line: the kind, the time and the exception's class and message, on one line so a list can hold it. */
    fun logLine(t: Throwable, at: Long): String =
        (kindOf(t).name + " " + at + " " + t::class.java.simpleName + ": " + t.message.orEmpty())
            .replace('\n', ' ').replace('\r', ' ').trim()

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
