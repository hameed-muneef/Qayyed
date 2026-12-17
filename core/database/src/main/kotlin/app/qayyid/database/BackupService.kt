package app.qayyid.database

import app.qayyid.backup.BackupMode
import app.qayyid.backup.CorruptBackupException
import app.qayyid.backup.NewerFormatException
import app.qayyid.backup.MiniJson
import app.qayyid.backup.Qyb
import app.qayyid.backup.Secret
import app.qayyid.domain.Ledger
import app.qayyid.domain.Side
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * The restore reader's refusals, as a CLOSED set of literal codes.
 *
 * The code used to be derived from the reason text, which made it vary with the data: a currency code ended up inside it, so one book got
 * currency_kwd and another currency_usd, and a table name ended up inside it, so two row-count refusals became two different codes. Any mapping
 * keyed on those strings would silently fall through for a book with a different currency. So the code is a literal from this enum, passed at
 * the refusal site, and this enum is the single source for the code, the kind a merchant reads, and the count.
 *
 * The reason text stays for the log only, where it already was: it may name a table or a currency, and it never becomes an identifier.
 */
enum class RestoreRefusal(val code: String, val kind: RestoreRefusalKind) {
    // The file cannot be read as a book at all, or contradicts its own declared version.
    DATA_AFTER_MANIFEST("data_after_manifest", RestoreRefusalKind.DAMAGED),
    RECORD_WITHOUT_DATA("record_without_data", RestoreRefusalKind.DAMAGED),
    TWO_CASHBOOK_RECORDS("two_cashbook_records", RestoreRefusalKind.DAMAGED),
    // A file carrying two budgets records is a file no build wrote, the same as two cashbook records: refused rather than
    // resolved by which one came first. The merchant's line comes from the kind (DAMAGED), so no new wording is invented.
    TWO_BUDGETS_RECORDS("two_budgets_records", RestoreRefusalKind.DAMAGED),
    UNKNOWN_RECORD_TYPE("unknown_record_type", RestoreRefusalKind.DAMAGED),
    MANIFEST_MISSING("manifest_missing", RestoreRefusalKind.DAMAGED),
    ROW_COUNT_DIFFERS("row_count_differs", RestoreRefusalKind.DAMAGED),
    CONTENT_DIGEST_DIFFERS("content_digest_differs", RestoreRefusalKind.DAMAGED),
    MANIFEST_MALFORMED("manifest_malformed", RestoreRefusalKind.DAMAGED),
    BOX_RECORD_IN_OLDER_FILE("box_record_in_older_file", RestoreRefusalKind.DAMAGED),
    SHARED_OP_IN_OLDER_FILE("shared_op_record_in_older_file", RestoreRefusalKind.DAMAGED),
    // The file reads but does not hold together.
    CURRENCY_DECIMALS("currency_decimals", RestoreRefusalKind.INCONSISTENT),
    ENTRY_DATE_INVALID("entry_date_invalid", RestoreRefusalKind.INCONSISTENT),
    DUE_DATE_BEFORE_ENTRY("due_date_before_entry", RestoreRefusalKind.INCONSISTENT),
    ENTRIES_BREAK_LEDGER_RULES("entries_break_ledger_rules", RestoreRefusalKind.INCONSISTENT),
    REVERSAL_TARGET_MISSING("reversal_target_missing", RestoreRefusalKind.INCONSISTENT),
    AMOUNT_ABOVE_LIMIT("amount_above_limit", RestoreRefusalKind.INCONSISTENT),
    ALLOCATIONS_BREAK_RULES("allocations_break_rules", RestoreRefusalKind.INCONSISTENT),
    ALLOCATIONS_DIFFERENT_ACCOUNTS("allocations_different_accounts", RestoreRefusalKind.INCONSISTENT),
    ALLOCATIONS_TOO_LARGE("allocations_too_large", RestoreRefusalKind.INCONSISTENT),
    REFERENCE_COUNTER_BEHIND("reference_counter_behind", RestoreRefusalKind.INCONSISTENT),
    BALANCES_MISMATCH("balances_mismatch", RestoreRefusalKind.INCONSISTENT),
    BALANCE_DIFFERS_MANIFEST("balance_differs_manifest", RestoreRefusalKind.INCONSISTENT),
    ACCOUNT_LIST_DIFFERS("account_list_differs", RestoreRefusalKind.INCONSISTENT),
    AUDIT_CHAIN_BROKEN("audit_chain_broken", RestoreRefusalKind.INCONSISTENT),
    AUDIT_HEAD_DIFFERS("audit_head_differs", RestoreRefusalKind.INCONSISTENT),
    // This app's own state or invariants: not the merchant's to fix, so the generic line.
    STAGING_NOT_EMPTY("staging_not_empty", RestoreRefusalKind.INTERNAL),
    RESTORE_FAILED("restore_failed", RestoreRefusalKind.INTERNAL),
    RATES_WITHOUT_BASE("rates_without_display_currency", RestoreRefusalKind.INTERNAL),
}

/** What a refusal means for the person reading it. Three kinds, three sentences. */
enum class RestoreRefusalKind { DAMAGED, INCONSISTENT, INTERNAL }

/**
 * A restore the reader refused: [reason] for the log (it may name a table or a currency, never a value the merchant typed), [refusal] the literal
 * code from [RestoreRefusal], and [cause] the original failure when there was one. The cause used to be dropped, so a storage failure during a
 * restore arrived looking like malformed input.
 */
class RestoreFailedException(val reason: String, cause: Throwable? = null, val refusal: RestoreRefusal? = null) :
    Exception(reason, cause) {
    /** The stable code, or "unclassified" for a refusal that reached this class without one. */
    val code: String get() = refusal?.code ?: "unclassified"
}



/** One extra record kept in a backup next to the ledger rows (the cashbook). [type] names the record, [row] is its content. */
class ExtraRecord(val type: String, val row: Map<String, Any?>)

/**
 * Who a restore makes the author of the shared-box origin rows it brings back: the restoring device's id and name, and
 * the restore time as the rows' last-change time. A restored book belongs to the device that restored it, so every
 * restored row says so, in one place ([Rows.sharedOp]); the row's own creation time stays as it was written.
 */
class RestoreStamp(val deviceId: String, val deviceName: String, val at: Long)

