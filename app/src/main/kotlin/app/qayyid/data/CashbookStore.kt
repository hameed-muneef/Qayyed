package app.qayyid.data

import app.qayyid.QayyidApp
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.domain.Side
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
    val cancelled: Boolean = false,
    val cancelledAt: Long? = null,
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
    /** A ledger payment that was later cancelled: it stays in the feed, marked, and counts nothing in the totals. */
    val cancelled: Boolean = false,
    val reference: String? = null,
    val transactionType: String? = null,
)

data class CashbookSnapshot(
    val entries: List<CashEntry>,
    val incomeCats: List<String> = DEFAULT_INCOME_CATS,
    val expenseCats: List<String> = DEFAULT_EXPENSE_CATS,
    /** Ledger payment ids the owner marked as NOT paid in cash. Every other payment counts as cash (see [CashPolicy]). */
    val nonCashPaymentIds: Set<String> = emptySet(),
    /**
     * Whose book this is. Not written to the file (the file's name says it); it only picks the default category lists. NO DEFAULT: a
     * hand-built snapshot would silently become the business book and show its categories to a personal book.
     */
    val mode: Mode,
    val dailyClosings: List<CashbookClosing> = emptyList(),
) {
    fun defaultsFor(kind: CashKind): List<String> = defaults(mode, kind)

    /**
     * The custom categories a reset would drop while live entries still name them, with how many entries each carries. A
     * reset drops every custom category at once, so it needs the same guard a single delete has.
     */
    fun categoriesAResetWouldDrop(kind: CashKind): List<Pair<String, Int>> {
        val defaults = defaultsFor(kind)
        return categoriesFor(kind).filter { it !in defaults && it != OPENING_BALANCE_CAT }.mapNotNull { name ->
            val n = entries.count { it.kind == kind && it.category == name }
            if (n > 0) name to n else null
        }
    }

    fun categoriesFor(kind: CashKind): List<String> {
        val list = if (kind == CashKind.INCOME) incomeCats else expenseCats
        val base = if (list.isNotEmpty()) list else defaultsFor(kind)
        // Existing cashbooks keep a saved list without the opening-balance category: it is always offered, never stored twice.
        return if (kind == CashKind.INCOME && OPENING_BALANCE_CAT !in base) base + OPENING_BALANCE_CAT else base
    }

    companion object {
        /** The opening balance is a normal income entry in this category, one per currency. It cannot be renamed or removed. */
        const val OPENING_BALANCE_CAT = "رصيد افتتاحي"
        val DEFAULT_INCOME_CATS = listOf(
            "مبيعات نقدية",
            "إيرادات خدمات",
            "رأس مال / إيداع",
            OPENING_BALANCE_CAT,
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
        /** The personal book's own lists (decided by the owner): income راتب، مدخول آخر، رصيد افتتاحي; expense طعام، إيجار، مواصلات، فواتير، صحة، تعليم، مصروف آخر. */
        val PERSONAL_INCOME_CATS = listOf("راتب", "مدخول آخر", OPENING_BALANCE_CAT)
        val PERSONAL_EXPENSE_CATS = listOf("طعام", "إيجار", "مواصلات", "فواتير", "صحة", "تعليم", "مصروف آخر")
        fun defaults(mode: Mode, kind: CashKind): List<String> = when {
            mode == Mode.PERSONAL && kind == CashKind.INCOME -> PERSONAL_INCOME_CATS
            mode == Mode.PERSONAL -> PERSONAL_EXPENSE_CATS
            kind == CashKind.INCOME -> DEFAULT_INCOME_CATS
            else -> DEFAULT_EXPENSE_CATS
        }
        /** The empty BUSINESS book. Not a placeholder for a personal book: its category lists are the business ones, so a personal screen must use [emptyFor]. */
        val EMPTY = CashbookSnapshot(emptyList(), DEFAULT_INCOME_CATS, DEFAULT_EXPENSE_CATS, emptySet(), Mode.BUSINESS)
        fun emptyFor(mode: Mode) = CashbookSnapshot(emptyList(), defaults(mode, CashKind.INCOME), defaults(mode, CashKind.EXPENSE), emptySet(), mode)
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

/**
 * Which ledger payments move the cashbox. Decided by Hameed: ALL customer and supplier payments count, whatever the payment method.
 * [ONLY_CASH_PAYMENTS] stays false. Old non-cash flags already stored in a cashbook are still read and written back (so backups stay compatible) but have no effect.
 */
object CashPolicy {
    const val ONLY_CASH_PAYMENTS = false
    fun moves(paymentId: String, cash: CashbookSnapshot): Boolean = !ONLY_CASH_PAYMENTS || paymentId !in cash.nonCashPaymentIds
}

/** Category names the app uses for payments taken from the ledger. A manual category with the same name would merge with them in the totals, so these names cannot be added or renamed to. */
object ReservedCategories {
    /** The business book's names. Kept as they are: rows already written with them keep them, nothing in the data is renamed. */
    const val CUSTOMER_PAYMENTS = "تحصيل عملاء"
    const val SUPPLIER_PAYMENTS = "سداد موردين"
    /** The personal book names the same money by the debt. Rows it generates now use these. */
    const val CUSTOMER_PAYMENTS_PERSONAL = "تحصيل ديون"
    const val SUPPLIER_PAYMENTS_PERSONAL = "سداد ديون"
    /** The name a payment gets in the book it belongs to. */
    fun customer(personal: Boolean) = if (personal) CUSTOMER_PAYMENTS_PERSONAL else CUSTOMER_PAYMENTS
    fun supplier(personal: Boolean) = if (personal) SUPPLIER_PAYMENTS_PERSONAL else SUPPLIER_PAYMENTS
    /** All four stay reserved in both books: a manual category with any of them would merge with the automatic rows. */
    fun isReserved(name: String): Boolean = name.trim().let {
        it == CUSTOMER_PAYMENTS || it == SUPPLIER_PAYMENTS || it == CUSTOMER_PAYMENTS_PERSONAL || it == SUPPLIER_PAYMENTS_PERSONAL
    }
}

/**
 * Builds the unified cashbook feed combining manual cash entries with live customer/supplier payments.
 * A cancelled payment stays in the feed with [CashItem.cancelled] set: the person sees that something was cancelled
 * instead of just finding it missing, and [summarize] leaves it out of every total so the numbers stay honest.
 */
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
                cancelled = c.cancelled,
                transactionType = if (c.kind == CashKind.INCOME) "INCOME" else "EXPENSE",
            )
        }
        val rev = ledger.reversedIds
        for (e in ledger.entries) {
            if (e.type != "PAYMENT") continue
            if (!CashPolicy.moves(e.id, cash)) continue
            val isCustomer = e.side == Side.RECEIVABLE.name
            val partyName = ledger.party(e.partyId)?.name
            out += CashItem(
                id = "auto_${e.id}",
                kind = if (isCustomer) CashKind.INCOME else CashKind.EXPENSE,
                source = if (isCustomer) CashSource.AUTO_CUSTOMER else CashSource.AUTO_SUPPLIER,
                category = if (isCustomer) ReservedCategories.customer(cash.mode == Mode.PERSONAL) else ReservedCategories.supplier(cash.mode == Mode.PERSONAL),
                currency = e.currency,
                amountMinor = e.amountMinor,
                dateIso = e.entryDate,
                note = e.description,
                partyName = partyName,
                linkedEntryId = e.id,
                cancelled = e.id in rev,
                reference = e.reference,
                transactionType = e.type,
            )
        }
        return out.sortedWith(compareByDescending<CashItem> { it.dateIso }.thenByDescending { it.id })
    }

    /**
     * What the cashbook bar offers: the book's currencies, the ones the cashbook already holds (so a switched-off
     * currency's expenses never disappear), and USD. USD is not invented here: it is [app.qayyid.domain.CurrencyPolicy]'s
     * free foreign currency, and that object allows every code now, so the bar offers it on every book.
     *
     * The list is read in [app.qayyid.domain.CurrencyOrder]'s order, the same one the Home cards, the entry chips and the
     * currencies screen use: the display currency first, then SAR, USD, EUR, then the rest by code. It used to be
     * insertion order here, which is how the cashbook ended up listing currencies in a different order from the rest of
     * the app. The export and the entry form read this same list, so they follow without a second rule.
     */
    fun currencies(ledger: Snapshot, cash: CashbookSnapshot): List<String> {
        val set = LinkedHashSet<String>()
        for (c in ledger.activeCurrencies()) set += c
        for (e in cash.entries) set += e.currency
        for (c in ledger.currencies) set += c
        if (app.qayyid.domain.CurrencyPolicy.allowed(app.qayyid.domain.CurrencyPolicy.FREE_FOREIGN, ledger.countryCurrencyCode,
                ledger.inUseCurrencies.toSet(), Entitlement.pro)) set += app.qayyid.domain.CurrencyPolicy.FREE_FOREIGN
        // The most-used slot reads the two books together, the same way the currencies screen counts them.
        val usage = HashMap<String, Long>(ledger.currencyUsage)
        for (e in cash.entries) usage[e.currency] = (usage[e.currency] ?: 0L) + 1L
        return app.qayyid.domain.CurrencyOrder.of(set.toList(), usage)
    }

    fun summarize(
        items: List<CashItem>,
        currency: String,
        fromIso: String? = null,
        toIso: String? = null,
        filter: CashbookFilter = CashbookFilter(),
    ): CashSummary {
        val filtered = CashbookFiltering.apply(
            items,
            filter.copy(currency = currency, fromIso = fromIso, toIso = toIso),
        )
        var inc = 0L
        var exp = 0L
        val expMap = LinkedHashMap<String, Pair<Long, Boolean>>()
        val incMap = LinkedHashMap<String, Pair<Long, Boolean>>()
        for (it in filtered) {
            if (it.cancelled) continue // shown in the feed, but a cancelled payment moved no money: it counts nothing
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

/**
 * The cashbook cannot be read (damaged, wrong key, newer format, or a legacy file that does not parse). Nothing is shown as empty and
 * nothing is written until the owner decides. [hasBackupCopy] says the last good copy can be put back with [CashbookStore.restoreBackupCopy].
 */
class CashbookUnreadableException(val reason: String, val hasBackupCopy: Boolean, cause: Throwable? = null, val afterRestore: Boolean = false, val openFailedAfterRestore: Boolean = false) : Exception("cashbook unreadable: $reason", cause)

/**
 * Encrypted persistence of the cashbook. Android-free (the key wrapper is injected) so it runs in JVM tests.
 * Files in [dir], named after [base]: <base>.enc (current), <base>.enc.bak (last good copy, refreshed on every save), <base>.enc.tmp (write in
 * progress). The business book's stem is "cashbook", so its files are exactly the ones an install already has.
 * A legacy plain file ([legacy]) is migrated once, verified, then overwritten and deleted. Only the business book has one
 * (qayyid_cashbook.json); a personal store is built with legacy = null, so it can never adopt or destroy the business plain file.
 */
class CashbookFiles(
    private val dir: File,
    private val wrapper: app.qayyid.database.KeyWrapper,
    private val legacy: File? = null,
    /** The rename the writer uses. A parameter only so a test can make one step fail; production always uses File.renameTo. */
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
    /**
     * The file name stem. The business book keeps "cashbook" (so its files are exactly the ones an existing install has); another book uses
     * its own stem. NO DEFAULT on purpose: a store built without it would silently write the business files.
     */
    private val base: String,
    /**
     * Whose book these files hold: it picks the default category lists a missing or empty list falls back to. NO DEFAULT on purpose, for the
     * same reason as [base]: a personal store built without it would take the business book's categories.
     */
    val mode: Mode,
) {
    init {
        // The legacy plain file is the business book's only. A personal store that carried one would adopt it, verify it, then overwrite and
        // delete it: the business plain file, destroyed by the other book.
        require(mode == Mode.BUSINESS || legacy == null) { "a personal cashbook store must not be built with a legacy plain file" }
    }
    private val aside = File(dir, "$base.enc.old")
    @Volatile private var recovered = false
    private var repairTried = false
    private var recoveryNoticed = false

    /** True once after the current file was missing and the last saved copy was opened instead: the app tells the merchant in one line. */
    fun takeRecoveryNotice(): Boolean { val r = recovered; recovered = false; return r }

    /**
     * The day the copy that was opened belongs to, as ISO text, so the notice can say it. A line that only says a copy was opened
     * leaves the merchant guessing how much of the day is missing; null means no copy was used in this store's life.
     */
    @Volatile var recoveredCopyDay: String? = null
        private set

    private val main = File(dir, "$base.enc")
    private val bak = File(dir, "$base.enc.bak")
    private val tmp = File(dir, "$base.enc.tmp")
    /** A copy of a tmp that was the only readable file, made before a write truncates it. Tried after the backup and before the tmp. */
    private val keep = File(dir, "$base.enc.keep")

    private fun readFile(f: File): CashbookSnapshot = CashbookCodec.fromMap(
        CashbookCodec.parse(CashbookCodec.unseal(f.readBytes(), wrapper)), mode = mode,
    )

    /**
     * The newest readable recovery copy: the last saved copy (.bak) or the file a replace set aside (.old). A copy that cannot be
     * read does not count. With the same modification time the saved copy wins (it is a full copy made on a save). Null when neither reads.
     */
    private fun recoverySource(): File? =
        listOf(bak, aside, keep).filter { canRead(it) }.maxWithOrNull(compareBy<File> { it.lastModified() }.thenBy { if (it == bak) 1 else 0 })

    private fun canRead(f: File): Boolean = f.exists() && try { readFile(f); true } catch (_: Exception) { false }

    /** The current cashbook. A missing cashbook is EMPTY; an unreadable one throws, it is never shown as empty. */
    fun load(): CashbookSnapshot {
        if (main.exists()) {
            try { return readFile(main) }
            catch (e: Exception) { throw CashbookUnreadableException(e.message ?: e.javaClass.simpleName, recoverySource() != null, e) }
        }
        if (legacy != null && legacy.exists()) return migrateLegacy(legacy)
        // The current file is gone (a replace that was interrupted): never an empty book while a readable copy exists. The file that
        // was set aside during a replace is the newest state, then the last saved copy. Opening one of them is not silent.
        // The unfinished tmp is the last candidate: it is only used when nothing else reads, and only when it reads whole.
        for (f in listOf(aside, bak, tmp, keep)) if (f.exists() && canRead(f)) {
            val snap = readFile(f)
            // Repair, not only read: the copy becomes the current file, so exists() is true again, a backup carries the cashbook,
            // the next save keeps a backup copy, and the notice cannot come twice. The source stays; the next good replace cleans it.
            // One attempt per launch: on a read-only or full disk a failed repair is not retried at every load, and the app reads the
            // recovered state for the session and stays quiet. The write is the same rename a normal save ends with (main is missing, so
            // nothing is deleted first), and a failure never throws: the merchant has his cashbook either way.
            if (!repairTried) {
                repairTried = true
                val rec = File(dir, "$base.enc.rec")
                val repaired = try { f.copyTo(rec, overwrite = true); rename(rec, main) } catch (_: Exception) { false }
                if (!repaired) runCatching { rec.delete() }
            }
            if (!recoveryNoticed) {
                recovered = true; recoveryNoticed = true
                // The day the copy is from, taken from the file itself: it is the one fact that says how much may be missing.
                recoveredCopyDay = java.time.Instant.ofEpochMilli(f.lastModified())
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            }
            return snap
        }
        return CashbookSnapshot.emptyFor(mode)
    }

    private fun migrateLegacy(f: File): CashbookSnapshot {
        val snap = try { CashbookCodec.fromMap(CashbookCodec.parse(f.readText(Charsets.UTF_8)), legacy = true, mode = mode) }
        catch (e: Exception) { throw CashbookUnreadableException("old cashbook file: " + (e.message ?: e.javaClass.simpleName), false, e) }
        write(snap, keepBackup = false)
        // Only after the encrypted copy reads back equal is the plain file removed.
        if (readFile(main) != snap) { main.delete(); throw CashbookUnreadableException("migration check failed", false) }
        runCatching { f.writeBytes(ByteArray(f.length().toInt())) }
        f.delete()
        return snap
    }

    /**
     * [keepBackup] says the caller has already read the current file in this call, so it is readable: the backup copy is
     * made without decrypting the book a second time. The old check here read the whole file again on every save, which
     * was the second decryption per entry.
     */
    private fun write(snap: CashbookSnapshot, keepBackup: Boolean) {
        dir.mkdirs()
        val sealed = CashbookCodec.seal(CashbookCodec.json(snap), wrapper)
        // The tmp can be the only readable copy left (main missing, the repair failed). The write below truncates it first, so a
        // write that then fails would leave nothing at all: keep a whole copy of it aside before that happens.
        if (!main.exists() && canRead(tmp)) tmp.copyTo(keep, overwrite = true)
        java.io.FileOutputStream(tmp).use { it.write(sealed); it.fd.sync() }
        if (keepBackup && main.exists()) {
            val b = File(dir, "$base.enc.bak.tmp")
            main.copyTo(b, overwrite = true)
            check(rename(b, bak) || (bak.delete() && rename(b, bak))) { "could not keep the backup copy" }
        }
        replaceMain()
    }

    /**
     * Puts the finished tmp file in place of the current one without ever deleting the current one first. The rename onto an
     * existing file is atomic where the platform allows it. Where it does not, the current file is renamed aside, the new one
     * renamed in, and the old one deleted only after that; if the second rename fails the old file is put back. A process that
     * dies between the two renames leaves <stem>.enc.old, which [load] finds and opens.
     */
    private fun replaceMain() {
        // A leftover aside from an earlier fallback is stale once a replace has gone through: delete it, so it can never be
        // offered later in place of a newer file.
        if (rename(tmp, main)) { aside.delete(); keep.delete(); return }
        // While the current file is missing the aside may be the only whole copy left: it is kept.
        if (main.exists()) aside.delete()
        if (main.exists()) check(rename(main, aside)) { "could not replace the cashbook file (the current file is untouched)" }
        if (!rename(tmp, main)) {
            val back = !aside.exists() || rename(aside, main)
            error(if (back) "could not replace the cashbook file (the current file was put back)" else "could not replace the cashbook file and could not put the old one back; it is kept as " + aside.name)
        }
        aside.delete(); keep.delete()
    }

    /**
     * Saves [snap] only on top of a readable (or absent) cashbook. No production code calls this: it is exercised by the
     * writer's tests, and the production path is [saveLoaded] through the store's mutate.
     */
    fun save(snap: CashbookSnapshot) { val had = main.exists(); load(); write(snap, keepBackup = had) }

    /**
     * Saves [snap] for a caller that has just loaded the book itself. The readable-or-absent check [save] makes is the
     * same load the caller already did, and doing it again decrypted the whole book a second time on every entry.
     */
    fun saveLoaded(snap: CashbookSnapshot, keepBackup: Boolean) { write(snap, keepBackup = keepBackup) }

    /**
     * Puts the last good copy back. The damaged file is kept as <stem>.enc.corrupt, and a copy that is already there is
     * never overwritten: every restore attempt used to write over it, so a second attempt destroyed the only evidence of
     * what the damage looked like. The first damage kept is the one worth keeping; later attempts are the same damage.
     */
    fun restoreBackupCopy(): CashbookSnapshot {
        val src = recoverySource() ?: throw CashbookUnreadableException("no readable backup copy", false)
        val snap = try { readFile(src) } catch (e: Exception) { throw CashbookUnreadableException("no readable backup copy", false, e) }
        val kept = File(dir, "$base.enc.corrupt")
        if (main.exists() && !kept.exists()) main.copyTo(kept, overwrite = false)
        write0(snap)
        return snap
    }

    private fun write0(snap: CashbookSnapshot) {
        val sealed = CashbookCodec.seal(CashbookCodec.json(snap), wrapper)
        java.io.FileOutputStream(tmp).use { it.write(sealed); it.fd.sync() }
        replaceMain()
    }

    /** True when a cashbook file exists (current or legacy). */
    fun exists(): Boolean = main.exists() || (legacy?.exists() == true)

    /**
     * Replaces the cashbook with [snap] from a restored backup; the replaced file stays as the backup copy.
     *
     * This is the one caller that has not read the current file: a restore replaces a book it never opened, and the book it
     * replaces is often the damaged one the merchant is restoring away from. So the readable check stays here. Handing the
     * caller's optimism to [write] instead copied a damaged <stem>.enc over <stem>.enc.bak, which was the last readable
     * copy and the only way back from the damage.
     * The check is a read, not a lock; a file that goes bad between the check and the copy is not covered.
     */
    fun replaceWith(snap: CashbookSnapshot) { write(snap, keepBackup = canRead(main)) }
}

/** Local private encrypted persistence for manual Cashbook entries, categories and payment methods. */
class CashbookStore(private val files: CashbookFiles, private val wrapper: app.qayyid.database.KeyWrapper) {
    /** The legacy plain file is only the business book's: personal never had one. One wrapper alias for both modes, deliberately (see the design). */
    constructor(app: QayyidApp, mode: Mode, w: app.qayyid.database.KeyWrapper = AndroidKeyWrapper("qayyid_cashbook_wrap")) : this(
        CashbookFiles(app.noBackupFilesDir, w, legacyPlainFile(app.filesDir, mode), base = mode.cashStem, mode = mode), w,
    )

    companion object {
        /** The plain file an install that predates the encrypted book has. Only the business book ever had one. */
        internal const val LEGACY_PLAIN_NAME = "qayyid_cashbook.json"

        /** The legacy plain file this mode's store may adopt, or null. Personal is always null: it never had a plain file, and it must never adopt or delete the business one. */
        internal fun legacyPlainFile(filesDir: java.io.File, mode: Mode): java.io.File? =
            if (mode == Mode.BUSINESS) java.io.File(filesDir, LEGACY_PLAIN_NAME) else null
    }

    val mode: Mode get() = files.mode

    @Synchronized fun snapshot(): CashbookSnapshot = files.load()

    /** True once after the last saved copy was opened because the current file was missing. */
    fun takeRecoveryNotice(): Boolean = files.takeRecoveryNotice()
    /** The day of the copy the notice is about, when one was used. */
    val recoveredCopyDay: String? get() = files.recoveredCopyDay

    /**
     * The currencies a new entry may be written in, asked from the same list the bar's picker offers ([CashbookAggregator.currencies]), so the
     * picker and the write path hold one notion of what the book accepts. The app sets this from the open book. Null means
     * there is no book to ask (a store over a bare file, as in a test): the check is skipped rather than guessed.
     */
    @Volatile var acceptedCurrencies: (() -> List<String>?)? = null

    /** Key wrapper for the cashbook, used to hold a restored cashbook aside until the restore is committed. */
    fun wrapperForStaging(): app.qayyid.database.KeyWrapper = wrapper

    @Synchronized private fun mutate(f: (CashbookSnapshot) -> CashbookSnapshot): CashbookSnapshot {
        val had = files.exists()
        val cur = files.load()
        val next = f(cur)
        // The book is already loaded and readable here, so the write does not load it a second time.
        if (next != cur) files.saveLoaded(next, keepBackup = had)
        return next
    }

    @Synchronized fun restoreBackupCopy(): CashbookSnapshot = files.restoreBackupCopy()

    /** The record written into a backup, or null when there is no cashbook yet. Throws when it is unreadable: a backup must not silently leave it out. */
    @Synchronized fun backupRecord(): Map<String, Any?>? = if (files.exists()) CashbookCodec.toMap(files.load()) else null

    /** Applies a record read from a backup. Throws if the record does not pass the strict reader. */
    @Synchronized fun applyBackupRecord(record: Map<String, Any?>) { files.replaceWith(CashbookCodec.fromMap(record, mode = files.mode)) }

    fun addEntry(kind: CashKind, category: String, currency: String, amountMinor: Long, dateIso: String, note: String?): CashbookSnapshot {
        // The screen checks these already; the store refuses bad input too, so no caller can write an entry that reports a wrong balance.
        require(amountMinor > 0L) { "cash entry amount must be positive" }
        // The sheet refuses an amount above this, and so must the store: the cap belongs to the book, not to one screen.
        require(amountMinor <= app.qayyid.domain.Ledger.MAX_UNITS) { "cash entry amount is above the limit" }
        require(app.qayyid.domain.IsoDate.isValid(dateIso)) { "cash entry date is not a valid date" }
        require(dateIso <= LocalClock.today().toString()) { "cash entry date is in the future" }
        require(currency.isNotBlank()) { "cash entry currency is empty" }
        acceptedCurrencies?.invoke()?.let { ok ->
            require(currency in ok) { "cash entry currency is not one this book offers: " + currency }
        }
        return addEntryChecked(kind, category, currency, amountMinor, dateIso, note)
    }

    private fun addEntryChecked(kind: CashKind, category: String, currency: String, amountMinor: Long, dateIso: String, note: String?): CashbookSnapshot = mutate { cur ->
        val entry = CashEntry(
            id = "c_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
            kind = kind,
            category = category.trim().ifEmpty { if (kind == CashKind.INCOME) "مدخول آخر" else "مصروف آخر" },
            currency = currency,
            amountMinor = amountMinor,
            dateIso = dateIso,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
        )
        cur.copy(entries = listOf(entry) + cur.entries)
    }

    /** A manual movement is cancelled, never hard-deleted. Its original amount and note remain available to history and reports. */
    fun cancelEntry(id: String, at: Long = System.currentTimeMillis()): CashbookSnapshot = mutate { cur ->
        cur.copy(entries = cur.entries.map { entry ->
            if (entry.id == id && !entry.cancelled) entry.copy(cancelled = true, cancelledAt = at) else entry
        })
    }

    /** Retained for callers from older builds; deletion now records a cancellation instead. */
    fun deleteEntry(id: String): CashbookSnapshot = cancelEntry(id)

    /**
     * Writes a day's close for one date and currency, as a new revision on top of any close already stored there.
     *
     * Kept as it is, and deliberately not deleted: the day close is no longer shown anywhere in the app (owner's decision, 13 Dec
     * 2026), but existing close records stay in the book and in every backup, so the reader, the codec and this writer stay too. No
     * migration is needed and none was written. Nothing in the UI reaches this any more; the only caller left is the handler in
     * MainActivity.kt, which the other side owns.
     */
    @Synchronized fun closeDay(
        ledger: Snapshot,
        dateIso: String,
        currency: String,
        countedMinor: Long,
        note: String?,
        correctionReason: String? = null,
        closedAt: Long = System.currentTimeMillis(),
    ): CashbookSnapshot {
        require(app.qayyid.domain.IsoDate.isValid(dateIso)) { "closing date is not a valid date" }
        require(dateIso <= LocalClock.today().toString()) { "closing date is in the future" }
        require(currency.isNotBlank()) { "closing currency is empty" }
        require(countedMinor in 0L..app.qayyid.domain.Ledger.MAX_UNITS) { "counted cash is outside the allowed range" }
        require((note?.length ?: 0) <= 500) { "closing note is too long" }
        require((correctionReason?.length ?: 0) <= 300) { "closing correction reason is too long" }
        require(currency in CashbookAggregator.currencies(ledger, snapshot())) { "closing currency is not in this book" }
        return mutate { current ->
            val existing = current.dailyClosings.firstOrNull { it.dateIso == dateIso && it.currency == currency }
            if (existing == null) {
                require(correctionReason.isNullOrBlank()) { "a correction needs an existing closing record" }
            } else {
                require(!correctionReason.isNullOrBlank()) { "this date and currency are already closed; a correction reason is required" }
            }
            val items = CashbookAggregator.unifiedItems(ledger, current)
            val revision = CashbookClosingRules.snapshot(
                items = items,
                dateIso = dateIso,
                currency = currency,
                countedMinor = countedMinor,
                note = note,
                closedAt = closedAt,
                revision = (existing?.revisions?.size ?: 0) + 1,
                correctionReason = correctionReason,
            )
            val updated = if (existing == null) {
                current.dailyClosings + CashbookClosing(dateIso, currency, listOf(revision))
            } else {
                current.dailyClosings.map {
                    if (it.dateIso == dateIso && it.currency == currency) it.copy(revisions = it.revisions + revision) else it
                }
            }
            current.copy(dailyClosings = updated)
        }
    }

    /** Records how a ledger payment was paid. Cash is the default, so only non-cash payments are remembered. */
    fun setPaymentCash(paymentId: String, cash: Boolean): CashbookSnapshot = mutate { cur ->
        cur.copy(nonCashPaymentIds = if (cash) cur.nonCashPaymentIds - paymentId else cur.nonCashPaymentIds + paymentId)
    }

    fun addCategory(kind: CashKind, name: String): CashbookSnapshot = mutate { cur ->
        val trimmed = name.trim()
        if (trimmed.isEmpty() || ReservedCategories.isReserved(trimmed)) cur
        else if (kind == CashKind.INCOME) cur.copy(incomeCats = (cur.categoriesFor(kind) + trimmed).distinct())
        else cur.copy(expenseCats = (cur.categoriesFor(kind) + trimmed).distinct())
    }

    fun renameCategory(kind: CashKind, oldName: String, newName: String): CashbookSnapshot = mutate { cur ->
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == oldName || ReservedCategories.isReserved(trimmed) || oldName == CashbookSnapshot.OPENING_BALANCE_CAT || trimmed == CashbookSnapshot.OPENING_BALANCE_CAT) cur
        else {
            val updatedList = cur.categoriesFor(kind).map { if (it == oldName) trimmed else it }.distinct()
            val updatedEntries = cur.entries.map { e -> if (e.kind == kind && e.category == oldName) e.copy(category = trimmed) else e }
            if (kind == CashKind.INCOME) cur.copy(entries = updatedEntries, incomeCats = updatedList) else cur.copy(entries = updatedEntries, expenseCats = updatedList)
        }
    }

    fun removeCategory(kind: CashKind, name: String): CashbookSnapshot = mutate { cur ->
        val list = cur.categoriesFor(kind)
        val filtered = list.filterNot { it == name }
        // A category entries still point at is refused here too, not only at the screen that asks first: dropping it from the list would leave
        // the rows carrying a name the filter and the add form no longer offer, while every total still counted it (17 Dec 2026).
        if (list.size <= 1 || filtered.isEmpty() || name == CashbookSnapshot.OPENING_BALANCE_CAT || cur.entries.any { it.kind == kind && it.category == name }) cur
        else if (kind == CashKind.INCOME) cur.copy(incomeCats = filtered) else cur.copy(expenseCats = filtered)
    }

    fun resetCategories(kind: CashKind): CashbookSnapshot = mutate { cur ->
        val defaults = cur.defaultsFor(kind)
        // A reset drops every custom category at once, so it carries the same rule a single delete does: a category that
        // live entries still point at is not dropped. Without this the tap emptied the list and left the rows carrying
        // names the filter and the add form no longer offer, while every total still counted them (17 Dec 2026).
        if (cur.categoriesAResetWouldDrop(kind).isNotEmpty()) cur
        else if (kind == CashKind.INCOME) cur.copy(incomeCats = defaults) else cur.copy(expenseCats = defaults)
    }

    /** What a reset would drop, read by the screen so it can refuse with the count instead of leaving a tap that does nothing. */
    fun resetWouldDropInUse(kind: CashKind): List<Pair<String, Int>> = snapshot().categoriesAResetWouldDrop(kind)
}
