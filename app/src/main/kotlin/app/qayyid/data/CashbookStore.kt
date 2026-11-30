package app.qayyid.data

import app.qayyid.QayyidApp
import app.qayyid.domain.Side
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class CashKind { INCOME, EXPENSE }

enum class CashSource { MANUAL, AUTO_CUSTOMER, AUTO_SUPPLIER }

data class CashEntry(
    val id: String,
    val kind: CashKind,
    val category: String,
    val currency: String,
    val amountMinor: Long,
    val dateIso: String,
    val note: String? = null,
)

data class CashItem(
    val id: String,
    val kind: CashKind,
    val source: CashSource,
    val category: String,
    val currency: String,
    val amountMinor: Long,
    val dateIso: String,
    val note: String? = null,
    val partyName: String? = null,
    val linkedEntryId: String? = null,
)

data class CashbookSnapshot(
    val entries: List<CashEntry>,
    val incomeCats: List<String> = DEFAULT_INCOME_CATS,
    val expenseCats: List<String> = DEFAULT_EXPENSE_CATS,
) {
    fun categoriesFor(kind: CashKind): List<String> {
        val list = if (kind == CashKind.INCOME) incomeCats else expenseCats
        return if (list.isNotEmpty()) list else if (kind == CashKind.INCOME) DEFAULT_INCOME_CATS else DEFAULT_EXPENSE_CATS
    }

    companion object {
        val DEFAULT_INCOME_CATS = listOf(
            "مبيعات نقدية",
            "إيرادات خدمات",
            "رأس مال / إيداع",
            "مدخول آخر",
        )
        val DEFAULT_EXPENSE_CATS = listOf(
            "إيجار",
            "كهرباء وماء",
            "رواتب",
            "نقل ومواصلات",
            "بضاعة نقدية",
            "صيانة",
            "سحب شخصي",
            "مصروف آخر",
        )
        val EMPTY = CashbookSnapshot(emptyList(), DEFAULT_INCOME_CATS, DEFAULT_EXPENSE_CATS)
    }
}

data class CashCategoryBreakdown(
    val category: String,
    val amountMinor: Long,
    val fraction: Float,
    val isAuto: Boolean,
)

data class CashSummary(
    val incomeMinor: Long,
    val expenseMinor: Long,
    val netMinor: Long,
    val items: List<CashItem>,
    val expenseBreakdown: List<CashCategoryBreakdown>,
    val incomeBreakdown: List<CashCategoryBreakdown>,
)

/** Builds the unified cashbook feed combining manual cash entries with live customer/supplier payments. */
object CashbookAggregator {
    fun unifiedItems(ledger: Snapshot, cash: CashbookSnapshot): List<CashItem> {
        val out = ArrayList<CashItem>(cash.entries.size + 32)
        for (c in cash.entries) {
            out += CashItem(
                id = c.id,
                kind = c.kind,
                source = CashSource.MANUAL,
                category = c.category,
                currency = c.currency,
                amountMinor = c.amountMinor,
                dateIso = c.dateIso,
                note = c.note,
            )
        }
        val rev = ledger.reversedIds
        for (e in ledger.entries) {
            if (e.type != "PAYMENT" || e.id in rev) continue
            val isCustomer = e.side == Side.RECEIVABLE.name
            val partyName = ledger.party(e.partyId)?.name
            out += CashItem(
                id = "auto_${e.id}",
                kind = if (isCustomer) CashKind.INCOME else CashKind.EXPENSE,
                source = if (isCustomer) CashSource.AUTO_CUSTOMER else CashSource.AUTO_SUPPLIER,
                category = if (isCustomer) "تحصيل عملاء" else "سداد موردين",
                currency = e.currency,
                amountMinor = e.amountMinor,
                dateIso = e.entryDate,
                note = e.description,
                partyName = partyName,
                linkedEntryId = e.id,
            )
        }
        return out.sortedWith(compareByDescending<CashItem> { it.dateIso }.thenByDescending { it.id })
    }