/** What a restore found, shown to the merchant before anything replaces the current data. */
data class RestoreSummary(
    val createdAt: Long,
    val counts: Map<String, Long>,
    val accounts: Int,
    val cashbook: Map<String, Any?>? = null,
    /** The container version the file was written with. Below 4 means it carries no rates, and the restore flow says so. */
    val formatVersion: Int = Qyb.FORMAT_VERSION,
    /** Names of archived customers or suppliers the file carried with a non-zero balance: they were restored active, and the restore says so. */
    val reactivated: List<String> = emptyList(),
    /** "business" or "personal": the mode the file was written for. A file below container 6 has none and is business. */
    val mode: BackupMode = BackupMode.BUSINESS,
    /**
     * The budgets record the file carried, or null when it carried none - a backup made before budgets travelled, or a book with no
     * budgets. The restore tells the two apart from the book's own file, never from this being null.
     */
    val budgets: Map<String, Any?>? = null,
)

/** The file was written for [found] and this restore is for [expected]. Raised before anything is decrypted or touched. */
class WrongModeException(val found: BackupMode, val expected: BackupMode) : Exception("backup is for mode ${found.key}, restore is for ${expected.key}")

/** What the clear header says, without opening the file. Authentic only once the file decrypts (the header is in every chunk's AAD). */
data class BackupFileInfo(val mode: BackupMode, val formatVersion: Int)

/**
 * Logical backup (ADR-007): rows as canonical JSON lines inside the encrypted `.qyb` container, never the raw
 * database file and never a phone key. Content = one line per row, then one `manifest` line with row counts,
 * a SHA-256 of all earlier bytes, per-account balances and the audit head hash.
 * Not yet covered: attachments (the table does not exist yet) and bounded memory for very large datasets
 * (rows are read into memory by table).
 */
