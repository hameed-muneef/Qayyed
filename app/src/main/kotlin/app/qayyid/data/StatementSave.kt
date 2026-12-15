package app.qayyid.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.qayyid.QayyidApp
import app.qayyid.S
import java.io.OutputStream

/**
 * What a statement save actually did.
 *
 * Four outcomes and one success. The three failures are told apart because the app knows something different about the destination in each,
 * and the merchant's next move differs: write somewhere else, open the file and check it, or nothing at all because nothing was written.
 *
 * A closed set of literals: [code] is what reaches the diagnostics, and it is fixed text, never a value, a path or a message.
 */
enum class StatementSaveOutcome(val code: String) {
    /** Every byte was written. [StatementSaveResult.sizeUnverified] says whether the provider told us how big the file is. */
    SAVED("save_saved"),

    /** The provider returned no stream: no byte of ours was delivered. */
    NOT_WRITTEN_NO_STREAM("save_no_stream"),

    /** Opening the destination threw - a revoked permission looks like this: no byte of ours was delivered. */
    NOT_WRITTEN_OPEN_THREW("save_open_threw"),

    /**
     * We held the stream and a write or the close threw. The destination's contents are unknown, which is not the same as safely absent:
     * the picker or the provider may already have created the file, and part of it may be written.
     */
    DESTINATION_UNCERTAIN("save_uncertain"),

    /** The write completed and the provider reports a size that differs from what we wrote, in either direction. */
    SIZE_MISMATCH("save_size_mismatch"),
    ;

    val failed: Boolean get() = this != SAVED
}

/** The result of one save attempt, with what the app can honestly say about it afterwards. */
data class StatementSaveResult(
    val outcome: StatementSaveOutcome,
    val bytesWritten: Int = 0,
    val reportedSize: Long? = null,
    /** True only for a completed write whose size the provider could not report. */
    val sizeUnverified: Boolean = false,
    /** The mode the app asked for: [StatementSave.MODE_WRITE], or [StatementSave.MODE_TRUNCATE] on a retry of the same file. */
    val mode: String = StatementSave.MODE_WRITE,
) {
    val saved: Boolean get() = outcome == StatementSaveOutcome.SAVED
}

/**
 * Writing an exported statement to the file the merchant picked. One place, because the two screens that export statements used to each carry
 * their own copy of this, and only one of them checked that the write happened.
 *
 * The rule: [StatementSaveOutcome.SAVED] only when every byte was written. A provider that answers with no stream, an open that throws, a
 * write or a close that throws, and a completed write whose reported size disagrees with the bytes are each a different outcome, and only the
 * first is a success.
 */
object StatementSave {
    /** The mode the app asks for on a first attempt. */
    const val MODE_WRITE = "w"

    /**
     * The mode it asks for when the merchant retries on the same file the picker returned. Whether a provider honours it is the provider's
     * business and is not promised anywhere: this is what the app asks for, which is the only thing the app controls.
     */
    const val MODE_TRUNCATE = "wt"

    /**
     * Writes [bytes] to the stream [open] returns for [mode] and closes it. [open] is called inside the same guard as the write, because
     * opening is where a refused permission shows up.
     *
     * [reportedSize] is read only after a completed write, and answers the size the destination reports, or null when it cannot report one.
     * [retrySameFile] is true only when this is a retry on the same file the picker returned.
     */
    fun save(
        bytes: ByteArray,
        retrySameFile: Boolean = false,
        reportedSize: () -> Long? = { null },
        open: (mode: String) -> OutputStream?,
    ): StatementSaveResult {
        val mode = if (retrySameFile) MODE_TRUNCATE else MODE_WRITE
        val out = try {
            open(mode)
        } catch (_: Exception) {
            // A revoked permission, a provider that refuses the mode: nothing of ours was delivered.
            return StatementSaveResult(StatementSaveOutcome.NOT_WRITTEN_OPEN_THREW, mode = mode)
        } ?: return StatementSaveResult(StatementSaveOutcome.NOT_WRITTEN_NO_STREAM, mode = mode)

        try {
            out.use { it.write(bytes) }
        } catch (_: Exception) {
            // The stream was ours and the write or the close failed: what is on disk now is unknown.
            return StatementSaveResult(StatementSaveOutcome.DESTINATION_UNCERTAIN, bytesWritten = bytes.size, mode = mode)
        }

        val reported = try {
            reportedSize()
        } catch (_: Exception) {
            null
        }
        return when {
            reported == null -> StatementSaveResult(StatementSaveOutcome.SAVED, bytes.size, null, sizeUnverified = true, mode = mode)
            reported != bytes.size.toLong() -> StatementSaveResult(StatementSaveOutcome.SIZE_MISMATCH, bytes.size, reported, mode = mode)
            else -> StatementSaveResult(StatementSaveOutcome.SAVED, bytes.size, reported, mode = mode)
        }
    }

    /**
     * The merchant's line for a result. [fileName] is the display name the picker gave, or null when it gave none: the uncertain sentences
     * then say "the file you chose" rather than inventing a name out of an opaque document id.
     */
    fun sentenceOf(result: StatementSaveResult, fileName: String?): String = when (result.outcome) {
        StatementSaveOutcome.SAVED -> if (result.sizeUnverified) S.statementSavedUnverified else S.statementSaved
        StatementSaveOutcome.NOT_WRITTEN_NO_STREAM -> S.statementNotSavedNoFile
        StatementSaveOutcome.NOT_WRITTEN_OPEN_THREW -> S.statementNotSavedOpen
        StatementSaveOutcome.DESTINATION_UNCERTAIN -> S.statementIncomplete(fileName ?: S.statementTheFileYouChose)
        StatementSaveOutcome.SIZE_MISMATCH -> S.statementSizeMismatch(fileName ?: S.statementTheFileYouChose)
    }

    /**
     * The one diagnostic line a failed save writes, or null on success - a success writes nothing at all. It carries the kind, the class and
     * the outcome's fixed code, and never a message, a file name or a URI: the ring is stored unencrypted.
     */
    fun logLineOf(result: StatementSaveResult, at: Long = System.currentTimeMillis()): String? =
        if (!result.outcome.failed) null
        else WriteFailure.startupLine("statement save did not complete", WriteFailure.TaskFailed(result.outcome.code), at)

    /** Files a failed save's line in the current book's own ring. Silent on success and never throws: a diagnostic is not worth a crash. */
    fun record(ctx: Context, result: StatementSaveResult) {
        val line = logLineOf(result) ?: return
        runCatching {
            val app = ctx.applicationContext as QayyidApp
            app.prefsOf(app.mode()).recordStartupFailure(line)
        }
    }

    /**
     * The name the picker gave the file, or null. The last path segment is deliberately NOT used as a fallback: a document URI's last segment
     * is usually an opaque id, and a sentence naming "a1b2c3" is worse than one that says "the file you chose".
     */
    fun pickerDisplayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()
}