    fun currencies(ledger: Snapshot, cash: CashbookSnapshot): List<String> {
        val set = LinkedHashSet<String>()
        for (c in ledger.activeCurrencies()) set += c
        for (e in cash.entries) set += e.currency
        for (c in ledger.currencies) set += c
        set += "USD"
        return set.toList()
    }

    fun summarize(
        items: List<CashItem>,
        currency: String,
        fromIso: String? = null,
        toIso: String? = null,
    ): CashSummary {
        val filtered = items.filter { it.currency == currency && (fromIso == null || it.dateIso >= fromIso) && (toIso == null || it.dateIso <= toIso) }
        var inc = 0L
        var exp = 0L
        val expMap = LinkedHashMap<String, Pair<Long, Boolean>>()
        val incMap = LinkedHashMap<String, Pair<Long, Boolean>>()
        for (it in filtered) {
            val isAuto = it.source != CashSource.MANUAL
            if (it.kind == CashKind.INCOME) {
                inc += it.amountMinor
                val prev = incMap[it.category]
                incMap[it.category] = ((prev?.first ?: 0L) + it.amountMinor) to (prev?.second ?: isAuto)
            } else {
                exp += it.amountMinor
                val prev = expMap[it.category]
                expMap[it.category] = ((prev?.first ?: 0L) + it.amountMinor) to (prev?.second ?: isAuto)
            }
        }
        fun toBreakdown(map: Map<String, Pair<Long, Boolean>>, total: Long): List<CashCategoryBreakdown> =
            map.entries
                .sortedByDescending { it.value.first }
                .map { (cat, pair) ->
                    CashCategoryBreakdown(
                        category = cat,
                        amountMinor = pair.first,
                        fraction = if (total > 0L) (pair.first.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f,
                        isAuto = pair.second,
                    )
                }
        return CashSummary(
            incomeMinor = inc,
            expenseMinor = exp,
            netMinor = inc - exp,
            items = filtered,
            expenseBreakdown = toBreakdown(expMap, exp),
            incomeBreakdown = toBreakdown(incMap, inc),
        )
    }
}

/** Local private JSON persistence for manual Cashbook entries and user-defined categories. */
class CashbookStore(app: QayyidApp) {
    private val file = File(app.filesDir, "qayyid_cashbook.json")
    private val tmpFile = File(app.filesDir, "qayyid_cashbook.json.tmp")