class BackupService(
    private val db: QayyidDatabase,
    /**
     * The same clock the book writes with, so the file's own stamp is that book's "now" and not a second reading of the wall
     * clock. Production passes nothing: the default is the wall clock, and behaviour is unchanged when nothing is injected.
     */
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao = db.ledgerDao()

    /**
     * Writes an encrypted backup. Returns the summary of what was written. A null [password] writes a scheduled
     * (unattended) backup: no password wrap, the file opens with the recovery key alone.
     */
    fun export(
        out: OutputStream, password: CharArray?, recoveryKey: ByteArray, appVersion: String,
        now: Long = clock(), iterations: Int = Qyb.DEFAULT_ITERATIONS,
        extras: List<ExtraRecord> = emptyList(),
        // Only tests pass this: a restore has to be provable against a file an older build wrote.
        // The mode decides the container: business stays at 5 (unchanged for an older app), personal is 6 and says so in its header.
        // No default: a call site that forgets it must not compile, or personal data would be written as a business v5 file.
        mode: BackupMode,
        formatVersion: Int = if (mode == BackupMode.PERSONAL) Qyb.MODE_FROM_VERSION else Qyb.BUSINESS_FORMAT_VERSION,
        /**
         * Only tests pass this, to write the file an older build would have written and prove this build refuses it. The
         * real version is never taken from a caller: see [containerVersion] below.
         */
        testOnlyContainerVersion: Int? = null,
    ): RestoreSummary {
        lateinit var biz: List<BusinessEntity>; lateinit var cur: List<CurrencyEntity>; lateinit var par: List<PartyEntity>
        lateinit var ent: List<LedgerEntryEntity>; lateinit var alo: List<AllocationEntity>
        lateinit var cnt: List<ReferenceCounterEntity>; lateinit var aud: List<AuditEntity>; lateinit var fx: List<FxRateEntity>
        lateinit var boxes: List<BoxEntity>; lateinit var ops: List<SharedOpEntity>
        val sentDays = LinkedHashMap<String, List<String>>()
        db.runInTransaction { // one consistent snapshot
            biz = dao.allBusiness(); cur = dao.allCurrencies(); par = dao.allParties(); ent = dao.allEntries()
            alo = dao.allAllocations(); cnt = dao.allCounters(); aud = dao.auditAll(); fx = dao.allFxRates()
            boxes = dao.boxes(); ops = dao.allSharedOps()
            for (b in boxes) sentDays[b.id] = dao.boxSentDays(b.id).sorted()
        }
        // The container version is read from the rows actually going into the file, never supplied by the caller. A caller
        // that forgot to say "this book holds a three-decimal currency" used to produce a file at container 5 or 6 whose
        // currency rows declared three decimals, and restore then refused the app's own backup - a backup that silently
        // does not come back. Deriving it here means no caller, present or future, can get that wrong.
        // Three sources, because the file carries three kinds of amount: the ledger's currency rows, the currencies the
        // entries themselves name, and the cashbook record handed in as an extra (which declares its own scales, and is
        // read back through CashbookCodec rather than by this class). Any of them saying "not hundredths" raises the
        // container, so the file is refused whole by an older build instead of failing later, halfway through a restore.
        val cashbookScales = extras.filter { it.type == CASHBOOK }.mapNotNull { it.row["exponents"] as? Map<*, *> }
            .flatMap { m -> m.values.mapNotNull { (it as? Long)?.toInt() } }
        val carriesScale = cur.any { it.minorExponent != app.qayyid.domain.Currencies.DEFAULT_EXPONENT } ||
            ent.any { app.qayyid.domain.Currencies.exponent(it.currency) != app.qayyid.domain.Currencies.DEFAULT_EXPONENT } ||
            cashbookScales.any { it != app.qayyid.domain.Currencies.DEFAULT_EXPONENT }
        val containerVersion = testOnlyContainerVersion
            ?: if (carriesScale) maxOf(formatVersion, Qyb.SCALE_FROM_VERSION) else formatVersion
        // A personal file below container 6 would carry no mode key and read back as business.
        require(mode != BackupMode.PERSONAL || containerVersion >= Qyb.MODE_FROM_VERSION) { "a personal backup needs container ${Qyb.MODE_FROM_VERSION} or later" }
        val meta = linkedMapOf<String, Any?>("created_at" to now, "app_version" to appVersion, "db_schema_version" to DB_SCHEMA_VERSION)
        if (containerVersion >= Qyb.MODE_FROM_VERSION) meta["mode"] = mode.key
        val md = MessageDigest.getInstance("SHA-256")
        // Version 3 carries payment_allocation.origin. An older app refuses the file ("update the app") instead of
        // restoring rows whose meaning it does not know, which is the right answer for a money file.
        val sink = Qyb.encrypt(out, password, recoveryKey, meta, iterations, formatVersion = containerVersion)
        fun line(type: String, row: Map<String, Any?>) {
            val bytes = (MiniJson.write(linkedMapOf("t" to type, "r" to row)) + "\n").toByteArray(Charsets.UTF_8)
            md.update(bytes); sink.write(bytes)
        }
        biz.forEach { line("business", Rows.toMap(it)) }
        cur.forEach { line("currency", Rows.toMap(it)) }
        par.forEach { line("party", Rows.toMap(it)) }
        ent.forEach { line("ledger_entry", Rows.toMap(it)) }
        alo.forEach { line("payment_allocation", Rows.toMap(it)) }
        cnt.forEach { line("reference_counter", Rows.toMap(it)) }
        aud.forEach { line("audit_log", Rows.toMap(it)) }
        // Only a version 4 file carries rates: writing them into a file labelled 3 would be a file no build ever made,
        // and the test that proves an old backup still restores has to see the shape an old build actually wrote.
        if (containerVersion >= 4) fx.forEach { line("fx_rate", Rows.toMap(it)) }
        // The shared box rows (box, shared_op) are written from format 5 on. A book with no box writes none.
        val withBox = containerVersion >= Qyb.BOX_FROM_VERSION
        // The days already handed off travel on the box record itself, as an optional field: an older reader ignores it, and no new
        // record type is introduced (restoreInto refuses a type it does not know).
        if (withBox) boxes.forEach { line("box", Rows.boxWithDays(it, sentDays[it.id] ?: emptyList())) }
        if (withBox) ops.forEach { line("shared_op", Rows.toMap(it)) }
        extras.forEach { line(it.type, it.row) }
        val counts = linkedMapOf<String, Long>("business" to biz.size.toLong(), "currency" to cur.size.toLong(),
            "party" to par.size.toLong(), "ledger_entry" to ent.size.toLong(), "payment_allocation" to alo.size.toLong(),
            "reference_counter" to cnt.size.toLong(), "audit_log" to aud.size.toLong(),
            "fx_rate" to (if (containerVersion >= 4) fx.size.toLong() else 0L))
        if (withBox && boxes.isNotEmpty()) counts["box"] = boxes.size.toLong()
        if (withBox && ops.isNotEmpty()) counts["shared_op"] = ops.size.toLong()
        extras.groupingBy { it.type }.eachCount().forEach { (k, v) -> counts[k] = v.toLong() }
        val balances = ent.groupBy { Triple(it.partyId, it.side, it.currency) }.map { (k, v) ->
            linkedMapOf<String, Any?>("party" to k.first, "side" to k.second, "currency" to k.third,
                "balance" to v.sumOf { it.effectMinor }, "entries" to v.size.toLong()) }
        val manifest = linkedMapOf<String, Any?>("counts" to counts, "sha256" to hex(md.digest()), "balances" to balances,
            "audit_head" to (aud.lastOrNull()?.hash?.let { hex(it) }))
        sink.write((MiniJson.write(linkedMapOf("t" to "manifest", "r" to manifest)) + "\n").toByteArray(Charsets.UTF_8))
        sink.close()
        return RestoreSummary(now, counts, balances.size, extras.firstOrNull { it.type == CASHBOOK }?.row, containerVersion,
            mode = if (containerVersion >= Qyb.MODE_FROM_VERSION) mode else BackupMode.BUSINESS,
            budgets = extras.firstOrNull { it.type == BUDGETS }?.row)
    }

    companion object {
        /** Record type of the cashbook inside a backup (versioned by its own "format" field). A backup made before it existed has none. */
        const val CASHBOOK = "cashbook"

        /** The budgets file, carried as its own record: a budget is a lens over this book's rows, so it travels with the book. */
        const val BUDGETS = "budgets"

        /**
         * Reads the clear header only. Throws [CorruptBackupException] for a file that is not one of ours and [NewerFormatException]
         * for a container this build does not know. A file below container 6 is business; a v6 file must name a known mode, and a
         * file below 6 that names one is not a file this app wrote.
         */
        fun peek(file: ByteArray): BackupFileInfo {
            val header = Qyb.readHeader(java.io.ByteArrayInputStream(file))
            val version = (header["format_version"] as? Long)?.toInt() ?: throw CorruptBackupException("no version")
            if (version > Qyb.FORMAT_VERSION) throw NewerFormatException(version)
            if (version < 1) throw CorruptBackupException("bad version")
            val mode = header["mode"]
            if (version < Qyb.MODE_FROM_VERSION) {
                if (mode != null) throw CorruptBackupException("mode in an older container")
                return BackupFileInfo(BackupMode.BUSINESS, version)
            }
            return BackupFileInfo(BackupMode.fromKey(mode) ?: throw CorruptBackupException("unknown mode"), version)
        }
        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        /** A refusal with its literal code, and with the cause when the refusal came from something that threw. */
        private fun fail(refusal: RestoreRefusal, reason: String, cause: Throwable? = null): Nothing =
            throw RestoreFailedException(reason, cause, refusal)

        /**
         * Restores into [staging], which must be a new empty database created WITHOUT triggers. Verifies everything,
         * then installs the triggers. On any failure it throws and the caller discards [staging]; nothing else is touched.
         * A row that breaks a database constraint is reported as [RestoreFailedException], never as a raw SQLite error.
         * Throws the backup exceptions for a wrong secret, damage or a newer format.
         *
         * [stamp] is null by default only so that the many existing call sites (about forty, in tests and instrumented
         * tests) keep compiling without being edited: the author of this change cannot compile them. With null the shared-box
         * origin rows are read as stored. The one production caller, BackupController.stage, passes a stamp, and that is
         * the safeguard: a second production caller that omits it would restore rows stamped by another device. The
         * re-audit must confirm that no second production caller of restoreInto exists.
         */
        fun restoreInto(staging: QayyidDatabase, file: ByteArray, secret: Secret, stamp: RestoreStamp? = null, expectMode: BackupMode,
                        /**
                         * The book this restore is for, so a refusal the staging repository meets is filed under it (StorageRefusals) instead
                         * of going to whichever book opened last. A validation-only run into a scratch database passes the book it is checking
                         * for, which is still the book whose merchant would have read the line.
                         */
                        bookTag: String = "",
        ): RestoreSummary {
            val info = peek(file)
            if (info.mode != expectMode) throw WrongModeException(info.mode, expectMode)
            val d = staging.ledgerDao()
            // Every table, not only business and entries: a leftover row anywhere would collide on insert.
            if (d.business() != null || d.entryCount() != 0 || d.partyCount() != 0 || d.currencyCount() != 0 ||
                d.allocationCount() != 0 || d.counterCount() != 0 || d.auditCount() != 0 || d.fxRateCount() != 0 ||
                d.boxCount() != 0 || d.sharedOpCount() != 0
            ) fail(RestoreRefusal.STAGING_NOT_EMPTY, "staging database is not empty")
            val header = Qyb.readHeader(java.io.ByteArrayInputStream(file))
            val createdAt = (header["created_at"] as? Long) ?: 0L
            val fileVersion = (header["format_version"] as? Long)?.toInt() ?: 1
            // A file written before version 3 has no allocation origin, and every allocation row in it came from the old
            // write-time FIFO spread. Restoring those rows as they are would read as "the merchant placed this by hand"
            // and freeze the spread where it was, which is the defect the origin column exists to remove. So they are
            // counted and dropped: the debts and payments come across, and FIFO recomputes the spread at read time.
            val dropLegacyAllocations = fileVersion < 3
            val plain = Qyb.decrypt(java.io.ByteArrayInputStream(file), secret)
            val reader = plain.bufferedReader(Charsets.UTF_8)
            val md = MessageDigest.getInstance("SHA-256")
            val counts = LinkedHashMap<String, Long>()
            var manifest: Map<String, Any?>? = null
            var cashbook: Map<String, Any?>? = null
            // The budgets record the file carries. Read here and handed back on the summary, because the budget file is
            // not a table in this database: the controller writes it after the swap. Without this the summary said the
            // file carried no budgets and every restore cleared the merchant's budgets - the same shape as the export
            // writing a record the reader did not know (17 Dec 2026).
            var budgets: Map<String, Any?>? = null
            // The entries a reversal in this file already cancels. The app itself cannot write two reversals of one entry: the unique
            // index on reverses_entry_id refuses the second one. So a file that carries them came from somewhere else, and without this
            // the insert would fail on that index and the merchant would read a raw SQLite sentence. Counted here, the refusal says it.
            val reversedInFile = HashSet<String>()
            try {
                staging.runInTransaction {
                    while (true) {
                        val text = reader.readLine() ?: break
                        if (manifest != null) fail(RestoreRefusal.DATA_AFTER_MANIFEST, "data after the manifest")
                        val obj = try { MiniJson.parseObject(text) } catch (e: Exception) { throw CorruptBackupException("bad record") }
                        @Suppress("UNCHECKED_CAST") val row = obj["r"] as? Map<String, Any?> ?: fail(RestoreRefusal.RECORD_WITHOUT_DATA, "record without data")
                        when (val t = obj["t"] as? String) {
                            "manifest" -> manifest = row
                            "business" -> d.insertBusiness(Rows.business(row))
                            "currency" -> {
                                val c = Rows.currency(row)
                                // The row declares the currency's decimal places, and the app's own rule for that code is in
                                // Currencies. The two must agree, in every container: a version 7 file that says KWD is
                                // hundredths would otherwise be accepted and then read at thousandths, a tenfold error, and
                                // a pre-7 file that declares anything but hundredths cannot have been written by a build that
                                // knew about scales. Disagreement is refused whole, never rescaled.
                                val mine = app.qayyid.domain.Currencies.exponent(c.code)
                                if (c.minorExponent != mine) {
                                    fail(RestoreRefusal.CURRENCY_DECIMALS, "currency " + c.code + " declares " + c.minorExponent + " decimals; this app reads it at " + mine + " (file version " + fileVersion + ")")
                                }
                                // A container older than 7 promises that every amount in it is hundredths, because that is
                                // the only rule the build that wrote it knew. A row in one that declares anything else is a
                                // file from no real build, and an older phone would read it silently at the wrong scale.
                                if (fileVersion < Qyb.SCALE_FROM_VERSION && c.minorExponent != app.qayyid.domain.Currencies.DEFAULT_EXPONENT) {
                                    fail(RestoreRefusal.CURRENCY_DECIMALS, "currency " + c.code + " declares " + c.minorExponent + " decimals; this app reads it at " + mine + " (file version " + fileVersion + ")")
                                }
                                d.insertCurrency(c)
                            }
                            "party" -> d.insertParty(Rows.party(row))
                            "ledger_entry" -> {
                                val e = Rows.entry(row)
                                if (!app.qayyid.domain.IsoDate.isValid(e.entryDate) || (e.dueDate != null && !app.qayyid.domain.IsoDate.isValid(e.dueDate))) fail(RestoreRefusal.ENTRY_DATE_INVALID, "entry date is not a valid date")
                                // The second invariant, and the one this check did not have: a due date may not fall before the debt's own
                                // date (domain EntryDates, the same rule recordDebt and editEntryDate apply). A file that breaks it would put a
                                // row in the book that the app refuses to create, and every age figure would be built on it.
                                if (!app.qayyid.domain.EntryDates.dueIsAllowed(e.entryDate, e.dueDate)) fail(RestoreRefusal.DUE_DATE_BEFORE_ENTRY, "a due date falls before its entry's date")
                                // Two reversals of one entry, named before the unique index turns it into a database sentence. Its own type, so
                                // the refusal reaches the screen as a sentence rather than as the generic "did not pass the check".
                                e.reversesEntryId?.let { if (!reversedInFile.add(it)) throw RestoreDoubleReversalException(it) }
                                d.insertEntry(e)
                            }
                            "payment_allocation" -> if (!dropLegacyAllocations) d.insertAllocation(Rows.allocation(row))
                            "reference_counter" -> d.insertCounter(Rows.counter(row))
                            "audit_log" -> d.insertAudit(Rows.audit(row))
                            // Rates are not stored any more, so a legacy file's rate rows are not written at all: the record is
                            // still read, counted and digested (the file is verified as it was written), and only the insert is
                            // skipped. This names the record it drops and touches no other table.
                            "fx_rate" -> Unit
                            "box" -> {
                                if (fileVersion < Qyb.BOX_FROM_VERSION) fail(RestoreRefusal.BOX_RECORD_IN_OLDER_FILE, "box record in an older file")
                                val b = Rows.box(row)
                                d.insertBox(b)
                                Rows.boxDays(row).forEach { day -> d.insertBoxSentDay(BoxSentDayEntity(b.id, day)) }
                            }
                            "shared_op" -> { if (fileVersion < Qyb.BOX_FROM_VERSION) fail(RestoreRefusal.SHARED_OP_IN_OLDER_FILE, "shared_op record in an older file"); d.insertSharedOp(Rows.sharedOp(row, stamp)) }
                            CASHBOOK -> { if (cashbook != null) fail(RestoreRefusal.TWO_CASHBOOK_RECORDS, "two cashbook records"); cashbook = row }
                            // The budgets record is not a table in this database: it is read off the summary and written to the
                            // book's budget file by the controller, after the swap. It is still verified and counted here like
                            // every other record; only the insert is skipped. Without this branch every restore of a file that
                            // carried budgets failed with "unknown record type budgets" and took the whole book with it
                            // (17 Dec 2026).
                            // The record is carried, not inserted, so there is no table to conflict with - but two of them
                            // is a file no build wrote, and the cashbook line above refuses the same way rather than
                            // picking whichever came first.
                            BUDGETS -> { if (budgets != null) fail(RestoreRefusal.TWO_BUDGETS_RECORDS, "two budgets records"); budgets = row }
                            else -> fail(RestoreRefusal.UNKNOWN_RECORD_TYPE, "unknown record type $t")
                        }
                        if (obj["t"] != "manifest") {
                            md.update((text + "\n").toByteArray(Charsets.UTF_8))
                            counts.merge(obj["t"] as String, 1L, Long::plus)
                        }
                    }
                    // Void-before-reverse, the same rule the box import applies: a cancellation in the file whose row still
                    // carries a live placement would leave money placed on a row that no longer stands, and the restored book
                    // would show a spread on a cancelled entry. App-written files never carry this (reverse() voids a payment's
                    // placements and refuses a debt that still has any), so this refuses only a hand-edited or broken file, and
                    // the whole restore rolls back with it.
                    restoreReversalViolation(d.allEntries()) { id -> d.liveAllocationsOn(id).isNotEmpty() }?.let { throw RestoreReversalNeedsVoidException(it) }
                }
            } catch (e: RestoreFailedException) {
                throw e
            } catch (e: CorruptBackupException) {
                throw e
            // The two named refusals are rethrown like the two above. They are not RestoreFailedException on purpose - each carries a fact the
            // screen says in its own words - so the catch-all below was converting them into "the copy did not pass the check", which is
            // exactly the generic sentence they exist to replace. The order of the restore's checks is unchanged: the row rules run inside the
            // transaction, the counts and the digest after the loop, and this catch-all last.
            } catch (e: RestoreDoubleReversalException) {
                throw e
            } catch (e: RestoreReversalNeedsVoidException) {
                throw e
            } catch (e: android.database.sqlite.SQLiteConstraintException) {
                // The split is by what the exception says about the FILE, not by its class. A constraint refused a row the file carried, so the
                // file carries a duplicate: named, with its own sentence and code, because the merchant can do something about it. Letting the
                // raw type out would show him a database constraint name, and folding it back into "the copy did not pass the check" would hide
                // the one fact that tells him what to fix.
                throw RestoreDuplicateRowException(e)
            } catch (e: Exception) {
                // A storage failure is the phone, not the file: it keeps its own type so the caller's disk-full and unreadable-file
                // handling still recognises it, and it carries its cause out with it.
                if (e is android.database.sqlite.SQLiteException || e is java.io.IOException) throw e
                // A duplicate key or another constraint means the file does not fit this schema.
                // Report it the same way as any other bad backup instead of letting a raw SQLite error out - and keep the cause, so the
                // log can say which constraint refused rather than only that something did.
                fail(RestoreRefusal.RESTORE_FAILED, "restore failed: " + (e.message ?: e.javaClass.simpleName), e)
            }
            val summary = try {
                val m = manifest ?: fail(RestoreRefusal.MANIFEST_MISSING, "manifest missing (incomplete backup)")
                @Suppress("UNCHECKED_CAST") val mCounts = (m["counts"] as Map<String, Any?>).mapValues { it.value as Long }
                for (t in listOf("business", "currency", "party", "ledger_entry", "payment_allocation", "reference_counter", "audit_log", "fx_rate", "box", "shared_op", CASHBOOK)) {
                    if ((counts[t] ?: 0L) != (mCounts[t] ?: 0L)) fail(RestoreRefusal.ROW_COUNT_DIFFERS, "row count differs for $t")
                }
                if (hex(md.digest()) != m["sha256"]) fail(RestoreRefusal.CONTENT_DIGEST_DIFFERS, "content digest differs")

                // shape rules that the triggers enforce for new data
                val bad = staging.openHelper.writableDatabase.query(
                    """SELECT COUNT(*) FROM ledger_entry e WHERE amount_minor <= 0 OR NOT (
                         (type='DEBT' AND effect_minor=amount_minor) OR (type='PAYMENT' AND effect_minor=-amount_minor)
                         OR (type='REVERSAL' AND reverses_entry_id IS NOT NULL AND ABS(effect_minor)=amount_minor))
                       OR party_id NOT IN (SELECT id FROM party) OR currency NOT IN (SELECT code FROM currency)
                       OR (type <> 'REVERSAL' AND NOT EXISTS (
                             SELECT 1 FROM party p WHERE p.id = e.party_id AND
                               ((e.side='RECEIVABLE' AND p.is_customer=1) OR (e.side='PAYABLE' AND p.is_supplier=1))))
                       OR (type <> 'REVERSAL' AND NOT EXISTS (
                             SELECT 1 FROM currency c WHERE c.code = e.currency AND c.enabled = 1))""",
                ).use { c -> c.moveToFirst(); c.getLong(0) }
                if (bad != 0L) fail(RestoreRefusal.ENTRIES_BREAK_LEDGER_RULES, "entries break the ledger rules")
                // The rule reverse() applies to a new reversal, applied to a restored one: the target exists, it is in the same
                // account, and it is not itself a reversal. The shape check above only says the row has a target; without
                // this, a hand-built file can carry a reversal pointing at nothing or at another account, and the row's effect
                // counts while nothing shows as cancelled - a silent wrong number.
                val badReversal = staging.openHelper.writableDatabase.query(
                    """SELECT COUNT(*) FROM ledger_entry r WHERE r.type='REVERSAL' AND NOT EXISTS (
                         SELECT 1 FROM ledger_entry t WHERE t.id = r.reverses_entry_id
                           AND t.party_id = r.party_id AND t.side = r.side AND t.currency = r.currency AND t.type <> 'REVERSAL')""",
                ).use { c -> c.moveToFirst(); c.getLong(0) }
                if (badReversal != 0L) fail(RestoreRefusal.REVERSAL_TARGET_MISSING, "a reversal points at no usable entry")
                // The app's own amount cap (Ledger refuses an entry above MAX_UNITS), so no backup this app wrote can hold one.
                val overCap = staging.openHelper.writableDatabase.query(
                    "SELECT COUNT(*) FROM ledger_entry WHERE amount_minor > " + Ledger.MAX_UNITS,
                ).use { c -> c.moveToFirst(); c.getLong(0) }
                if (overCap != 0L) fail(RestoreRefusal.AMOUNT_ABOVE_LIMIT, "an amount is above the app limit")
                val badAlloc = staging.openHelper.writableDatabase.query(
                    """SELECT COUNT(*) FROM payment_allocation a WHERE amount_minor <= 0
                       OR payment_entry_id NOT IN (SELECT id FROM ledger_entry WHERE type='PAYMENT')
                       OR debt_entry_id NOT IN (SELECT id FROM ledger_entry WHERE type='DEBT')""",
                ).use { c -> c.moveToFirst(); c.getLong(0) }
                if (badAlloc != 0L) fail(RestoreRefusal.ALLOCATIONS_BREAK_RULES, "allocations break the ledger rules")
                // The same rules the alloc_rules trigger applies to new allocations. Staging gets its triggers only after the
                // rows are inserted, so restored rows must be held to them here: one account per allocation, and the active
                // allocations of a payment / of a debt never add up to more than that payment / debt.
                val wrongAccount = staging.openHelper.writableDatabase.query(
                    """SELECT COUNT(*) FROM payment_allocation a
                       JOIN ledger_entry p ON p.id = a.payment_entry_id JOIN ledger_entry d ON d.id = a.debt_entry_id
                       WHERE NOT (p.party_id = d.party_id AND p.side = d.side AND p.currency = d.currency)""",
                ).use { c -> c.moveToFirst(); c.getLong(0) }
                if (wrongAccount != 0L) fail(RestoreRefusal.ALLOCATIONS_DIFFERENT_ACCOUNTS, "allocations join different accounts")
                val overAllocated = staging.openHelper.writableDatabase.query(
                    """SELECT (SELECT COUNT(*) FROM ledger_entry e WHERE e.type = 'PAYMENT' AND
                                (SELECT COALESCE(SUM(a.amount_minor),0) FROM payment_allocation a WHERE a.payment_entry_id = e.id AND a.voided_at IS NULL) > e.amount_minor)
                            + (SELECT COUNT(*) FROM ledger_entry e WHERE e.type = 'DEBT' AND
                                (SELECT COALESCE(SUM(a.amount_minor),0) FROM payment_allocation a WHERE a.debt_entry_id = e.id AND a.voided_at IS NULL) > e.amount_minor)""",
                ).use { c -> c.moveToFirst(); c.getLong(0) }
                if (overAllocated != 0L) fail(RestoreRefusal.ALLOCATIONS_TOO_LARGE, "allocations are larger than their payment or debt")
                // A counter at or behind an existing reference would hand out a duplicate reference on the next entry.
                val counters = d.allCounters().associate { it.kind to it.nextValue }
                val highest = HashMap<String, Long>()
                for (e in d.allEntries()) {
                    val dash = e.reference.lastIndexOf('-')
                    val n = if (dash > 0) e.reference.substring(dash + 1).toLongOrNull() else null
                    if (n != null) highest.merge(e.reference.substring(0, dash), n, ::maxOf)
                }
                for ((kind, top) in highest) if ((counters[kind] ?: 1L) <= top) fail(RestoreRefusal.REFERENCE_COUNTER_BEHIND, "a reference counter is behind existing references")

                val repo = LedgerRepository(staging, bookTag = bookTag)
                if (repo.verifyAll().isNotEmpty()) fail(RestoreRefusal.BALANCES_MISMATCH, "balances do not match entries and allocations")
                @Suppress("UNCHECKED_CAST") val balances = m["balances"] as List<Map<String, Any?>>
                for (b in balances) {
                    val got = repo.balance(b["party"] as String, Side.valueOf(b["side"] as String), b["currency"] as String)
                    if (got != b["balance"] as Long) fail(RestoreRefusal.BALANCE_DIFFERS_MANIFEST, "balance differs from the manifest")
                }
                if (balances.size != d.accounts().size) fail(RestoreRefusal.ACCOUNT_LIST_DIFFERS, "account list differs from the manifest")
                // A rate means "1 unit of this currency = rate / 10^6 of the display currency". Without a stated display
                // currency the numbers are unattributable, so a file that carries rates must carry its base.
                if (d.fxRateCount() != 0 && d.business()?.fxBase.isNullOrEmpty()) fail(RestoreRefusal.RATES_WITHOUT_BASE, "rates without a display currency")
                if (repo.auditBroken() != null) fail(RestoreRefusal.AUDIT_CHAIN_BROKEN, "audit chain is broken")
                val head = d.lastAudit()?.hash?.let { hex(it) }
                if (head != m["audit_head"]) fail(RestoreRefusal.AUDIT_HEAD_DIFFERS, "audit head differs from the manifest")
                // After the manifest balances and the audit head have been checked against the file as written, and as its own step
                // on the staging database: an archived party with a non-zero balance comes back active, with an audit row.
                val brought = repo.reactivateArchivedWithBalance(null, "restore: the party has a non-zero balance")
                RestoreSummary(createdAt, mCounts, balances.size, cashbook, fileVersion, brought, info.mode, budgets)
            } catch (e: RestoreFailedException) {
                throw e
            } catch (e: RestoreDuplicateRowException) {
                throw e
            } catch (e: android.database.sqlite.SQLiteConstraintException) {
                throw RestoreDuplicateRowException(e)
            } catch (e: Exception) { // a malformed manifest (wrong types, missing fields) is a bad backup, not a crash
                // Unless it was the disk. This catch is broad by design - a manifest with wrong types must not crash the app - but it used
                // to recast a storage failure as malformed input, which is the one thing a full disk and a broken file do NOT have in
                // common: one is fixed by making space, the other by restoring a different file.
                if (e is android.database.sqlite.SQLiteException || e is java.io.IOException) throw e
                fail(RestoreRefusal.MANIFEST_MALFORMED, "manifest is malformed", e)
            }

            QayyidDatabase.installTriggers(staging.openHelper.writableDatabase)
            return summary
        }
    }
}

