package app.qayyid.data

import android.content.Context
import app.qayyid.database.KeyWrapper
import app.qayyid.domain.Budgets
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Where the budgets live: one encrypted file per book, beside the cashbook, with the same key wrapper.
 *
 * Encrypted and per mode for the same reasons the cashbook is: a budget names a person and what a household spends, which is not
 * something to leave in plain text, and the business book and the personal book must not read each other's. The file is written to
 * a temporary name and renamed over the real one, so a failure halfway leaves the previous budgets whole rather than half a file.
 *
 * NOT IN THE ENCRYPTED BACKUP YET. The backup carries the ledger database; a budget lives outside it, so a restore onto a new phone
 * would bring every entry back with no budgets. That is a gap this slice does not close, and it is written here so nobody reads the
 * feature as finished.
 */
class BudgetStore(
    private val dir: File,
    private val wrapper: KeyWrapper,
    /** The file stem, per book: "budgets" for the business book, its own for another. */
    private val stem: String,
) {
    constructor(app: Context, mode: Mode, wrapper: KeyWrapper) : this(app.noBackupFilesDir, wrapper, mode.budgetStem)

    private val file = File(dir, "$stem.enc")
    private val temp = File(dir, "$stem.enc.part")

    /** The stored budgets, or none when the file is absent. A file that cannot be read is an empty list, never a crash on Home. */
    fun load(): List<Budgets.Budget> = loadOrNull() ?: emptyList()

    /**
     * The stored budgets, or null when a file is there and cannot be read. The distinction matters: "no budgets" and "budgets I could
     * not read" look identical on the screen, and the second one is a defect. Null is what lets the caller say which it is.
     */
    fun loadOrNull(): List<Budgets.Budget>? {
        if (!file.isFile) return emptyList()
        return runCatching { decode(String(wrapper.unwrap(file.readBytes()), Charsets.UTF_8)) }.getOrNull()
    }

    /**
     * Writes the whole list, replacing what was there. Returns false rather than throwing, so the screen can say it failed.
     *
     * The rename is the whole replacement: on Android it puts the temp file over the real one in one step, and a rename that fails
     * leaves the previous file exactly as it was. This used to delete the real file first and then rename, which opened the one
     * window the doc comment above claims is protected - a delete that worked and a rename that did not left no budgets file at
     * all, with the new list sitting in a .part nothing ever reads. Every edit rewrites the whole list, so that window sat on the
     * path he uses to correct a budget.
     */
    fun save(budgets: List<Budgets.Budget>, replaceUnreadable: Boolean = false): Boolean {
        // A file that is there and cannot be decoded is the merchant's own budgets. Replacing it because it would not parse is
        // the one write in this class that destroys the only copy, so it is refused here and not only on the screens that
        // happen to ask first (audit, 20 Dec 2026). A caller with a reason to overwrite says so.
        if (!replaceUnreadable && unreadable()) return false
        return runCatching {
            dir.mkdirs()
            val bytes = wrapper.wrap(write(budgets).toString().toByteArray(Charsets.UTF_8))
            // Synced before the rename: a rename that lands while the bytes are still in the page cache survives a process kill
            // and not a power loss, and the whole point of the rename is that the file is either the old list or the new one.
            java.io.FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            temp.renameTo(file)
        }.getOrDefault(false)
    }

    /** True when a budgets file is there and cannot be decoded: "no budgets" and "budgets I could not read" are not the same thing. */
    fun unreadable(): Boolean = file.isFile && loadOrNull() == null

    /**
     * The record a backup can carry: null when the file is absent AND when it cannot be read, with [unreadable] telling the two apart.
     *
     * It does not throw, and that is the point: a backup that refused to run because one plan file would not open cost the merchant the
     * ledger and the cashbook too, and the restore that would repair the plan file needs a backup he cannot make (main, 22 Dec 2026).
     * The caller asks [unreadable], carries what it can, and says in the result which part it left behind.
     */
    fun backupRecord(): Map<String, Any?>? = if (!file.isFile) null else loadOrNull()?.let { toMap(it) }

    /** Replaces the whole file with the budgets a backup carried, the same whole-list write every edit uses. */
    fun applyBackupRecord(record: Map<String, Any?>, replaceUnreadable: Boolean = false): Boolean = save(fromMap(record), replaceUnreadable)

    companion object {
        /** The JSON shape, kept here so the file format has one owner. Versioned from the first write: a later field can be added without guessing. */
        private const val VERSION = 1

        /** The record shape the backup carries: the same fields as the file, as plain values so the envelope can write them. */
        internal fun toMap(budgets: List<Budgets.Budget>): Map<String, Any?> = mapOf(
            "version" to VERSION,
            "budgets" to budgets.map { b ->
                mapOf(
                    "id" to b.id,
                    "name" to b.name,
                    "currency" to b.currency,
                    "start" to b.period.start,
                    "end" to b.period.end,
                    "lines" to b.lines.map { l ->
                        mapOf(
                            "category" to l.category,
                            "budgeted_minor" to l.budgetedMinor,
                            "responsible" to l.responsible,
                            "party_id" to l.partyId,
                        )
                    },
                )
            },
        )

        /**
         * Reads a record [toMap] wrote. A record this build cannot read is refused with [IllegalArgumentException] rather than read as an
         * empty list: an empty list would look exactly like a book whose budgets were deleted, and the restore would clear his.
         */
        internal fun fromMap(record: Map<String, Any?>): List<Budgets.Budget> {
            val rows = record["budgets"] as? List<*> ?: throw IllegalArgumentException("budgets record has no list")
            // One unreadable row refuses the whole record, the way the cashbook record is refused: skipping it restored the
            // rest and reported success, so a merchant lost one budget and was told the restore worked (17 Dec 2026).
            return rows.map { row ->
                val o = row as? Map<*, *> ?: throw IllegalArgumentException("budgets record holds a row that is not a budget")
                val period = runCatching { Budgets.Period(o["start"] as? String ?: "", o["end"] as? String ?: "") }.getOrNull()
                    ?: throw IllegalArgumentException("budgets record holds a budget with an unreadable period")
                val lines = (o["lines"] as? List<*>).orEmpty().map { l ->
                    val lo = l as? Map<*, *> ?: throw IllegalArgumentException("budgets record holds a line that is not a line")
                    // Trimmed on the way in: a category or a name that arrives with a space around it is a different key from the same
                    // words typed cleanly, so it would open a second line for a category the budget already has, and a person would appear
                    // twice in the by-person view (19 Dec 2026).
                    val category = (lo["category"] as? String)?.trim()?.takeIf { it.isNotBlank() }
                        ?: throw IllegalArgumentException("budgets record holds a line with no category")
                    // Refused, not coerced: a restore that wrote 0 where the backup held an amount he set is the same loss as the
                    // decoder turning a bad amount into zero, through a different door. A negative amount is refused for the same reason
                    // (audit, 19 Dec 2026).
                    val amount = (lo["budgeted_minor"] as? Number)?.toLong()
                        ?: throw IllegalArgumentException("budgets record holds a line with no amount")
                    if (amount < 0L) throw IllegalArgumentException("budgets record holds a line with a negative amount")
                    Budgets.Line(category, amount,
                        (lo["responsible"] as? String)?.trim() ?: "", (lo["party_id"] as? String)?.trim()?.ifBlank { null })
                }
                // An id or a currency that is not there restores a budget the screen cannot open, edit or delete, so the record is
                // refused rather than restored half-usable (audit, 19 Dec 2026).
                val id = ((o["id"] as? String) ?: (o["name"] as? String))?.trim().orEmpty()
                if (id.isBlank()) throw IllegalArgumentException("budgets record holds a budget with no id")
                val currency = (o["currency"] as? String)?.trim().orEmpty()
                if (currency.isBlank()) throw IllegalArgumentException("budgets record holds a budget with no currency")
                Budgets.Budget(id, o["name"] as? String ?: "", currency, period, lines)
            }
        }

        internal fun write(budgets: List<Budgets.Budget>): JSONObject {
            val arr = JSONArray()
            for (b in budgets) {
                val lines = JSONArray()
                for (l in b.lines) {
                    lines.put(JSONObject().apply {
                        put("category", l.category)
                        put("budgeted_minor", l.budgetedMinor)
                        put("responsible", l.responsible)
                        // A party is optional: "أمينة" on the groceries without her being a customer in the book.
                        if (l.partyId != null) put("party_id", l.partyId)
                    })
                }
                arr.put(JSONObject().apply {
                    put("id", b.id)
                    put("name", b.name)
                    put("currency", b.currency)
                    put("start", b.period.start)
                    put("end", b.period.end)
                    put("lines", lines)
                })
            }
            return JSONObject().put("version", VERSION).put("budgets", arr)
        }

        /**
         * The bytes of a stored file as budgets.
         *
         * [write] returns an object that holds the version and the list, and this is the matching reader. The reader used to parse the file
         * as a bare array, which threw on every file this store has ever written, and the caller's runCatching turned that into an empty
         * list: a budget made in one run was gone the next time the app opened. The old reader could never have read a bare array either -
         * nothing ever wrote one - so the object is the only shape there is.
         */
        internal fun decode(text: String): List<Budgets.Budget> {
            val arr = JSONObject(text).optJSONArray("budgets")
                ?: throw IllegalStateException("budgets file carries no budgets array")
            // Strictness lives here and not in read(): the same reader serves the backup record, and a restore must not be made to throw
            // because of a rule about the file on disk. Every record is checked before any of it is used.
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: throw IllegalStateException("budgets record " + i + " is not an object")
                // A record with no id or no currency reads as a budget the screen cannot open, edit or delete: it would be drawn and
                // then match nothing, so it counts as unreadable rather than as data (audit, 19 Dec 2026).
                if (o.optString("id").isBlank()) throw IllegalStateException("budgets record " + i + " has no id")
                if (o.optString("currency").isBlank()) throw IllegalStateException("budgets record " + i + " has no currency")
                runCatching { Budgets.Period(o.optString("start"), o.optString("end")) }
                    .getOrElse { throw IllegalStateException("budgets record " + i + " has a period that does not read") }
                val linesJson = o.optJSONArray("lines") ?: JSONArray()
                for (j in 0 until linesJson.length()) {
                    val l = linesJson.optJSONObject(j) ?: throw IllegalStateException("budgets record " + i + " line " + j + " is not an object")
                    // A line with no category is dropped by the reader, so the record would come back one line shorter and the next save
                    // would write that shorter record back: the same partial loss as a dropped budget, one level down (audit, 19 Dec 2026).
                    if (l.optString("category").trim().isBlank()) {
                        throw IllegalStateException("budgets record " + i + " line " + j + " has no category")
                    }
                    val raw = l.opt("budgeted_minor")
                    // An amount that did not parse, or is not there at all, must not become zero: a budget whose amount silently turned
                    // into 0 looks like real data and is worse than one that refused to load. A negative amount is refused for the same
                    // reason - the reader clamps it to 0, which is a different number from the one in the file (audit, 19 Dec 2026).
                    if (raw !is Number) {
                        throw IllegalStateException("budgets record " + i + " line " + j + " has an amount that is not a number")
                    }
                    if (raw.toLong() < 0L) {
                        throw IllegalStateException("budgets record " + i + " line " + j + " has a negative amount")
                    }
                }
            }
            val out = read(arr)
            // A file that yields fewer budgets than it holds is not a shorter book: the next save writes that shorter list back and the
            // records that did not decode are gone, silently (audit, 19 Dec 2026). Any record that fails to decode makes the whole file
            // unreadable - protecting his data beats drawing the part we could read over the part we could not.
            if (out.size < arr.length()) {
                throw IllegalStateException("budgets file holds " + arr.length() + " records and only " + out.size + " read")
            }
            return out
        }

        /** Reads the budgets out of the array [write] put them in. A budget whose dates or amounts do not read is dropped rather than crashing the screen. */
        internal fun read(arr: JSONArray): List<Budgets.Budget> = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val period = runCatching { Budgets.Period(o.optString("start"), o.optString("end")) }.getOrNull() ?: continue
                val linesJson = o.optJSONArray("lines") ?: JSONArray()
                val lines = buildList {
                    for (j in 0 until linesJson.length()) {
                        val l = linesJson.optJSONObject(j) ?: continue
                        // Trimmed here as well as in the record reader above: a category with a space around it is a different key from
                        // the same words typed cleanly, so it opens a second line for a category the budget already has, and a person appears
                        // twice in the by-person view under two spellings of one name (19 Dec 2026).
                        val category = l.optString("category").trim()
                        if (category.isBlank()) continue
                        add(
                            Budgets.Line(
                                category = category,
                                budgetedMinor = l.optLong("budgeted_minor", 0L).coerceAtLeast(0L),
                                responsible = l.optString("responsible").trim(),
                                partyId = l.optString("party_id").trim().ifBlank { null },
                            ),
                        )
                    }
                }
                add(
                    Budgets.Budget(
                        id = o.optString("id").ifBlank { o.optString("name") },
                        name = o.optString("name"),
                        currency = o.optString("currency"),
                        period = period,
                        lines = lines,
                    ),
                )
            }
        }
    }
}