    @Synchronized
    fun snapshot(): CashbookSnapshot {
        if (!file.exists()) return CashbookSnapshot.EMPTY
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val entriesArr = root.optJSONArray("entries") ?: JSONArray()
            val entries = ArrayList<CashEntry>(entriesArr.length())
            for (i in 0 until entriesArr.length()) {
                val o = entriesArr.optJSONObject(i) ?: continue
                val kind = if (o.optString("kind") == "INCOME") CashKind.INCOME else CashKind.EXPENSE
                entries += CashEntry(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    kind = kind,
                    category = o.optString("category", if (kind == CashKind.INCOME) "مدخول آخر" else "مصروف آخر"),
                    currency = o.optString("currency", "YER"),
                    amountMinor = o.optLong("amountMinor", 0L),
                    dateIso = o.optString("dateIso", LocalClock.today().toString()),
                    note = o.optString("note", "").takeIf { it.isNotBlank() },
                )
            }
            fun readList(key: String): List<String>? {
                val arr = root.optJSONArray(key) ?: return null
                return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }.distinct()
            }
            val savedInc = readList("incomeCats")
            val savedExp = readList("expenseCats")
            val incCats = if (!savedInc.isNullOrEmpty()) savedInc else (CashbookSnapshot.DEFAULT_INCOME_CATS + (readList("customIncomeCats") ?: emptyList())).distinct()
            val expCats = if (!savedExp.isNullOrEmpty()) savedExp else (CashbookSnapshot.DEFAULT_EXPENSE_CATS + (readList("customExpenseCats") ?: emptyList())).distinct()
            CashbookSnapshot(
                entries = entries,
                incomeCats = incCats,
                expenseCats = expCats,
            )
        } catch (_: Exception) {
            CashbookSnapshot.EMPTY
        }
    }

    @Synchronized
    private fun save(snap: CashbookSnapshot) {
        val root = JSONObject()
        val arr = JSONArray()
        for (e in snap.entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("kind", e.kind.name)
                    put("category", e.category)
                    put("currency", e.currency)
                    put("amountMinor", e.amountMinor)
                    put("dateIso", e.dateIso)
                    if (!e.note.isNullOrBlank()) put("note", e.note)
                },
            )
        }
        root.put("entries", arr)
        root.put("incomeCats", JSONArray(snap.incomeCats))
        root.put("expenseCats", JSONArray(snap.expenseCats))
        tmpFile.writeText(root.toString(), Charsets.UTF_8)
        if (!tmpFile.renameTo(file)) {
            file.writeText(root.toString(), Charsets.UTF_8)
            tmpFile.delete()
        }
    }

    @Synchronized
    fun addEntry(kind: CashKind, category: String, currency: String, amountMinor: Long, dateIso: String, note: String?): CashbookSnapshot {
        val cur = snapshot()
        val entry = CashEntry(
            id = "c_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
            kind = kind,
            category = category.trim().ifEmpty { if (kind == CashKind.INCOME) "مدخول آخر" else "مصروف آخر" },
            currency = currency,
            amountMinor = amountMinor,
            dateIso = dateIso,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
        )
        val next = cur.copy(entries = listOf(entry) + cur.entries)
        save(next)
        return next
    }

    @Synchronized
    fun deleteEntry(id: String): CashbookSnapshot {
        val cur = snapshot()
        val next = cur.copy(entries = cur.entries.filterNot { it.id == id })
        save(next)
        return next
    }

    @Synchronized
    fun addCategory(kind: CashKind, name: String): CashbookSnapshot {
        val trimmed = name.trim()
        val cur = snapshot()
        if (trimmed.isEmpty()) return cur
        val next = if (kind == CashKind.INCOME) {
            cur.copy(incomeCats = (cur.categoriesFor(CashKind.INCOME) + trimmed).distinct())
        } else {
            cur.copy(expenseCats = (cur.categoriesFor(CashKind.EXPENSE) + trimmed).distinct())
        }
        save(next)
        return next
    }

    @Synchronized
    fun renameCategory(kind: CashKind, oldName: String, newName: String): CashbookSnapshot {
        val trimmed = newName.trim()
        val cur = snapshot()
        if (trimmed.isEmpty() || trimmed == oldName) return cur
        val list = cur.categoriesFor(kind)
        val updatedList = list.map { if (it == oldName) trimmed else it }.distinct()
        val updatedEntries = cur.entries.map { e ->
            if (e.kind == kind && e.category == oldName) e.copy(category = trimmed) else e
        }
        val next = if (kind == CashKind.INCOME) {
            cur.copy(entries = updatedEntries, incomeCats = updatedList)
        } else {
            cur.copy(entries = updatedEntries, expenseCats = updatedList)
        }
        save(next)
        return next
    }

    @Synchronized
    fun removeCategory(kind: CashKind, name: String): CashbookSnapshot {
        val cur = snapshot()
        val list = cur.categoriesFor(kind)
        if (list.size <= 1) return cur
        val filtered = list.filterNot { it == name }
        if (filtered.isEmpty()) return cur
        val next = if (kind == CashKind.INCOME) {
            cur.copy(incomeCats = filtered)
        } else {
            cur.copy(expenseCats = filtered)
        }
        save(next)
        return next
    }

    @Synchronized
    fun resetCategories(kind: CashKind): CashbookSnapshot {
        val cur = snapshot()
        val next = if (kind == CashKind.INCOME) {
            cur.copy(incomeCats = CashbookSnapshot.DEFAULT_INCOME_CATS)
        } else {
            cur.copy(expenseCats = CashbookSnapshot.DEFAULT_EXPENSE_CATS)
        }
        save(next)
        return next
    }
}