/** Entity <-> flat map conversion for the backup lines. */
internal object Rows {
    private fun b64(b: ByteArray) = java.util.Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = java.util.Base64.getDecoder().decode(s)
    private fun s(m: Map<String, Any?>, k: String) = m[k] as? String ?: throw CorruptBackupException("missing $k")
    private fun sn(m: Map<String, Any?>, k: String) = m[k] as String?
    private fun l(m: Map<String, Any?>, k: String) = m[k] as? Long ?: throw CorruptBackupException("missing $k")
    private fun ln(m: Map<String, Any?>, k: String) = m[k] as Long?
    private fun bo(m: Map<String, Any?>, k: String) = m[k] as? Boolean ?: throw CorruptBackupException("missing $k")

    /**
     * A name a file carries: blank and control characters are refused here, not accepted because the reader only wanted a
     * string. A blank name renders as an empty row, and a newline breaks the statement header and the file name the name is
     * written into. Refusing the file is deliberate: a restore that quietly renamed or dropped a party would be a lying
     * restore, and the merchant would find out from a wrong balance.
     */
    private fun nm(m: Map<String, Any?>, k: String): String {
        val t = s(m, k).trim()
        if (t.isEmpty()) throw CorruptBackupException("$k is empty")
        if (t.any { it < ' ' || it == '\u007F' || it == '\u0085' || it == '\u2028' || it == '\u2029' }) throw CorruptBackupException("$k has a control character")
        return t
    }

