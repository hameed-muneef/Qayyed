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
    fun load(): List<Budgets.Budget> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val text = String(wrapper.unwrap(file.readBytes()), Charsets.UTF_8)
            read(JSONArray(text))
        }.getOrDefault(emptyList())
    }

    /** Writes the whole list, replacing what was there. Returns false rather than throwing, so the screen can say it failed. */
    fun save(budgets: List<Budgets.Budget>): Boolean = runCatching {
        dir.mkdirs()
        val bytes = wrapper.wrap(write(budgets).toString().toByteArray(Charsets.UTF_8))
        temp.writeBytes(bytes)
        if (file.exists() && !file.delete()) return false
        temp.renameTo(file)
    }.getOrDefault(false)

    companion object {
        /** The JSON shape, kept here so the file format has one owner. Versioned from the first write: a later field can be added without guessing. */
        private const val VERSION = 1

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

        /** Reads what [write] wrote. A budget whose dates or amounts do not read is dropped rather than crashing the screen. */
        internal fun read(arr: JSONArray): List<Budgets.Budget> = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val period = runCatching { Budgets.Period(o.optString("start"), o.optString("end")) }.getOrNull() ?: continue
                val linesJson = o.optJSONArray("lines") ?: JSONArray()
                val lines = buildList {
                    for (j in 0 until linesJson.length()) {
                        val l = linesJson.optJSONObject(j) ?: continue
                        val category = l.optString("category")
                        if (category.isBlank()) continue
                        add(
                            Budgets.Line(
                                category = category,
                                budgetedMinor = l.optLong("budgeted_minor", 0L).coerceAtLeast(0L),
                                responsible = l.optString("responsible"),
                                partyId = l.optString("party_id").ifBlank { null },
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