    fun toMap(e: BusinessEntity) = linkedMapOf<String, Any?>("id" to e.id.toLong(), "name" to e.name, "country" to e.country,
        "created_at" to e.createdAt, "default_currency" to e.defaultCurrency, "fx_base" to e.fxBase)
    // A version 3 file has no currency keys. Absent reads as empty, and empty means "the country currency", which is
    // what those books used - never a guessed code.
    fun business(m: Map<String, Any?>) = BusinessEntity(l(m, "id").toInt(), nm(m, "name"), s(m, "country"), l(m, "created_at"),
        sn(m, "default_currency") ?: "", sn(m, "fx_base") ?: "")
    fun toMap(e: CurrencyEntity) = linkedMapOf<String, Any?>("code" to e.code, "minor_exponent" to e.minorExponent.toLong(),
        "display_decimals" to e.displayDecimals.toLong(), "enabled" to e.enabled)
    fun currency(m: Map<String, Any?>) = CurrencyEntity(s(m, "code"), l(m, "minor_exponent").toInt(), l(m, "display_decimals").toInt(), bo(m, "enabled"))
    fun toMap(e: PartyEntity) = linkedMapOf<String, Any?>("id" to e.id, "name" to e.name, "phone" to e.phone,
        "is_customer" to e.isCustomer, "is_supplier" to e.isSupplier, "archived_at" to e.archivedAt, "created_at" to e.createdAt)
    fun party(m: Map<String, Any?>) = PartyEntity(s(m, "id"), nm(m, "name"), sn(m, "phone"), bo(m, "is_customer"), bo(m, "is_supplier"), ln(m, "archived_at"), l(m, "created_at"))
    fun toMap(e: LedgerEntryEntity) = linkedMapOf<String, Any?>("id" to e.id, "reference" to e.reference, "type" to e.type,
        "party_id" to e.partyId, "side" to e.side, "currency" to e.currency, "amount_minor" to e.amountMinor, "effect_minor" to e.effectMinor,
        "entry_date" to e.entryDate, "due_date" to e.dueDate, "description" to e.description, "created_at" to e.createdAt,
        "reverses_entry_id" to e.reversesEntryId, "correction_of_id" to e.correctionOfId, "actor" to e.actor,
        "purpose" to e.purpose)
    // purpose rides on the ledger_entry record with no container bump: a build that does not know it ignores it, and a
    // file without it (every pre-4 file) reads as PURPOSE_NONE, which is what those rows were.
    fun entry(m: Map<String, Any?>) = LedgerEntryEntity(s(m, "id"), s(m, "reference"), s(m, "type"), s(m, "party_id"), s(m, "side"),
        s(m, "currency"), l(m, "amount_minor"), l(m, "effect_minor"), s(m, "entry_date"), sn(m, "due_date"), sn(m, "description"),
        l(m, "created_at"), sn(m, "reverses_entry_id"), sn(m, "correction_of_id"), s(m, "actor"),
        sn(m, "purpose") ?: LedgerEntryEntity.PURPOSE_NONE)
    fun toMap(e: AllocationEntity) = linkedMapOf<String, Any?>("id" to e.id, "payment_entry_id" to e.paymentEntryId,
        "debt_entry_id" to e.debtEntryId, "amount_minor" to e.amountMinor, "created_at" to e.createdAt,
        "voided_at" to e.voidedAt, "origin" to e.origin)
    fun allocation(m: Map<String, Any?>) = AllocationEntity(s(m, "id"), s(m, "payment_entry_id"), s(m, "debt_entry_id"),
        l(m, "amount_minor"), l(m, "created_at"), ln(m, "voided_at"),
        s(m, "origin").ifEmpty { AllocationEntity.ORIGIN_MANUAL })
    fun toMap(e: ReferenceCounterEntity) = linkedMapOf<String, Any?>("kind" to e.kind, "next_value" to e.nextValue)
    fun counter(m: Map<String, Any?>) = ReferenceCounterEntity(s(m, "kind"), l(m, "next_value"))
    fun toMap(e: FxRateEntity) = linkedMapOf<String, Any?>("code" to e.code, "scaled_rate" to e.scaledRate, "rate_date" to e.rateDate)
    /**
     * A restored rate is held to the same range a typed one is, so a hand-edited file cannot plant an absurd rate and
     * have it render as a wrong equivalent. The base it belongs to is the business row's fx_base, restored in the same
     * file; [BackupService.restoreInto] refuses a file whose rates have no stated base.
     */
    fun fxRate(m: Map<String, Any?>): FxRateEntity {
        val code = s(m, "code").trim().uppercase()
        val scaled = l(m, "scaled_rate")
        if (code.isEmpty() || scaled <= 0L || scaled > app.qayyid.domain.FxEstimate.MAX_RATE_SCALED) {
            throw CorruptBackupException("rate out of range")
        }
        val date = sn(m, "rate_date") ?: ""
        if (date.isNotEmpty() && !app.qayyid.domain.IsoDate.isValid(date)) throw CorruptBackupException("rate date is not a valid date")
        return FxRateEntity(code, scaled, date)
    }
    // created_here travels on the same record as the days, for the same reason: an older reader ignores a key it does not know, and an
    // older file simply has none, which reads as "joined" - the answer that shows the warning, never the one that hides it.
    fun toMap(e: BoxEntity) = linkedMapOf<String, Any?>("id" to e.id, "name" to e.name, "created_at" to e.createdAt,
        "created_here" to if (e.createdHere) "1" else "0")
    fun box(m: Map<String, Any?>) = BoxEntity(s(m, "id"), s(m, "name"), l(m, "created_at"),
        (sn(m, "created_here") ?: "0").let { it == "1" || it.equals("true", ignoreCase = true) })

    /**
     * The box record, with the days this book already handed off carried as an optional field on the SAME record.
     *
     * Not a record type of its own: restoreInto refuses a record type it does not know, so a new type would need a container version
     * bump and an older app could not read a newer book at all. An extra field on a known record is ignored by an older reader, which
     * restores the book with no history - exactly what it had before this existed (Fateh, 14 Dec 2026).
     */
    fun boxWithDays(e: BoxEntity, days: List<String>) =
        toMap(e).apply { if (days.isNotEmpty()) put("days", days.joinToString(",")) }

    /**
     * The days a restored box record carried, if any. An older file has no such field at all, and a missing key must read as "none"
     * rather than fail the whole restore - the seeded test caught exactly that (14 Dec 2026).
     */
    fun boxDays(m: Map<String, Any?>): List<String> =
        (sn(m, "days") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
    fun toMap(e: SharedOpEntity) = linkedMapOf<String, Any?>("entry_id" to e.entryId, "box_id" to e.boxId,
        "device_id" to e.deviceId, "device_name" to e.deviceName, "created_at" to e.createdAt, "updated_at" to e.updatedAt,
        "actor" to e.actor)
    /**
     * With a [stamp] the row takes the restoring device's id and name, so this phone is the one that wrote it here. Its own
     * last-change time, created_at, entry, box and actor stay exactly as written - including the time with the stamp: a restore
     * that moved every restored row to the restore time made a book of history look like a day's work, and the day's box file
     * then carried rows from months ago (Fateh, 13 Dec 2026). A restored row is as old as it was, so it travels in the file of
     * its own day and never in today's. Without a stamp (tests only) the row is read as stored. The box row itself carries no
     * device fields, so it needs no stamp.
     */
    fun sharedOp(m: Map<String, Any?>, stamp: RestoreStamp? = null) = SharedOpEntity(s(m, "entry_id"), s(m, "box_id"),
        stamp?.deviceId ?: s(m, "device_id"), stamp?.deviceName ?: s(m, "device_name"),
        l(m, "created_at"), l(m, "updated_at"), s(m, "actor"))
    fun toMap(e: AuditEntity) = linkedMapOf<String, Any?>("seq" to e.seq, "at" to e.at, "actor" to e.actor, "action" to e.action,
        "entity_type" to e.entityType, "entity_id" to e.entityId, "before_json" to e.beforeJson, "after_json" to e.afterJson,
        "reason" to e.reason, "prev_hash" to b64(e.prevHash), "hash" to b64(e.hash))
    /** [reason] is optional: a backup written before v5 has no such key and restores with null, so both directions read. */
    fun audit(m: Map<String, Any?>) = AuditEntity(seq = l(m, "seq"), at = l(m, "at"), actor = s(m, "actor"), action = s(m, "action"),
        entityType = s(m, "entity_type"), entityId = s(m, "entity_id"), beforeJson = sn(m, "before_json"),
        afterJson = sn(m, "after_json"), reason = sn(m, "reason"), prevHash = unb64(s(m, "prev_hash")), hash = unb64(s(m, "hash")))
}

/**
 * The void-before-reverse rule, decided in one place so a test can hold it to its shape: the id of the first cancellation
 * whose row still carries a live placement, or null when the file is clean. A file written by this app never returns one
 * (reverse() voids a payment's placements and refuses a debt that still has any), so a hit means the file was edited or
 * written by a broken build, and the restore is refused whole rather than landing a book that shows a spread on a
 * cancelled row.
 */
internal fun restoreReversalViolation(entries: List<LedgerEntryEntity>, livePlacement: (String) -> Boolean): String? {
    for (e in entries) {
        if (e.type != "REVERSAL") continue
        val target = e.reversesEntryId ?: continue
        if (livePlacement(target)) return target
    }
    return null
}

/** A restore refused because a cancellation in the file still has money placed on the row it cancels. Named, so the screen can say it. */
class RestoreReversalNeedsVoidException(val entryId: String) : Exception("reversal on a row with a live placement: " + entryId)

/**
 * A restore refused because the file cancels one entry twice. Named for the same reason as the class above: the sentence is the whole
 * point. Nothing in the app can write such a file, so it came from somewhere else, and "the copy did not pass the check" would send the
 * merchant to try the same file again.
 */
class RestoreDoubleReversalException(val entryId: String) : Exception("an entry is reversed twice in this file: " + entryId)

/**
 * A restore refused because a row in the file breaks a uniqueness rule of the schema - the same row twice, or a row whose key is already
 * taken. The file's CONTENT is the problem, which the merchant can act on, so it is named like the other refusals instead of surfacing as a
 * raw constraint. This is the one SQLite failure that says something about the file rather than about the phone.
 */
class RestoreDuplicateRowException(cause: Throwable) : Exception("the file carries a row that is already in it", cause) {
    /** Stable code for the failure log: no merchant data, same value on every run. */
    val code: String get() = "restore_duplicate_row"
}
