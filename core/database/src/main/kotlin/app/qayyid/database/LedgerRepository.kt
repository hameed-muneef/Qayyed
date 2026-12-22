package app.qayyid.database

import app.qayyid.domain.CurrencyPolicy
import app.qayyid.domain.EntryType
import app.qayyid.domain.IsoDate
import app.qayyid.domain.Ledger
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import java.util.UUID

/**
 * Persistent ledger. Every use case runs in one database transaction (all or nothing). The domain
 * rules are checked here first, with typed errors; the triggers in [QayyidDatabase] are the backstop.
 * Blocking calls: call from a background dispatcher.
 */
class LedgerRepository(
    private val db: QayyidDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val actor: String = "owner",
    /**
     * Which book this repository writes, for the refusal log ([StorageRefusals]). The app passes the mode key; the default is the
     * unnamed book, which is what a test or a staging database is. A refusal from an unnamed tag is held under that tag (bounded, ten lines)
     * and handed to the first listener that registers for it. Nothing in the app registers a listener for the unnamed tag, so in production
     * such a line is HELD, not delivered - it is not dropped, and it is not filed under whichever book opened last, but nothing reads it
     * either. A repository built without a tag is therefore a repository whose refusals nobody sees; the app always passes one.
     */
    private val bookTag: String = "",
) {
    private val dao = db.ledgerDao()

    private fun <T> tx(block: () -> Result<T>): Result<T> {
        var out: Result<T>? = null
        try {
            db.runInTransaction { out = block(); if (out is Result.Err) throw Rollback() }
        } catch (_: Rollback) {
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            // The domain checks passed and the BOOK refused: a trigger's RAISE(ABORT), or a unique index when two saves race. The transaction
            // is rolled back and nothing is written. It is the value's refusal, not the phone's, so it gets its own result rather than the
            // storage one: the merchant's next move is to change what he entered. reportRefusal is untouched, so the trigger's own name still
            // reaches the diagnostics exactly once.
            reportRefusal(e)
            return err(LedgerError.RefusedByBook)
        } catch (e: android.database.sqlite.SQLiteException) {
            // Every other database failure is the phone: a full disk, a corrupt or unopenable file. The transaction is rolled back; the caller
            // gets a result instead of an exception it does not handle, and the exception goes to whoever is listening.
            reportRefusal(e)
            return err(LedgerError.Storage)
        }
        return out!!
    }

    /**
     * Tells the listener about a refusal, under THIS repository's book. A log that cannot be written (a full disk is the case
     * that matters) must never replace the refusal the caller is about to get: [StorageRefusals.report] keeps that failure to
     * itself, and the caller still receives its result.
     */
    private fun reportRefusal(e: Throwable) = StorageRefusals.report(bookTag, e)
    private class Rollback : RuntimeException()
    /**
     * The book's own clock, as a value. One clock reaches every write path: the repository stamps with it, the shared box's file
     * header and stamps take theirs from here, and the backup's own stamp comes from the same source. A test that sets "today"
     * therefore sets it once, and nothing downstream keeps a second clock. Production passes nothing and gets the wall clock.
     */
    fun now(): Long = clock()
    /** Today in the book's own clock, as an ISO date: the boundary the future-date rule compares against. */
    private fun todayIso(): String =
        java.time.Instant.ofEpochMilli(clock()).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    private fun err(e: LedgerError) = Result.Err(e)

    private fun audit(action: String, type: String, id: String, before: String?, after: String?, reason: String? = null) {
        val prev = dao.lastAudit()?.hash ?: AuditChain.GENESIS
        val at = clock()
        val cleanReason = reason?.trim()?.ifEmpty { null }
        val h = AuditChain.hash(prev, at, actor, action, type, id, before, after, cleanReason)
        dao.insertAudit(AuditEntity(at = at, actor = actor, action = action, entityType = type, entityId = id, reason = cleanReason,
            beforeJson = before, afterJson = after, prevHash = prev, hash = h))
    }

    private fun json(vararg kv: Pair<String, String?>) =
        kv.joinToString(",", "{", "}") { (k, v) -> "\"$k\":" + (v?.let { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" } ?: "null") }

    private fun reference(kind: String): String {
        dao.ensureCounter(kind)
        val n = dao.counter(kind)
        dao.bumpCounter(kind)
        return "$kind-" + n.toString().padStart(6, '0')
    }

    // ---- setup ----
    fun setupBusiness(name: String, country: String, currencies: List<String>): Result<Unit> {
        val clean = app.qayyid.domain.ShopName.clean(name) ?: return Result.Err(LedgerError.BusinessNameInvalid)
        return tx {
            dao.insertBusiness(BusinessEntity(name = clean, country = country, createdAt = clock()))
            currencies.forEach { dao.insertCurrency(currencyRow(it)) }
            audit("business.create", "business", "1", null, json("name" to clean, "country" to country))
            Result.Ok(Unit)
        }
    }

    /**
     * The shop's name, edited. Same rule as first run (ShopName), audited with old and new value like a country change.
     *
     * A book with no business row has never been named: a switch creates the book and opens it, and only first run writes the row. Naming
     * it is therefore the FIRST write on that book and not a change, so the row is made here with the name just typed. A book that already
     * has a name goes through the same path it always did.
     */
    fun renameBusiness(newName: String): Result<Unit> = tx {
        val clean = app.qayyid.domain.ShopName.clean(newName) ?: return@tx err(LedgerError.BusinessNameInvalid)
        val b = dao.business()
        if (b == null) {
            dao.insertBusiness(BusinessEntity(name = clean, country = "", createdAt = clock()))
            audit("business.create", "business", "1", null, json("name" to clean))
            return@tx Result.Ok(Unit)
        }
        if (b.name == clean) return@tx Result.Ok(Unit)
        dao.setBusinessName(clean)
        audit("business.name.change", "business", "1", json("name" to b.name), json("name" to clean))
        Result.Ok(Unit)
    }

    /** Country decides the free currency (D-15). Changing it is audited with old and new value. */
    fun changeCountry(newCountry: String): Result<Unit> = tx {
        val b = dao.business() ?: return@tx err(LedgerError.UnknownEntry)
        dao.setCountry(newCountry)
        audit("business.country.change", "business", "1", json("country" to b.country), json("country" to newCountry))
        Result.Ok(Unit)
    }

    /** Using a currency in a transaction switches it on (owner). Which currencies a plan may use is a licence matter, not a ledger one. */
    fun useCurrency(code: String): Result<Unit> = tx {
        useCurrencyInTx(code)
        Result.Ok(Unit)
    }

    /** Adds [code] to the book when it is not there. Only for use inside a transaction the caller already holds. */
    private fun useCurrencyInTx(code: String) {
        if (dao.currency(code) == null) {
            dao.insertCurrency(currencyRow(code))
            audit("currency.enable", "currency", code, null, json("code" to code))
        }
    }

    /**
     * Switches a currency on, or adds it. Same effect as using it in a transaction, which is the other door.
     * A currency is never deleted, only disabled: its entries stay readable, exportable and restorable.
     */
    fun enableCurrency(code: String): Result<Unit> = tx {
        val c = code.trim().uppercase()
        if (c.isEmpty()) return@tx err(LedgerError.UnknownEntry)
        val existing = dao.currency(c)
        if (existing == null) {
            dao.insertCurrency(currencyRow(c))
            audit("currency.enable", "currency", c, null, json("code" to c))
        } else if (!existing.enabled) {
            dao.setCurrencyEnabled(c, true)
            audit("currency.enable", "currency", c, json("enabled" to "false"), json("enabled" to "true"))
        }
        Result.Ok(Unit)
    }

    /**
     * Switches a currency off. Refused when it holds anything, when it is the country currency, or when it is the
     * default. [cashbookRecords] is the cashbook's own count in that currency and is added to the ledger count here, so a
     * caller cannot pass a ledger-only total and disable a currency that still holds expenses.
     */
    fun disableCurrency(code: String, cashbookRecords: Int, countryCurrency: String): Result<Unit> = tx {
        val c = code.trim().uppercase()
        val b = dao.business() ?: return@tx err(LedgerError.UnknownEntry)
        if (dao.currency(c) == null) return@tx err(LedgerError.UnknownEntry)
        val records = dao.entryCountInCurrency(c) + cashbookRecords
        when (val why = CurrencyPolicy.canDisable(c, countryCurrency, b.defaultCurrency, b.fxBase, records)) {
            CurrencyPolicy.Disable.Country -> return@tx err(LedgerError.CurrencyIsCountry)
            CurrencyPolicy.Disable.Default -> return@tx err(LedgerError.CurrencyIsDefault)
            CurrencyPolicy.Disable.Display -> return@tx err(LedgerError.CurrencyIsDisplay)
            is CurrencyPolicy.Disable.InUse -> return@tx err(LedgerError.CurrencyInUse(why.records))
            CurrencyPolicy.Disable.Ok -> Unit
        }
        dao.setCurrencyEnabled(c, false)
        audit("currency.disable", "currency", c, json("enabled" to "true"), json("enabled" to "false"))
        Result.Ok(Unit)
    }

    /** What new entries start in. Empty means the country currency. The currency must be usable, so it is enabled here too. */
    fun setDefaultCurrency(code: String): Result<Unit> = tx {
        val c = code.trim().uppercase()
        if (c.isEmpty()) return@tx err(LedgerError.UnknownEntry)
        val b = dao.business() ?: return@tx err(LedgerError.UnknownEntry)
        if (dao.currency(c) == null) { dao.insertCurrency(currencyRow(c)); audit("currency.enable", "currency", c, null, json("code" to c)) }
        else if (dao.currency(c)?.enabled == false) { dao.setCurrencyEnabled(c, true); audit("currency.enable", "currency", c, json("enabled" to "false"), json("enabled" to "true")) }
        dao.setDefaultCurrency(c)
        audit("currency.default", "business", "1", json("default_currency" to b.defaultCurrency.ifEmpty { null }), json("default_currency" to c))
        Result.Ok(Unit)
    }

    // ---- display currency and rates (display only: these never touch an entry) ----

    /**
     * Deletes every stored rate record, naming the codes it removes, and returns how many went.
     *
     * Rates are not stored any more: the one-currency sheet asks for them every time. This runs on every open, so a book
     * restored from a legacy backup is cleaned on the next open rather than resurrecting stale rates. A book with no rates
     * is a strict no-op: the keyed read comes back empty and nothing is written at all. The delete names fx_rate and the
     * codes it removes, so it cannot reach a ledger row, and it never scans the ledger.
     */
    fun clearStoredRates(): Int {
        val codes = dao.fxRateCodes()
        if (codes.isEmpty()) return 0
        dao.deleteFxRatesNamed(codes)
        return codes.size
    }

    fun fxRates(): Map<String, Long> = dao.allFxRates().associate { it.code to it.scaledRate }
    fun fxDates(): Map<String, String> = dao.allFxRates().associate { it.code to it.rateDate }

    /**
     * Sets one rate: 1 [code] = [scaled] / 10^6 of the display currency. The display currency is written down the first
     * time a rate is set, so a file that carries rates always states the base they belong to.
     */
    fun setFxRate(code: String, scaled: Long, date: String, countryCurrency: String): Result<Unit> = tx {
        val c = code.trim().uppercase()
        // The same ceiling the screen enforces: a future caller must not be able to book a rate the backup would refuse.
        if (c.isEmpty() || scaled <= 0L || scaled > app.qayyid.domain.FxEstimate.MAX_RATE_SCALED) return@tx err(LedgerError.UnknownEntry)
        val b = dao.business()
        // A rate on the display currency itself is inert (the equivalent is null for the same currency) but it would sit in
        // the book and in every backup as a number nobody can use, so it is refused at the write path.
        val display = b?.fxBase?.ifEmpty { countryCurrency } ?: countryCurrency
        if (display.isNotEmpty() && c == display.trim().uppercase()) return@tx err(LedgerError.UnknownEntry)
        if (b != null && b.fxBase.isEmpty() && countryCurrency.isNotEmpty()) dao.setFxBase(countryCurrency)
        val before = dao.allFxRates().firstOrNull { it.code == c }?.scaledRate
        dao.putFxRate(FxRateEntity(c, scaled, date))
        audit("fx.rate", "fx_rate", c, before?.let { json("scaled_rate" to it.toString()) }, json("scaled_rate" to scaled.toString(), "rate_date" to date))
        Result.Ok(Unit)
    }

    fun removeFxRate(code: String): Result<Unit> = tx {
        val c = code.trim().uppercase()
        dao.deleteFxRate(c)
        audit("fx.rate.remove", "fx_rate", c, json("scaled_rate" to "set"), null)
        Result.Ok(Unit)
    }

    /**
     * Changes the display currency. The change is recorded, and the saved rate table - which nothing in the app reads any more - is
     * cleared rather than rewritten against the new base.
     */
    fun setFxBase(newBase: String, countryCurrency: String): Result<Unit> = tx {
        val nb = newBase.trim().uppercase()
        if (nb.isEmpty()) return@tx err(LedgerError.UnknownEntry)
        val b = dao.business() ?: return@tx err(LedgerError.UnknownEntry)
        // Nothing is written back. The saved rate table has no reader: equivalents come from the rates the merchant typed in the
        // one-currency view for that session (SessionRates), and the rates screen only picks the display currency. It used to be
        // rewritten here with rates derived from the old base, which meant the screen said "nothing changes" while a table the app
        // never reads was being rewritten - a contradiction a merchant cannot check and has no reason to trust. What is left of the
        // table is cleared: a rate filed under the old base is wrong for the new one, and a backup that carries rates without a
        // display currency is refused by this app's own restore.
        dao.clearFxRates()
        dao.setFxBase(nb)
        audit("fx.base", "business", "1", json("fx_base" to b.fxBase.ifEmpty { null }), json("fx_base" to nb))
        Result.Ok(Unit)
    }

    /**
     * One-time move of the rates that used to live in SharedPreferences into the book. Refused when the table already
     * holds a rate, so a second run can never overwrite a number the merchant has since set by hand.
     */
    fun importFxIfEmpty(rates: Map<String, Long>, dates: Map<String, String>, base: String): Boolean {
        val nb = base.trim().uppercase()
        // A rate with no base was never usable, and inventing a base the merchant never chose would put a number in his
        // book he did not enter. Worse, such a book would then fail this app's own "rates without a display currency"
        // check when its own backup is restored. So nothing is imported without a stated base.
        if (nb.isEmpty()) return false
        if (rates.isEmpty() || dao.fxRateCount() > 0) return false
        // The same ceiling a typed rate and a restored rate are held to. A legacy prefs value above it used to be imported
        // as it stood, and the app's own restore then refused every backup made afterwards with "rate out of range": a book
        // whose backup will not restore, which is the one failure a merchant cannot recover from. Such a value is skipped,
        // never clamped (clamping would invent a rate he never set), and it shows as a missing rate on the rates screen,
        // which is the state the app already has for a currency with no rate.
        val usable = rates.filterValues { it >= 1L && it <= app.qayyid.domain.FxEstimate.MAX_RATE_SCALED }
        val skipped = rates.size - usable.size
        // A refusal is reported to the failure log and then thrown on. Returning false here would read as "nothing to import",
        // and the caller sets its flag after a normal return: the migration would never run again and the old rates would sit
        // in the prefs unused. Thrown, the caller never reaches its flag, so the next start tries again.
        try {
            db.runInTransaction {
                for ((c, r) in usable) dao.putFxRate(FxRateEntity(c.trim().uppercase(), r, dates[c] ?: java.time.LocalDate.now().toString()))
                dao.setFxBase(nb)
                audit("fx.import", "fx_rate", "all", null, json("count" to usable.size.toString(), "skipped" to skipped.toString()))
            }
        } catch (e: android.database.sqlite.SQLiteException) {
            reportRefusal(e)
            throw e
        }
        return true
    }

    /**
     * The party-name rule for what a person types (the shop name's rule, ShopName.clean): invalid when blank or when it
     * carries a control or format character; too long over PARTY_MAX code points. Input only: the backup reader and the
     * shared-box import never call this, so a file is never refused over a name.
     */
    private fun cleanPartyName(name: String): Result<String> {
        val clean = app.qayyid.domain.ShopName.clean(name, Int.MAX_VALUE) ?: return err(LedgerError.PartyNameInvalid)
        if (clean.codePointCount(0, clean.length) > app.qayyid.domain.ShopName.PARTY_MAX) return err(LedgerError.PartyNameTooLong)
        return Result.Ok(clean)
    }

    fun addParty(name: String, phone: String?, isCustomer: Boolean, isSupplier: Boolean): Result<String> = tx {
        if (!isCustomer && !isSupplier) return@tx err(LedgerError.PartyNeedsRole)
        // A name is what every list, statement, reminder and file name shows. A blank one would render as an empty row, and
        // a control character (a newline in particular) breaks the statement header it is written into. The store trimmed
        // the name and never checked what was left, so this was a UI rule rather than a book rule.
        // The same rule as the shop name (ShopName.clean): a format character such as a direction override is refused, every
        // kind of space is one space, a name over PARTY_MAX is refused, not cut. It is written into every statement header and file name.
        val clean = when (val r = cleanPartyName(name)) { is Result.Ok -> r.value; is Result.Err -> return@tx r }
        val id = newId()
        dao.insertParty(PartyEntity(id, clean, phone, isCustomer, isSupplier, null, clock()))
        audit("party.create", "party", id, null, json("name" to clean))
        Result.Ok(id)
    }

    /**
     * Name and phone edit (owner: edit a customer). The id never changes, so every entry, allocation, reminder and
     * report keeps pointing at the same account. Audited with the old and the new value.
     */
    fun editParty(partyId: String, name: String, phone: String?, reason: String? = null): Result<Unit> = tx {
        val o = dao.party(partyId) ?: return@tx err(LedgerError.UnknownParty)
        // The same rule as the shop name (ShopName.clean): a format character such as a direction override is refused, every
        // kind of space is one space, a name over PARTY_MAX is refused, not cut. It is written into every statement header and file name.
        val clean = when (val r = cleanPartyName(name)) { is Result.Ok -> r.value; is Result.Err -> return@tx r }
        // Two live parties with one name cannot be told apart in a list, a statement header or a reminder, and the new-transaction screen
        // already refuses to choose between them: the rename is refused the same way (17 Dec 2026). Archived rows are not counted - a
        // person archived and re-added is the same person to the merchant, and the shared box names the pairs it finds anyway.
        if (dao.allParties().any { it.id != partyId && it.archivedAt == null && app.qayyid.domain.PersonSearch.sameName(it.name, clean) }) {
            return@tx err(LedgerError.PartyNameDuplicate)
        }
        val cleanPhone = phone?.trim()?.ifEmpty { null }
        dao.renameParty(partyId, clean, cleanPhone)
        audit("party.edit", "party", partyId, json("name" to o.name, "phone" to o.phone), json("name" to clean, "phone" to cleanPhone), reason)
        Result.Ok(Unit)
    }

    /**
     * Delete a customer: archived, never removed from the database, so his entries, allocations and every historical
     * report keep him and nothing is rewritten. He leaves the customer and supplier lists and the collection list.
     * Refused while any currency still shows a balance, because deleting a debtor would hide money the books still
     * say he owes; deleting twice is a no-op rather than an error.
     */
    fun deleteParty(partyId: String, reason: String? = null): Result<Unit> = tx {
        val o = dao.party(partyId) ?: return@tx err(LedgerError.UnknownParty)
        if (o.archivedAt != null) return@tx Result.Ok(Unit)
        // Zero on every surface the app reads, not the net. Every list, the «ديون» total, the credit line, the customer count and the
        // wallet are built from the open amounts and the credit SEPARATELY, and balance = open - credit: a party whose open debt equals
        // his unapplied credit nets to zero while both figures are still real on every screen. Archiving on the net alone took both off
        // the screens and left the rows in the book, so the merchant lost sight of a real exposure (Fateh, 14 Dec 2026).
        for (side in Side.values()) for (c in dao.allCurrencies()) {
            if (hasVisibleMoney(partyId, side, c.code)) return@tx err(LedgerError.PartyHasBalance)
        }
        val at = clock()
        dao.archiveParty(partyId, at)
        audit("party.delete", "party", partyId, json("archived_at" to o.archivedAt?.toString()), json("archived_at" to at.toString()), reason)
        Result.Ok(Unit)
    }

    /**
     * Brings one archived party back to the lists, with the audit row the delete left behind: the archive is not a
     * one-way door, and until now the only way back was an import that happened to carry the party. Restoring an
     * active party is a no-op rather than an error, the same rule [deleteParty] keeps.
     */
    fun restoreParty(partyId: String, reason: String? = null): Result<Unit> = tx {
        val o = dao.party(partyId) ?: return@tx err(LedgerError.UnknownParty)
        if (o.archivedAt == null) return@tx Result.Ok(Unit)
        dao.unarchiveParty(partyId)
        audit("party.restore", "party", partyId, json("archived_at" to o.archivedAt.toString()), json("archived_at" to null), reason)
        Result.Ok(Unit)
    }

    // ---- ledger use cases ----
    private fun checkAmount(a: Minor): LedgerError? = when {
        a.units <= 0 -> LedgerError.AmountNotPositive
        a.units > Ledger.MAX_UNITS -> LedgerError.AmountTooLarge
        else -> null
    }

    private fun checkAccount(partyId: String, side: Side, currency: String): LedgerError? {
        val p = dao.party(partyId) ?: return LedgerError.UnknownEntry
        val roleOk = if (side == Side.RECEIVABLE) p.isCustomer else p.isSupplier
        if (!roleOk) return LedgerError.AllocationMismatch
        val c = dao.currency(currency)
        if (c == null || !c.enabled) return LedgerError.CurrencyDisabled
        return null
    }

    /**
     * Gives the party the role the chosen side needs, in the caller's own transaction, and audits it.
     *
     * The entry trigger refuses a row whose party lacks the matching role (QayyidDatabase entry_shape). The picker used to
     * answer that refusal by writing the row on the party's other side, so «عليك دين» for a customer became another debt he
     * owed the shop: his balance grew instead of falling and every surface read «لك دين» (Hameed's report, 12 Dec 2026). The
     * side is the merchant's choice, so the role follows it. Returns the error that stops the write, or null when the role
     * was already there or has just been granted.
     */
    private fun grantRoleInTx(partyId: String, side: Side): LedgerError? {
        val p = dao.party(partyId) ?: return LedgerError.UnknownParty
        val has = if (side == Side.RECEIVABLE) p.isCustomer else p.isSupplier
        if (has) return null
        if (side == Side.RECEIVABLE) dao.grantCustomerRole(partyId) else dao.grantSupplierRole(partyId)
        val role = if (side == Side.RECEIVABLE) "customer" else "supplier"
        audit("party.role", "party", partyId, json("roles" to rolesOf(p)), json("roles" to role + (if (p.isCustomer || p.isSupplier) "+" else "") + " granted"))
        return null
    }

    private fun rolesOf(p: PartyEntity): String = listOfNotNull(if (p.isCustomer) "customer" else null, if (p.isSupplier) "supplier" else null).joinToString("+")

    private fun checkCorrection(id: String?, partyId: String, side: Side, currency: String): LedgerError? {
        if (id == null) return null
        val o = dao.entry(id) ?: return LedgerError.InvalidCorrection
        if (o.type == EntryType.REVERSAL.name || o.partyId != partyId || o.side != side.name || o.currency != currency) return LedgerError.InvalidCorrection
        return null
    }

    private fun insertEntry(type: EntryType, partyId: String, side: Side, currency: String, amount: Minor, effect: Long,
                            date: String, due: String?, text: String?, reverses: String?, correctionOf: String?,
                            purpose: String = LedgerEntryEntity.PURPOSE_NONE): LedgerEntryEntity {
        val kind = when (type) { EntryType.DEBT -> "D"; EntryType.PAYMENT -> "P"; EntryType.REVERSAL -> "R" }
        val e = LedgerEntryEntity(newId(), reference(kind), type.name, partyId, side.name, currency, amount.units, effect,
            date, due, text, clock(), reverses, correctionOf, actor, purpose)
        dao.insertEntry(e)
        // The currency rides along so the edit log can print the amount at that currency's own decimals: the stored integer
        // alone does not say whether its last digits are hundredths, thousandths or nothing.
        audit("entry.create", "ledger_entry", e.id, null, json("reference" to e.reference, "type" to e.type, "amount" to e.amountMinor.toString(), "currency" to e.currency))
        return e
    }

    fun recordDebt(partyId: String, side: Side, currency: String, amount: Minor, date: String,
                   due: String? = null, description: String? = null, correctionOf: String? = null,
                   collectWallet: Boolean = false, useCurrency: Boolean = false,
                   grantMissingRole: Boolean = false): Result<LedgerEntryEntity> = tx {
        checkAmount(amount)?.let { return@tx err(it) }
        if (!IsoDate.isValid(date) || (due != null && !IsoDate.isValid(due))) return@tx err(LedgerError.InvalidDate)
        // No movement is dated after today: the owner's decision (14 Dec 2026). A future row would reduce the open debt now and fall in no cash
        // period until its date arrives, which is a figure the merchant cannot reconcile against anything he can see.
        if (date > todayIso()) return@tx err(LedgerError.FutureDate)
        // A due date cannot fall before the debt was written: a mistyped year would make the debt late the instant it is saved.
        // The rule itself is domain EntryDates, because the date edit and the restore reach the same rule and each used to be on its own.
        if (!app.qayyid.domain.EntryDates.dueIsAllowed(date, due)) return@tx err(LedgerError.InvalidDate)
        // Adding the currency is part of this transaction: if the debt is refused or fails, the currency is not left active.
        if (useCurrency) useCurrencyInTx(currency)
        if (grantMissingRole) grantRoleInTx(partyId, side)?.let { return@tx err(it) }
        checkAccount(partyId, side, currency)?.let { return@tx err(it) }
        checkCorrection(correctionOf, partyId, side, currency)?.let { return@tx err(it) }
        val e = insertEntry(EntryType.DEBT, partyId, side, currency, amount, amount.units, date, due, description, null, correctionOf)
        // The wallet covers the debt in the same transaction, so a debt is never saved without the cover it was meant to get.
        // An error here means there was nothing to place, which is the normal case: it must not undo the debt.
        if (collectWallet) collectInTx(partyId, side, currency, null)
        Result.Ok(e)
    }

    fun recordPayment(partyId: String, side: Side, currency: String, amount: Minor, date: String,
                      allocs: Map<String, Minor> = emptyMap(), description: String? = null,
                      correctionOf: String? = null, purpose: String = LedgerEntryEntity.PURPOSE_NONE,
                      useCurrency: Boolean = false, grantMissingRole: Boolean = false): Result<LedgerEntryEntity> = tx {
        checkAmount(amount)?.let { return@tx err(it) }
        if (!IsoDate.isValid(date)) return@tx err(LedgerError.InvalidDate)
        // Same rule as recordDebt: nothing is dated after today (owner, 14 Dec 2026).
        if (date > todayIso()) return@tx err(LedgerError.FutureDate)
        // Adding the currency is part of this transaction: if the payment is refused or fails, the currency is not left active.
        if (useCurrency) useCurrencyInTx(currency)
        if (grantMissingRole) grantRoleInTx(partyId, side)?.let { return@tx err(it) }
        checkAccount(partyId, side, currency)?.let { return@tx err(it) }
        checkCorrection(correctionOf, partyId, side, currency)?.let { return@tx err(it) }
        // Each amount is checked (and capped) before they are added, so the sum cannot overflow.
        for ((_, a) in allocs) checkAmount(a)?.let { return@tx err(it) }
        if (allocs.values.sumOf { it.units } > amount.units) return@tx err(LedgerError.AllocationExceedsPayment)
        for ((debtId, a) in allocs) {
            checkAllocatable(debtId, partyId, side, currency, a)?.let { return@tx err(it) }
        }
        val e = insertEntry(EntryType.PAYMENT, partyId, side, currency, amount, -amount.units, date, null, description, null, correctionOf, purpose)
        for ((debtId, a) in allocs) insertAllocation(e.id, debtId, a)
        Result.Ok(e)
    }

    // ---- shared boxes: where each row came from, the day a device exports, and what one file does on arrival.
    // The file format and every conflict rule live in domain SharedBox; this side only reads rows, writes rows and
    // counts what it did. Nothing here decides a balance: the ledger tables change only where a file brings a row this
    // book does not have, or a change to one of the three fields the ledger lets a merchant edit.

    /** What one import did, so the screen can say it in a line and the merchant can see that nothing went missing. */
    class ImportCounts(
        val entriesAdded: Int, val entriesUpdated: Int, val entriesAlreadyThere: Int, val entriesKeptLocal: Int,
        val entriesRejectedFuture: Int, val partiesAdded: Int, val partiesUpdated: Int, val partiesRejectedFuture: Int,
        val placementsAdded: Int, val placementsVoided: Int, val placementsAlreadyThere: Int, val placementsKeptLocal: Int,
        /**
         * Cancellations in the file for an entry this book had already cancelled with its own row. The same fact
         * recorded on two phones, so nothing was applied and nothing was refused: the local row stays as it is.
         */
        val reversalsAlreadyThere: Int = 0,
        /** Rows left out because the row they depend on will not be in this book: named on the screen, never silently dropped. */
        val entriesSkippedDependent: Int = 0,
        /** Placements left out because their payment or debt will not be here, or is already cancelled here. */
        val placementsSkipped: Int = 0,
        /**
         * Rows refused because their own dates do not hold (an unparseable date, or a due date before the entry's). Counted apart from
         * [entriesRejectedFuture], which the screen explains as this phone's clock: a merchant told his row was dated ahead of the phone
         * when the row's date was simply broken would go looking at the wrong phone.
         */
        val entriesRejectedBadDate: Int = 0,
    ) {
        /** Nothing in the file was applied: the merchant needs to know that, not a screen that looks quiet. */
        val nothingApplied: Boolean get() = entriesAdded == 0 && entriesUpdated == 0 && partiesAdded == 0 &&
            partiesUpdated == 0 && placementsAdded == 0 && placementsVoided == 0
    }

    enum class Refusal {
        /** The file's copy of an entry this book already has disagrees on a field the ledger will not change. */
        LOCKED_ENTRY,
        /** The database itself refused a row (a trigger): the whole file was rolled back. */
        LEDGER,
        /** Something other than the database failed while importing (a bug, not a refusal): the file was rolled back. */
        UNEXPECTED,
        /**
         * A placement in the file would leave a payment or a debt holding more money than the row itself, next to the
         * placements this phone already has. Its own value so the merchant is told the situation and the way out.
         */
        PLACEMENT_CONFLICT,
        /** The file archives a customer or supplier who still has a balance on this phone, which the ledger's own delete refuses. Nothing was applied. */
        PARTY_HAS_BALANCE,
        /**
         * A cancellation in the file of a row that still carries a live placement on this phone. The sender cannot see that
         * placement, so the file is right and this phone is the one that has to act: void the placement here, then send the
         * same file again. Named, because the merchant can do exactly that.
         */
        REVERSAL_NEEDS_VOID,
    }


    /**
     * The result of one import: either what landed, or why nothing did. [refusedEntryId] names the row when the file
     * carried one this book cannot take, so the merchant can be told which entry rather than "something went wrong".
     */
    /** One entry where this phone's own copy won over the file's: enough for the merchant to find it. */
    class KeptRow(val date: String, val partyName: String, val currency: String, val amountMinor: Long)

    class ImportOutcome(
        val counts: ImportCounts? = null,
        val readError: app.qayyid.domain.SharedBox.ReadError? = null,
        val refusal: Refusal? = null,
        val refusedEntryId: String? = null,
        /** The label of the named entry, when the merchant can act on that row (a live placement on it). */
        val refusedEntryRef: String? = null,
        /** Names of customers or suppliers who were archived here, were touched by this file, and ended with a non-zero balance: they came back active. */
        val reactivated: List<String> = emptyList(),
        /** Names of parties this file brought back active after they had been archived on this phone. */
        val cameBack: List<String> = emptyList(),
        /** Names of parties that arrived archived in the file while this phone holds a non-zero balance on them: kept active. */
        val keptActive: List<String> = emptyList(),
        /** The entries counted in [ImportCounts.entriesKeptLocal], one row each, in file order. */
        val keptLocalRows: List<KeptRow> = emptyList(),
        /** Rows whose label this book already held for another entry, written here as "old -> new" so the import can name them. */
        val renumbered: List<String> = emptyList(),
    ) {
        val ok: Boolean get() = counts != null
    }

    fun ensureBox(boxId: String, name: String, createdHere: Boolean = false) {
        // An existing row keeps its own answer: leaving and rejoining a box this book created must not turn a known history into an
        // unknown one, which is what a plain REPLACE with the default would do.
        val known = dao.box(boxId)?.createdHere ?: createdHere
        dao.insertBox(BoxEntity(boxId, name, clock(), known))
    }

    /** True when this book made the box rather than joining one by code. */
    fun boxCreatedHere(boxId: String): Boolean = dao.box(boxId)?.createdHere == true
    fun boxes(): List<BoxEntity> = dao.boxes()

    /** The days this book already handed to [boxId]. In the book, so a restore or a second phone keeps them. */
    fun boxSentDays(boxId: String): Set<String> = dao.boxSentDays(boxId).toSet()

    /** Records a day as handed off. Idempotent: the primary key makes a repeat write nothing. */
    fun markBoxDaySent(boxId: String, day: String) { dao.insertBoxSentDay(BoxSentDayEntity(boxId, day)) }

    /** Writes a restored day. Same door as [markBoxDaySent]: one row per box and day, never two. */
    fun restoreBoxSentDay(boxId: String, day: String) = dao.insertBoxSentDay(BoxSentDayEntity(boxId, day))
    fun box(boxId: String): BoxEntity? = dao.box(boxId)
    fun deleteBox(boxId: String) = dao.deleteBox(boxId)

    /**
     * When this book last changed a row: when it was written, when the box last saw it change, or the newest thing the
     * audit trail records for it. The audit trail is why no write path has to report itself: an edit to a description or
     * a date is in there already, and a row this book created before it had a box is dated from its creation.
     */
    private fun entryLastModified(e: LedgerEntryEntity, meta: SharedOpEntity?): Long =
        maxOf(e.createdAt, meta?.updatedAt ?: 0L, dao.lastEntryEditAt(e.id) ?: 0L)

    private fun partyLastModified(p: PartyEntity): Long =
        maxOf(p.createdAt, p.archivedAt ?: 0L, dao.lastPartyEditAt(p.id) ?: 0L)

    private fun opOf(e: LedgerEntryEntity, meta: SharedOpEntity?): app.qayyid.domain.SharedBox.Op =
        app.qayyid.domain.SharedBox.Op(
            id = e.id, type = e.type, partyId = e.partyId, side = e.side, currency = e.currency,
            amountMinor = e.amountMinor, effectMinor = e.effectMinor, entryDate = e.entryDate,
            reference = e.reference, dueDate = e.dueDate, description = e.description,
            reversesEntryId = e.reversesEntryId, correctionOfId = e.correctionOfId, actor = e.actor,
            purpose = e.purpose, createdAt = e.createdAt,
            updatedAt = entryLastModified(e, meta), deviceId = meta?.deviceId ?: "",
        )

    private fun partyOf(p: PartyEntity, deviceId: String = ""): app.qayyid.domain.SharedBox.Party =
        app.qayyid.domain.SharedBox.Party(p.id, p.name, p.phone, p.isCustomer, p.isSupplier, p.archivedAt,
            p.createdAt, partyLastModified(p), deviceId)

    private fun allocOf(a: AllocationEntity): app.qayyid.domain.SharedBox.Allocation =
        app.qayyid.domain.SharedBox.Allocation(a.id, a.paymentEntryId, a.debtEntryId, a.amountMinor, a.createdAt,
            a.voidedAt, a.origin)

    /**
     * The file one member sends: everything this book changed between [fromMillis] and [toMillis], with the customers
     * and the placements it needs to make sense on a phone that has never seen them.
     *
     * The two dependencies are why this is not just a query. A reversal exported without the row it reverses is refused
     * on arrival, and a payment exported without its placements leaves the two phones disagreeing about how much of a
     * debt is still open. So the window is a seed, and the rows those rows depend on travel with them.
     */
    /** A stamp one export would write, and the row it would replace: nothing is written until the file has actually left. */
    class PendingStamp(val row: SharedOpEntity, val before: SharedOpEntity?)

    /** The file, and the stamps it earns. The file is built without touching the book. */
    class BuiltFile(val text: String, val stamps: List<PendingStamp>)

    fun exportBox(boxId: String, deviceId: String, deviceName: String, exportedAt: Long,
                  fromDate: String, toDate: String, fromMillis: Long, toMillis: Long): String =
        buildBoxFile(boxId, deviceId, deviceName, exportedAt, fromDate, toDate, fromMillis, toMillis).let { built ->
            applyStamps(built.stamps)
            built.text
        }

    /**
     * Writes the stamps a built file earned. Called only once the file has actually left the phone: a stamp says "this row has
     * gone out", the next day window starts after it, and a row stamped by a file nobody sent would never be offered again.
     */
    fun applyStamps(stamps: List<PendingStamp>) {
        val written = ArrayList<PendingStamp>()
        try {
            for (s in stamps) {
                // Idempotent per entry, and a late handoff of an older export never replaces a newer stamp.
                val here = dao.sharedOp(s.row.entryId)
                if (here != null && here.updatedAt >= s.row.updatedAt) continue
                dao.insertSharedOp(s.row); written += s
            }
        } catch (e: Throwable) {
            for (s in written.asReversed()) {
                dao.deleteSharedOp(s.row.entryId)
                s.before?.let { dao.insertSharedOp(it) }
            }
            throw e
        }
    }

    /**
     * The encoding step of an export, as a value rather than a direct call. The internal build takes it, so a test can make
     * encoding throw and prove that an export which fails leaves no stamp behind. Nothing in the app passes one.
     */
    internal fun interface BoxEncoder {
        fun encode(ops: List<app.qayyid.domain.SharedBox.Op>, parties: List<app.qayyid.domain.SharedBox.Party>,
                   allocations: List<app.qayyid.domain.SharedBox.Allocation>): String
    }

    /** The file for one window, built without writing anything: the caller decides when its stamps land. */
    fun buildBoxFile(boxId: String, deviceId: String, deviceName: String, exportedAt: Long,
                  fromDate: String, toDate: String, fromMillis: Long, toMillis: Long): BuiltFile =
        buildBoxFileFor(boxId, deviceId, deviceName, exportedAt, fromDate, toDate, fromMillis, toMillis)

    /**
     * The same build, with the encoding step as a parameter. It is internal because the only caller that should ever pass
     * its own is a test: a failed export has to leave the book exactly as it was, and this seam is what proves it does.
     * The default is the real encoder, so every caller keeps the one behaviour.
     */
    internal fun buildBoxFileFor(boxId: String, deviceId: String, deviceName: String, exportedAt: Long,
                  fromDate: String, toDate: String, fromMillis: Long, toMillis: Long,
                  encode: BoxEncoder = BoxEncoder { ops, parties, allocations ->
                      app.qayyid.domain.SharedBox.encode(boxId, deviceId, deviceName, exportedAt, fromDate, toDate,
                          ops, parties, allocations)
                  }): BuiltFile {
        val ops = ArrayList<app.qayyid.domain.SharedBox.Op>()
        val allocations = ArrayList<app.qayyid.domain.SharedBox.Allocation>()
        val partyIds = LinkedHashSet<String>()
        val stamps = ArrayList<PendingStamp>()
        db.runInTransaction {
            val entries = dao.allEntries().associateBy { it.id }
            val allAllocs = dao.allAllocations()
            val chosen = LinkedHashSet<String>()
            for (e in entries.values) if (entryLastModified(e, dao.sharedOp(e.id)) in fromMillis..toMillis) chosen += e.id
            // A placement (a wallet collect, a hand placement, a void) is a change to the book that writes no entry. A day
            // whose only change is one still has to travel, so the payment and the debt it touches come with it, and the
            // allocation pass below carries the placement rows themselves, voids included.
            for (a in allAllocs) if (a.createdAt in fromMillis..toMillis || (a.voidedAt != null && a.voidedAt in fromMillis..toMillis)) {
                if (entries.containsKey(a.paymentEntryId)) chosen += a.paymentEntryId
                if (entries.containsKey(a.debtEntryId)) chosen += a.debtEntryId
            }
            var grew = true
            while (grew) {
                grew = false
                for (id in chosen.toList()) {
                    val e = entries[id] ?: continue
                    for (dep in listOfNotNull(e.reversesEntryId, e.correctionOfId)) {
                        if (entries.containsKey(dep) && chosen.add(dep)) grew = true
                    }
                }
                for (a in allAllocs) if (a.paymentEntryId in chosen || a.debtEntryId in chosen) {
                    for (dep in listOf(a.paymentEntryId, a.debtEntryId)) {
                        if (entries.containsKey(dep) && chosen.add(dep)) grew = true
                    }
                }
            }
            for (id in chosen) {
                val e = entries[id] ?: continue
                val meta = dao.sharedOp(id)
                val at = entryLastModified(e, meta)
                // Stamp on the way out the first time, and keep the stamp current when the audit trail shows a newer
                // change. A row restored from a backup has no stamp, so it is dated from its own creation, not from now:
                // an old row must not win a conflict just because it happened to be exported today.
                val stamp = if (meta == null) SharedOpEntity(id, boxId, deviceId, deviceName, e.createdAt, at, e.actor)
                            else if (meta.updatedAt != at) SharedOpEntity(id, boxId, meta.deviceId, meta.deviceName, meta.createdAt, at, meta.actor)
                            else null
                if (stamp != null) stamps += PendingStamp(stamp, meta)
                ops += opOf(e, stamp ?: meta)
                partyIds += e.partyId
            }
            for (a in allAllocs) if (a.paymentEntryId in chosen || a.debtEntryId in chosen) allocations += allocOf(a)
        }
        // A customer who was only renamed or archived in the window has no chosen operation pointing at him, and still has
        // to travel: his own last change (partyLastModified) is what selects him.
        for (p in dao.allParties()) if (partyLastModified(p) in fromMillis..toMillis) partyIds += p.id
        val parties = partyIds.mapNotNull { dao.party(it) }.map { partyOf(it) }
        return BuiltFile(encode.encode(ops, parties, allocations), stamps)
    }

    /**
     * The fields the ledger will not change after a row is written (the entry_locked trigger is the backstop).
     *
     * The reference is deliberately not one of them: an import gives an incoming row a new label when this book already holds
     * that one for another entry (see importBox), so the two books can hold different labels for the same row, and refusing the
     * whole file over that would lose money to a label. The local label stays as this book wrote it; nothing here renames a row.
     */
    private fun lockedFieldsDiffer(local: LedgerEntryEntity, inc: app.qayyid.domain.SharedBox.Op): Boolean =
        local.type != inc.type || local.partyId != inc.partyId ||
            local.side != inc.side || local.currency != inc.currency || local.amountMinor != inc.amountMinor ||
            local.effectMinor != inc.effectMinor || local.createdAt != inc.createdAt ||
            local.reversesEntryId != inc.reversesEntryId || local.correctionOfId != inc.correctionOfId ||
            local.actor != inc.actor || local.purpose != inc.purpose

    /**
     * True when the file's placements, added to the live ones this phone already has and with the ones it voids taken
     * away, would leave a payment or a debt holding more than the row's own amount. Read-only: nothing is written.
     *
     * The rows it does not know are skipped: a placement pointing at a row neither book has is refused by the ledger for
     * a different reason, and that stays the generic refusal rather than borrowing words that do not fit it.
     */
    private fun placementConflict(file: app.qayyid.domain.SharedBox.File, skipped: (app.qayyid.domain.SharedBox.Allocation) -> Boolean = { false }): Boolean {
        val allLocal = dao.allAllocations()
        val localById = allLocal.associateBy { it.id }
        val decisions = app.qayyid.domain.SharedBox.mergeAllocations(
            file.allocations.mapNotNull { localById[it.id] }.associate { it.id to allocOf(it) }, file.allocations,
        ).toMap()
        val byPayment = HashMap<String, Long>()
        val byDebt = HashMap<String, Long>()
        fun move(payment: String, debt: String, amount: Long) {
            byPayment[payment] = (byPayment[payment] ?: 0L) + amount
            byDebt[debt] = (byDebt[debt] ?: 0L) + amount
        }
        for (a in allLocal) if (a.voidedAt == null) move(a.paymentEntryId, a.debtEntryId, a.amountMinor)
        for (a in file.allocations) when (decisions[a.id]) {
            app.qayyid.domain.SharedBox.Decision.NEW -> if (a.voidedAt == null && !skipped(a)) move(a.paymentEntryId, a.debtEntryId, a.amountMinor)
            // UPDATE always means the file voids a live local placement: mergeAllocations answers LOCAL_WINS for any live
            // incoming row that differs, so an UPDATE never carries a new figure. The local amount is subtracted and
            // nothing is added, because the row stops counting. A void that is not counted here would leave money on a
            // payment that no longer has it, and could refuse a good file.
            app.qayyid.domain.SharedBox.Decision.UPDATE -> localById[a.id]?.let { if (it.voidedAt == null) move(it.paymentEntryId, it.debtEntryId, -it.amountMinor) }
            else -> {}
        }
        val fileOps = file.ops.associateBy { it.id }
        fun cap(id: String): Long? = dao.entry(id)?.amountMinor ?: fileOps[id]?.amountMinor
        for ((payment, sum) in byPayment) { val c = cap(payment) ?: continue; if (sum > c) return true }
        for ((debt, sum) in byDebt) { val c = cap(debt) ?: continue; if (sum > c) return true }
        return false
    }

    /**
     * Applies one file. Everything is read and checked first, then the whole apply runs in one transaction, so a file
     * either lands completely or not at all: the failure mode this whole format exists to prevent is a merchant's book
     * quietly holding half of somebody else's day.
     *
     * A file whose copy of an entry disagrees with this book on a field the ledger locks is refused whole rather than
     * half-applied, and names the entry. That should be impossible in normal use (the app cannot edit an amount), which
     * is exactly why it must never be resolved by guessing.
     */
    /**
     * The invariant behind every archive: no archived party holds a non-zero balance on any side or in any currency (the same
     * test [deleteParty] applies). A party that arrives archived and holds one, by a restore or an import, comes back active:
     * the money is never refused and the party is never kept hidden with a balance. Each one gets an audit row now, through the
     * normal chain, so the log and the row agree and the party's last change is newer than the archived copy on another phone.
     * [only] limits the check to those parties (an import looks only at the ones its file touched); null checks every party.
     * Returns the names, for the report. Accounts come from the entries, so a currency the app has since disabled is covered.
     */
    fun reactivateArchivedWithBalance(only: Collection<String>?, reason: String): List<String> =
        reactivateArchivedWithBalanceIds(only, reason).map { it.second }

    /** Same as [reactivateArchivedWithBalance], but each party comes back as its id and its name, so callers never match by name. */
    fun reactivateArchivedWithBalanceIds(only: Collection<String>?, reason: String): List<Pair<String, String>> {
        val brought = ArrayList<Pair<String, String>>()
        db.runInTransaction {
            val accounts = dao.accounts()
            for (p in dao.allParties()) {
                if (p.archivedAt == null) continue
                if (only != null && p.id !in only) continue
                if (accounts.none { it.partyId == p.id && hasVisibleMoney(p.id, Side.valueOf(it.side), it.currency) }) continue
                dao.unarchiveParty(p.id)
                audit("party.reactivate", "party", p.id, json("archived_at" to p.archivedAt.toString()), json("archived_at" to null), reason)
                brought += p.id to p.name
            }
        }
        return brought
    }

    /**
     * True when this account has anything a screen shows: a net balance, an open amount, or credit held.
     *
     * The net alone is not enough wherever the answer decides whether a party may leave the lists (deleteParty) or must come back to
     * them (reactivateArchivedWithBalance). balance = open - credit, so a party with 600 open and 600 of credit reads as zero there while
     * both figures are on the customer's card and in the «ديون» total; a decision made on the net hides them.
     */
    private fun hasVisibleMoney(partyId: String, side: Side, currency: String): Boolean {
        if (dao.balance(partyId, side.name, currency) != 0L) return true
        val st = walletOf(partyId, side, currency)
        return st.openDebts.sumOf { it.second } != 0L || st.total != 0L
    }

    fun importBox(text: String, expectedBox: String?, deviceId: String, deviceName: String,
                  importerNow: Long = clock()): ImportOutcome {
        val read = app.qayyid.domain.SharedBox.decode(text, expectedBox)
        if (!read.ok) return ImportOutcome(readError = read.error)
        val file = read.file!!

        val decisionOf = app.qayyid.domain.SharedBox.merge(
            file.ops.mapNotNull { o -> dao.entry(o.id)?.let { opOf(it, dao.sharedOp(o.id)) } }.associateBy { it.id },
            file.ops, importerNow,
        ).toMap()
        for (o in file.ops) {
            if (decisionOf[o.id] != app.qayyid.domain.SharedBox.Decision.UPDATE) continue
            val local = dao.entry(o.id) ?: continue
            if (lockedFieldsDiffer(local, o)) return ImportOutcome(refusal = Refusal.LOCKED_ENTRY, refusedEntryId = o.id)
        }

        // The ledger's own trigger refuses a placement that would put more money on a payment or a debt than the row
        // holds, and a rolled-back transaction cannot say which row it was. The same sum is worked out here, read-only,
        // on the state the file would leave behind, so the merchant hears what happened and what to do about it.
        // A row refused for its clock leaves nothing to attach its dependents to, and the ledger's triggers abort the insert of a
        // dependent whose parent is missing, which rolls back the WHOLE file and reads as the generic refusal for what is a clock
        // problem on one row. The dependents are skipped with their parent: a placement of a refused payment or debt
        // (alloc_rules), an entry of a refused customer or supplier (entry_shape, "party needs a matching role"), and a
        // reversal of a refused original (reversal_rules). The parent is already counted under the clock rejection, so the
        // clock message names it, a dependent is not counted a second time, and the rest of the file lands.
        // A skipped dependent is NOT acknowledged to the sender, because the format has no acknowledgement: it comes again only when
        // the sender exports the day it belongs to again. A skipped placement travels with its parent whenever that is re-sent; a
        // skipped entry or reversal does not travel with its parent, so it reaches this phone only if its own day is sent again.
        val rejectedParties = app.qayyid.domain.SharedBox.mergeParties(
            file.parties.mapNotNull { dao.party(it.id) }.associate { it.id to partyOf(it) }, file.parties, importerNow)
            .filter { (id, d) -> d == app.qayyid.domain.SharedBox.Decision.REJECTED_FUTURE && dao.party(id) == null }.map { it.first }.toSet()
        // A currency this phone has not enabled is NOT skipped here: that whole-file refusal is a decision of its own, guarded by
        // ImportRefusalReportTest.anEntryInACurrencyThisBookDoesNotHaveIsRefusedWhole, and changing it needs the owner's word.
        val rejectedRows = LinkedHashSet<String>()
        for (o in file.ops) if (dao.entry(o.id) == null &&
            decisionOf[o.id] == app.qayyid.domain.SharedBox.Decision.REJECTED_FUTURE) rejectedRows += o.id

        // The projected book: what this import will actually leave behind, judged before a single row is written, the way
        // placementConflict already works. A dependent is left out when the rows it needs will not be here - absent, refused for
        // its clock, refused for a party whose role does not fit, or already cancelled - because the ledger's triggers refuse it
        // and roll back the WHOLE file, which reads to the merchant as the generic refusal for one row's problem. Skips are
        // propagated to a fixpoint, so a skipped party takes its entries with it and anything depending on those entries after it.
        // A row that is left out gets no shared_op stamp, so it is still new to this book: when the missing day arrives, sending
        // the later day again applies it.
        val localEntriesById = dao.allEntries().associateBy { it.id }
        val partiesHere = HashMap<String, BooleanArray>()          // [is customer, is supplier]
        for (p in dao.allParties()) partiesHere[p.id] = booleanArrayOf(p.isCustomer, p.isSupplier)
        for (p in file.parties) if (p.id !in rejectedParties && p.id !in partiesHere) partiesHere[p.id] = booleanArrayOf(p.isCustomer, p.isSupplier)
        val landing = HashSet<String>(localEntriesById.keys)
        val cancelled = HashSet<String>()
        for (e in localEntriesById.values) e.reversesEntryId?.let { cancelled += it }
        val typeOf = HashMap<String, String>()
        for (e in localEntriesById.values) typeOf[e.id] = e.type
        for (o in file.ops) typeOf[o.id] = o.type
        var grew = true
        while (grew) {
            grew = false
            for (o in file.ops) {
                if (o.id in landing || decisionOf[o.id] == app.qayyid.domain.SharedBox.Decision.REJECTED_FUTURE) continue
                val fits = if (o.type == "REVERSAL") {
                    // A reversal needs its original here, not already cancelled, and never another reversal as its target.
                    val t = o.reversesEntryId
                    // A cancellation this book already holds is let through: the reversal loop counts it and keeps the local
                    // row, which is a different fact from a dependent that cannot land.
                    t != null && t in landing && typeOf[t] != "REVERSAL" && (t !in cancelled || dao.reversalIdOf(t) != null)
                } else {
                    // An entry needs a customer for a receivable or a supplier for a payable: entry_shape's own rule.
                    val roles = partiesHere[o.partyId]
                    roles != null && (if (o.side == "RECEIVABLE") roles[0] else roles[1])
                }
                if (fits) {
                    landing += o.id
                    if (o.type == "REVERSAL") o.reversesEntryId?.let { cancelled += it }
                    grew = true
                }
            }
        }
        val dependentSkipped = LinkedHashSet<String>()
        for (o in file.ops) if (dao.entry(o.id) == null && o.id !in landing) dependentSkipped += o.id
        fun deadRow(id: String) = id !in landing || id in cancelled
        fun orphaned(a: app.qayyid.domain.SharedBox.Allocation) =
            a.paymentEntryId in rejectedRows || a.debtEntryId in rejectedRows || deadRow(a.paymentEntryId) || deadRow(a.debtEntryId)
        // A cancellation whose target still carries a live placement on THIS phone: the sender cannot see that placement, so its
        // own reverse() passed, and reversal_rules would refuse the row and roll back the whole file with the generic sentence.
        // This one the merchant can act on, so it is named with its step instead of being skipped.
        val voidedInFile = file.allocations.filter { it.voidedAt != null }.map { it.id }.toSet()
        for (o in file.ops) if (o.type == "REVERSAL" && dao.entry(o.id) == null && o.id in landing) {
            val target = o.reversesEntryId ?: continue
            if (dao.liveAllocationsOn(target).any { it.id !in voidedInFile })
                return ImportOutcome(refusal = Refusal.REVERSAL_NEEDS_VOID, refusedEntryId = target,
                    refusedEntryRef = dao.entry(target)?.reference)
        }
        if (placementConflict(file, ::orphaned)) return ImportOutcome(refusal = Refusal.PLACEMENT_CONFLICT)

        // The rows refused for their clock never reach the write loops now (they are left out with their dependents), so they are
        // counted where they are named.
        var aE = 0; var uE = 0; var sE = 0; var kE = 0; var rE = rejectedRows.size; var alreadyR = 0
        // Of the refused rows, the ones refused for their own dates. Counted here, where the refusal is taken, so the screen can name the
        // reason without guessing: a row can be both badly dated and dated ahead of this phone, and it was refused for its dates.
        var badDateRejected = 0
        val alreadyDetail = ArrayList<String>()
        // Rows whose dates cannot be used: applyEntry refuses them, and the audit line names them instead of dropping them quietly.
        val badDateRows = file.ops.filter { o ->
            !app.qayyid.domain.IsoDate.isValid(o.entryDate) ||
                (o.dueDate != null && !app.qayyid.domain.IsoDate.isValid(o.dueDate)) ||
                !app.qayyid.domain.EntryDates.dueIsAllowed(o.entryDate, o.dueDate)
        }.map { it.id }
        var aP = 0; var uP = 0; var rP = 0
        var aA = 0; var vA = 0; var sA = 0; var kA = 0; var skippedPlacements = 0
        val renumbered = ArrayList<String>()
        val boxId = file.header.boxId
        val archiving = ArrayList<String>()
        val reactivated = ArrayList<String>()
        val cameBack = ArrayList<String>()
        val keptActive = ArrayList<String>()
        val keptRows = ArrayList<KeptRow>()
        val cameBackFrom = LinkedHashMap<String, Long>()
        try {
            db.runInTransaction {
                // 1. the customers, so no operation can land pointing at somebody this phone has never heard of
                val localParties = file.parties.mapNotNull { dao.party(it.id) }.associateBy { it.id }
                for ((id, d) in app.qayyid.domain.SharedBox.mergeParties(localParties.mapValues { partyOf(it.value) }, file.parties, importerNow)) {
                    val inc = file.parties.first { it.id == id }
                    val row = PartyEntity(inc.id, inc.name, inc.phone, inc.isCustomer, inc.isSupplier, inc.archivedAt, inc.createdAt)
                    if (inc.archivedAt == null && localParties[id]?.archivedAt != null && d == app.qayyid.domain.SharedBox.Decision.UPDATE) {
                        cameBack += inc.name; cameBackFrom[id] = localParties[id]!!.archivedAt!!
                    }
                    if (inc.archivedAt != null && localParties[id]?.archivedAt == null &&
                        (d == app.qayyid.domain.SharedBox.Decision.UPDATE || d == app.qayyid.domain.SharedBox.Decision.NEW)) archiving += id
                    when (d) {
                        app.qayyid.domain.SharedBox.Decision.NEW -> { dao.upsertParty(row); aP++ }
                        app.qayyid.domain.SharedBox.Decision.UPDATE -> { dao.upsertParty(row); uP++ }
                        app.qayyid.domain.SharedBox.Decision.REJECTED_FUTURE -> rP++
                        else -> {}
                    }
                }

                // An update that takes a party from archived to active writes the same audit row a reactivation writes. An incoming
                // update leaves no row of its own, so without this the party's stamp would stay below the archive it replaced, and an
                // old archived day file imported again would archive it a second time and name it again.
                for ((id, was) in cameBackFrom) audit("party.reactivate", "party", id, json("archived_at" to was.toString()), json("archived_at" to null), "import: the file brought the party back active")

                // 1b. the labels. reference(kind) mints "D-000001" from this book's own counter, so two phones that each traded on
                // their own both minted D-000001, and the unique index on reference then aborted the WHOLE file on the first insert:
                // the money never landed and no re-send could fix it. The label is a name for the merchant, not the row's identity
                // (the id is), so no money is refused over a label. Two steps: step the counter past every number the file carries,
                // so this book never mints one of them again; then give an incoming row whose label this book already holds for a
                // different entry this book's next free number, and say so on the screen.
                val takenRefs = LinkedHashSet<String>()
                val localEntries = dao.allEntries()
                for (e in localEntries) takenRefs += e.reference
                // The counter can sit below a label this book already holds - a row that arrived from another phone, or a book
                // restored from a backup - so it is stepped past the labels this book carries as well as past the file's own
                // numbers. Without that, a minted label could be one this book already uses, and the whole file would still end
                // in the generic refusal.
                val numbered = ArrayList<Pair<String, String>>()
                for (e in localEntries) numbered += e.type to e.reference
                for (o in file.ops) numbered += o.type to o.reference
                for ((type, ref) in numbered) {
                    val kind = when (type) { "DEBT" -> "D"; "PAYMENT" -> "P"; "REVERSAL" -> "R"; else -> null } ?: continue
                    val tail = ref.substringAfterLast('-', "")
                    val n = if (tail.isNotEmpty() && tail.all { it in '0'..'9' }) tail.toLongOrNull() else null
                    if (n != null) {
                        dao.ensureCounter(kind)
                        if (dao.counter(kind) <= n) dao.setCounter(kind, n + 1)
                    }
                }
                val refOf = HashMap<String, String>()
                for (o in file.ops) {
                    if (decisionOf[o.id] != app.qayyid.domain.SharedBox.Decision.NEW) continue
                    if (takenRefs.add(o.reference)) continue
                    val kind = when (o.type) { "DEBT" -> "D"; "PAYMENT" -> "P"; "REVERSAL" -> "R"; else -> null } ?: continue
                    // Never a label this book already holds, whatever the counter says: the taken set is the last word.
                    var fresh = reference(kind)
                    while (!takenRefs.add(fresh)) fresh = reference(kind)
                    refOf[o.id] = fresh
                    renumbered += o.reference + " ← " + fresh
                }

                // 2. every operation that is not a reversal
                for (o in file.ops) {
                    if (o.type == "REVERSAL") continue
                    if (o.id in dependentSkipped) continue
                    when (applyEntry(boxId, o, decisionOf[o.id]!!, file.header.deviceName, refOf[o.id] ?: o.reference)) {
                        app.qayyid.domain.SharedBox.Decision.NEW -> aE++
                        app.qayyid.domain.SharedBox.Decision.UPDATE -> uE++
                        app.qayyid.domain.SharedBox.Decision.SAME -> sE++
                        app.qayyid.domain.SharedBox.Decision.LOCAL_WINS -> {
                            kE++
                            keptRows += KeptRow(o.entryDate, dao.party(o.partyId)?.name ?: file.parties.firstOrNull { it.id == o.partyId }?.name.orEmpty(), o.currency, o.amountMinor)
                        }
                        app.qayyid.domain.SharedBox.Decision.REJECTED_BAD_DATE -> { rE++; badDateRejected++ }
                        else -> rE++
                    }
                }

                // 3. the placements. A void has to land before the reversal of the row it sat on: the ledger refuses to
                //    reverse a payment or a debt while one of its placements is still live.
                val localAllocs = file.allocations.mapNotNull { dao.allocation(it.id) }.associateBy { it.id }
                val allocDecisions = app.qayyid.domain.SharedBox.mergeAllocations(
                    localAllocs.mapValues { allocOf(it.value) }, file.allocations).toMap()
                for (a in file.allocations) when (allocDecisions[a.id]!!) {
                    app.qayyid.domain.SharedBox.Decision.NEW -> if (!orphaned(a)) {
                        dao.insertAllocation(AllocationEntity(a.id, a.paymentEntryId, a.debtEntryId, a.amountMinor,
                            a.createdAt, a.voidedAt, a.origin))
                        aA++
                    } else {
                        skippedPlacements++
                    }
                    app.qayyid.domain.SharedBox.Decision.UPDATE -> { dao.voidAllocation(a.id, a.voidedAt ?: importerNow); vA++ }
                    app.qayyid.domain.SharedBox.Decision.SAME -> sA++
                    app.qayyid.domain.SharedBox.Decision.LOCAL_WINS -> kA++
                    else -> {}
                }

                // 4. the reversals, now that their targets and the voids on those targets are in place.
                //    A reversal is a fact about the entry it reverses, not a row of its own: two phones that cancelled
                //    the same entry recorded the same fact twice. Keying the merge on the row id made the second one
                //    look new, and the unique index on reverses_entry_id then refused the WHOLE file - every other row
                //    in it lost, and no resend could ever fix it. So the key here is the target: if this book already
                //    holds a cancellation of that entry, the incoming row is counted and the local row is kept.
                for (o in file.ops) {
                    if (o.type != "REVERSAL") continue
                    if (o.id in dependentSkipped) continue
                    val alreadyHere = o.reversesEntryId?.let { dao.reversalIdOf(it) }
                    if (alreadyHere != null && alreadyHere != o.id) {
                        alreadyR++
                        // which row, which entry it cancels, and the two dates, so a different date is visible in the log
                        alreadyDetail.add("entry=" + o.id + " reverses=" + o.reversesEntryId + " local=" + alreadyHere +
                            " local_date=" + (dao.entry(alreadyHere)?.entryDate ?: "") + " incoming_date=" + o.entryDate)
                        continue
                    }
                    when (applyEntry(boxId, o, decisionOf[o.id]!!, file.header.deviceName, refOf[o.id] ?: o.reference)) {
                        app.qayyid.domain.SharedBox.Decision.NEW -> aE++
                        app.qayyid.domain.SharedBox.Decision.UPDATE -> uE++
                        app.qayyid.domain.SharedBox.Decision.SAME -> sE++
                        app.qayyid.domain.SharedBox.Decision.LOCAL_WINS -> {
                            kE++
                            keptRows += KeptRow(o.entryDate, dao.party(o.partyId)?.name ?: file.parties.firstOrNull { it.id == o.partyId }?.name.orEmpty(), o.currency, o.amountMinor)
                        }
                        app.qayyid.domain.SharedBox.Decision.REJECTED_BAD_DATE -> { rE++; badDateRejected++ }
                        else -> rE++
                    }
                }

                // An archived customer or supplier that this file touched (its row, or any operation naming it) and that now holds
                // a non-zero balance on any side or in any currency comes back active. The test is the result, not the touch: a
                // file that settles the account, or one that only edits a description, leaves it archived. Only parties this
                // import touched are looked at. The party gets an audit row now, so its last change is newer than the archived
                // copy on the other phone and the active copy wins the next merge; without it the archive would come back and the
                // guard above would refuse the whole file.
                val touched = LinkedHashSet<String>().apply { file.parties.forEach { add(it.id) }; file.ops.forEach { add(it.partyId) } }
                // A party that arrives archived while this phone holds a non-zero balance on it is not a reason to refuse the file
                // (every other row in it would be lost): it is kept active, with the same audit row, and named apart from the others.
                val brought = reactivateArchivedWithBalanceIds(touched, "import: the party has a non-zero balance")
                // Told apart by id, never by name: two parties can share a name.
                val keptIds = LinkedHashSet<String>()
                for (id in archiving) if (dao.party(id)?.archivedAt == null) dao.party(id)?.let { keptIds += id; keptActive += it.name }
                reactivated += brought.filter { it.first !in keptIds }.map { it.second }

                // 5. one line in the edit log, so the book's own record says where the rows came from
                audit("box.import", "box", boxId, null,
                    json("device" to file.header.deviceId, "entries_added" to aE.toString(), "entries_updated" to uE.toString(),
                        "entries_kept" to (kE + sE).toString(), "entries_rejected" to rE.toString(),
                        "placements_added" to aA.toString(), "placements_voided" to vA.toString(),
                        "reversals_already_there" to alreadyR.toString(),
                        "reversals_already_there_detail" to alreadyDetail.joinToString("; "),
                        "rejected_bad_date" to badDateRows.joinToString(" ")))
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            // A cancelled import is not a refusal by anyone. The transaction has rolled back; the cancellation goes on up.
            throw e
        } catch (e: android.database.SQLException) {
            // The database itself refused a row (a trigger, a constraint, a full disk). The cause goes to the same sink as every
            // other write path, so the failure log tells a refusal from a full disk.
            reportRefusal(e)
            return ImportOutcome(refusal = Refusal.LEDGER)
        } catch (e: Exception) {
            // Not the database's doing: a bug. It rolled back all the same and the merchant reads the same safe sentence, but it is
            // its own outcome and its own log line, so it is never counted as a database refusal.
            reportRefusal(e)
            return ImportOutcome(refusal = Refusal.UNEXPECTED)
        }
        return ImportOutcome(counts = ImportCounts(aE, uE, sE, kE, rE, aP, uP, rP, aA, vA, sA, kA, alreadyR,
                entriesSkippedDependent = dependentSkipped.size - rejectedRows.size, placementsSkipped = skippedPlacements,
                entriesRejectedBadDate = badDateRejected),
            reactivated = reactivated.toList(), cameBack = cameBack.toList(), keptActive = keptActive.toList(),
            keptLocalRows = keptRows.toList(), renumbered = renumbered.toList())
    }

    /** One operation of a file: added, changed in its editable fields, or left alone. Returns what was done with it. */
    private fun applyEntry(boxId: String, o: app.qayyid.domain.SharedBox.Op,
                           decision: app.qayyid.domain.SharedBox.Decision,
                           senderDeviceName: String,
                           ref: String = o.reference): app.qayyid.domain.SharedBox.Decision {
        // The dates first, on both branches that write them. A row whose entry date or due date does not parse, or whose due date falls
        // before its own date, is not applied: it would count in the balance and fall out of every date-filtered period, which is money
        // the merchant can see in a total and cannot find in a statement. The rule is the book's own (domain EntryDates), the same one
        // recordDebt, editEntryDate and the restore apply, and the row is named in the import's audit line rather than dropped quietly.
        if (decision == app.qayyid.domain.SharedBox.Decision.NEW || decision == app.qayyid.domain.SharedBox.Decision.UPDATE) {
            val datesUsable = app.qayyid.domain.IsoDate.isValid(o.entryDate) &&
                (o.dueDate == null || app.qayyid.domain.IsoDate.isValid(o.dueDate)) &&
                app.qayyid.domain.EntryDates.dueIsAllowed(o.entryDate, o.dueDate)
            if (!datesUsable) return app.qayyid.domain.SharedBox.Decision.REJECTED_BAD_DATE
        }
        when (decision) {
            app.qayyid.domain.SharedBox.Decision.NEW -> {
                dao.insertEntry(LedgerEntryEntity(o.id, ref, o.type, o.partyId, o.side, o.currency,
                    o.amountMinor, o.effectMinor, o.entryDate, o.dueDate, o.description, o.createdAt,
                    o.reversesEntryId, o.correctionOfId, o.actor, o.purpose))
                dao.insertSharedOp(SharedOpEntity(o.id, boxId, o.deviceId, senderDeviceName, o.createdAt, o.updatedAt, o.actor))
            }
            app.qayyid.domain.SharedBox.Decision.UPDATE -> {
                dao.updateEditable(o.id, o.description, o.dueDate, o.entryDate)
                dao.insertSharedOp(SharedOpEntity(o.id, boxId, o.deviceId, senderDeviceName, o.createdAt, o.updatedAt, o.actor))
            }
            app.qayyid.domain.SharedBox.Decision.SAME -> {
                // the row is already right; the stamp may still be missing (a book that had no box when it was written)
                if (dao.sharedOp(o.id) == null)
                    dao.insertSharedOp(SharedOpEntity(o.id, boxId, o.deviceId, senderDeviceName, o.createdAt, o.updatedAt, o.actor))
            }
            else -> {}
        }
        return decision
    }

    /**
     * A deposit into a customer's prepaid wallet. It is an ordinary unallocated RECEIVABLE payment marked
     * [LedgerEntryEntity.PURPOSE_WALLET_DEPOSIT]: under the ledger's own rule an automatic payment covers the account's
     * debts as they stand now (oldest first) and its unspent part is credit, which is exactly "purchases deduct from
     * the wallet" with no second bookkeeping to drift. Same checks and caps as any payment.
     */
    fun recordWalletDeposit(partyId: String, side: Side, currency: String, amount: Minor, date: String,
                            description: String? = null): Result<LedgerEntryEntity> =
        recordPayment(partyId, side, currency, amount, date, emptyMap(), description, null,
            LedgerEntryEntity.PURPOSE_WALLET_DEPOSIT)

    // ---- the wallet as a movement ---------------------------------------------------------------------------------
    // A customer's wallet is the unspent part of the payments he has made (domain Wallet). Spending it is not a new
    // payment: that money is already in the ledger, so writing a PAYMENT here would leave the deposit standing and
    // reduce the debt as well, and the same money would be counted twice. A movement is a placement row on the payment
    // that holds the credit, with its own origin and its own audit action, so it is never disguised as cash.

    /** The debts still open after the pool, with their ids, oldest first: the order wallet money is placed in. */
    private fun openDebtsInOrder(partyId: String, side: Side, currency: String): List<Pair<LedgerEntryEntity, Long>> {
        val debts = dao.activeEntries(partyId, side.name, currency, EntryType.DEBT.name)
        val payments = dao.activeEntries(partyId, side.name, currency, EntryType.PAYMENT.name)
        val allocs = dao.liveAllocationsForAccount(partyId, side.name, currency)
        val toDebt = HashMap<String, Long>(); val fromPayment = HashMap<String, Long>()
        for (a in allocs) {
            toDebt[a.debtEntryId] = (toDebt[a.debtEntryId] ?: 0L) + a.amountMinor
            fromPayment[a.paymentEntryId] = (fromPayment[a.paymentEntryId] ?: 0L) + a.amountMinor
        }
        var pool = 0L
        for (p in payments) if ((fromPayment[p.id] ?: 0L) == 0L) pool += p.amountMinor
        val out = ArrayList<Pair<LedgerEntryEntity, Long>>()
        for (d in debts.sortedWith(entryOrder)) {
            var left = d.amountMinor - (toDebt[d.id] ?: 0L)
            if (left < 0L) left = 0L
            if (pool > 0L) { val applied = minOf(pool, left); left -= applied; pool -= applied }
            if (left > 0L) out += d to left
        }
        return out
    }

    /**
     * The payments holding unspent MANUAL credit, oldest first, with the room each has left. The automatic pool is left
     * out on purpose and always: an automatic payment already covers the debts as they stand at read time (the pool is
     * spent oldest-first by the read rule), so its money is never available here, and placing it by hand would freeze a
     * spread that is meant to follow the debts and reopen debts it covers. Automatic credit and an open debt never exist
     * together, because the read rule spends the pool on open debts before anything is left over; so the credit that
     * can sit beside an open debt is exactly the manual credit, and the sum of these rooms equals the wallet's manual
     * credit.
     */
    private fun creditRoom(partyId: String, side: Side, currency: String): List<Pair<LedgerEntryEntity, Long>> {
        val payments = dao.activeEntries(partyId, side.name, currency, EntryType.PAYMENT.name)
        val fromPayment = HashMap<String, Long>()
        for (a in dao.liveAllocationsForAccount(partyId, side.name, currency))
            fromPayment[a.paymentEntryId] = (fromPayment[a.paymentEntryId] ?: 0L) + a.amountMinor
        return payments.sortedWith(entryOrder).mapNotNull { p ->
            val placed = fromPayment[p.id] ?: 0L
            if (placed == 0L) return@mapNotNull null
            val room = p.amountMinor - placed
            if (room > 0L) p to room else null
        }
    }

    /** What one placement did: how much it placed, and which debt each part of it settled. */
    private class Placement(val placed: Long, val settled: List<Pair<String, Long>>)

    /** Places up to [limit] of the credit in [payments] on [debts] (id and open amount), oldest first. */
    private fun placeCredit(payments: List<Pair<LedgerEntryEntity, Long>>,
                            debts: List<Pair<LedgerEntryEntity, Long>>, limit: Long): Placement {
        if (limit <= 0L) return Placement(0L, emptyList())
        var left = limit
        val settled = ArrayList<Pair<String, Long>>()
        val rooms = payments.map { it.first.id to it.second }.toMutableList()
        var pi = 0
        for ((debt, open) in debts) {
            var debtLeft = open
            while (debtLeft > 0L && left > 0L) {
                while (pi < rooms.size && rooms[pi].second <= 0L) pi++
                if (pi >= rooms.size) return Placement(limit - left, settled)
                val take = minOf(debtLeft, rooms[pi].second, left)
                insertAllocation(rooms[pi].first, debt.id, Minor(take), AllocationEntity.ORIGIN_WALLET)
                rooms[pi] = rooms[pi].first to (rooms[pi].second - take)
                debtLeft -= take; left -= take
                settled += debt.id to take
            }
        }
        return Placement(limit - left, settled)
    }

    /**
     * Takes money out of a customer's wallet and puts it on what he owes: oldest debt first, up to [amount] or the open
     * debt, whichever is smaller, and never more than he actually holds. Returns how much was placed, so the screen can
     * say it. Refused when he holds nothing.
     */
    fun collectFromWallet(partyId: String, side: Side, currency: String, amount: Minor? = null): Result<Long> =
        tx { collectInTx(partyId, side, currency, amount) }

    /** The body of [collectFromWallet], for a caller that is already inside a transaction. It writes nothing when it returns an error. */
    private fun collectInTx(partyId: String, side: Side, currency: String, amount: Minor?): Result<Long> {
        checkAccount(partyId, side, currency)?.let { return err(it) }
        val rooms = creditRoom(partyId, side, currency)
        val available = rooms.sumOf { it.second }
        val debts = openDebtsInOrder(partyId, side, currency)
        val wanted = minOf(amount?.units ?: Long.MAX_VALUE, available, debts.sumOf { it.second })
        if (wanted <= 0L) return err(LedgerError.NothingInWallet)
        val placement = placeCredit(rooms, debts, wanted)
        if (placement.placed <= 0L) return err(LedgerError.NothingInWallet)
        // The edit log has to answer the customer's question ("where did my balance go") without a search: the party
        // is the entity, so the row sits in his own history, and the after side names every debt the money settled.
        audit("wallet.collect", "party", partyId, json("available" to available.toString()),
            json("placed" to placement.placed.toString(), "currency" to currency,
                "settled" to placement.settled.joinToString(" ") { it.first + ":" + it.second }))
        return Result.Ok(placement.placed)
    }

    /**
     * The wallet state of one customer in one currency, computed from the live ledger each time (nothing stored):
     * pool credit + manual credit, and what stays open after the pool. Reversing a deposit simply removes it here;
     * debts it was covering at read time show open again, so no balance is ever phantom.
     */
    fun walletState(partyId: String, side: Side, currency: String): app.qayyid.domain.Wallet.State =
        walletOf(partyId, side, currency)

    /**
     * The same state for either side, because the rule is the same on both: a supplier's bill is a debt and a payment to him is a
     * payment. [deleteParty] asks it per side and currency so it can refuse on the OPEN amount and the CREDIT separately rather than
     * on their net, which is all `balance` can tell it.
     */
    private fun walletOf(partyId: String, side: Side, currency: String): app.qayyid.domain.Wallet.State {
        val debts = dao.activeEntries(partyId, side.name, currency, EntryType.DEBT.name)
        val payments = dao.activeEntries(partyId, side.name, currency, EntryType.PAYMENT.name)
        val allocs = dao.liveAllocationsForAccount(partyId, side.name, currency)
        return app.qayyid.domain.Wallet.state(
            debts.map { app.qayyid.domain.Wallet.Entry(it.id, it.amountMinor, it.entryDate, it.createdAt, it.reference) },
            payments.map { app.qayyid.domain.Wallet.Entry(it.id, it.amountMinor, it.entryDate, it.createdAt, it.reference) },
            allocs.map { app.qayyid.domain.Wallet.Alloc(it.paymentEntryId, it.debtEntryId, it.amountMinor) },
        )
    }

    private fun insertAllocation(paymentId: String, debtId: String, a: Minor,
                                 origin: String = AllocationEntity.ORIGIN_MANUAL): String {
        val id = newId()
        dao.insertAllocation(AllocationEntity(id, paymentId, debtId, a.units, clock(), null, origin))
        audit("allocation.create", "payment_allocation", id, null,
            json("payment" to paymentId, "debt" to debtId, "amount" to a.units.toString(), "origin" to origin, "currency" to (dao.entry(paymentId)?.currency ?: "")))
        return id
    }

    private fun checkAllocatable(debtId: String, partyId: String, side: Side, currency: String, a: Minor): LedgerError? {
        val debt = dao.entry(debtId) ?: return LedgerError.UnknownEntry
        if (debt.type != EntryType.DEBT.name) return LedgerError.NotADebt
        if (debt.partyId != partyId || debt.side != side.name || debt.currency != currency) return LedgerError.AllocationMismatch
        if (dao.isReversed(debtId)) return LedgerError.EntryReversed
        if (a.units > debt.amountMinor - dao.allocatedToDebt(debtId)) return LedgerError.AllocationExceedsDebt
        return null
    }

    fun allocate(paymentId: String, debtId: String, amount: Minor): Result<String> = tx {
        checkAmount(amount)?.let { return@tx err(it) }
        val p = dao.entry(paymentId) ?: return@tx err(LedgerError.UnknownEntry)
        if (p.type != EntryType.PAYMENT.name) return@tx err(LedgerError.NotAPayment)
        if (dao.isReversed(paymentId)) return@tx err(LedgerError.EntryReversed)
        if (amount.units > p.amountMinor - dao.allocatedFromPayment(paymentId)) return@tx err(LedgerError.AllocationExceedsPayment)
        checkAllocatable(debtId, p.partyId, Side.valueOf(p.side), p.currency, amount)?.let { return@tx err(it) }
        Result.Ok(insertAllocation(paymentId, debtId, amount))
    }

    /**
     * Manual re-distribution of one payment, atomically: every live row of the payment is voided (audited
     * one by one) and the new set is written. All checks run before any change, so a refusal leaves the
     * rows exactly as they were. A debt's open room is measured WITHOUT this payment's current rows,
     * because they are being replaced; rows of other payments still count.
     *
     * What this writes is the merchant's own instruction, and it is the whole truth for this payment:
     * a payment with any live row is manual, those rows are its coverage, and whatever it has not
     * placed is credit, never money that spills onto other debts. Only a payment with no live rows at
     * all is automatic, and that one spreads its whole amount FIFO over the debts as they stand at
     * read time (Store.openDebts). Voiding the last live row of a payment returns it to automatic.
     */
    fun replaceAllocations(paymentId: String, allocs: Map<String, Minor>): Result<Unit> = tx {
        val p = dao.entry(paymentId) ?: return@tx err(LedgerError.UnknownEntry)
        if (p.type != EntryType.PAYMENT.name) return@tx err(LedgerError.NotAPayment)
        if (dao.isReversed(paymentId)) return@tx err(LedgerError.EntryReversed)
        for ((_, a) in allocs) checkAmount(a)?.let { return@tx err(it) }
        if (allocs.values.sumOf { it.units } > p.amountMinor) return@tx err(LedgerError.AllocationExceedsPayment)
        val ownRows = dao.activeAllocationsOfPayment(paymentId)
        val ownByDebt = ownRows.groupBy { it.debtEntryId }.mapValues { (_, v) -> v.sumOf { it.amountMinor } }
        for ((debtId, a) in allocs) {
            val debt = dao.entry(debtId) ?: return@tx err(LedgerError.UnknownEntry)
            if (debt.type != EntryType.DEBT.name) return@tx err(LedgerError.NotADebt)
            if (debt.partyId != p.partyId || debt.side != p.side || debt.currency != p.currency) return@tx err(LedgerError.AllocationMismatch)
            if (dao.isReversed(debtId)) return@tx err(LedgerError.EntryReversed)
            val roomExcludingOwn = debt.amountMinor - (dao.allocatedToDebt(debtId) - (ownByDebt[debtId] ?: 0L))
            if (a.units > roomExcludingOwn) return@tx err(LedgerError.AllocationExceedsDebt)
        }
        val at = clock()
        for (row in ownRows) {
            dao.voidAllocation(row.id, at)
            audit("allocation.void", "payment_allocation", row.id, json("payment" to paymentId, "debt" to row.debtEntryId), json("reason" to "replaced"))
        }
        // A row the merchant left as it was keeps the origin it had: saving the distribution screen without changing a
        // wallet placement must not turn it into a hand placement (the debt would stop saying "from the wallet").
        // Any amount he changed, and any new row, is his own placement.
        val ownOrigin = ownRows.groupBy { it.debtEntryId }.mapValues { (_, v) -> v.map { it.origin }.distinct().singleOrNull() }
        for ((debtId, a) in allocs) {
            val kept = if (a.units == (ownByDebt[debtId] ?: -1L)) ownOrigin[debtId] else null
            insertAllocation(paymentId, debtId, a, kept ?: AllocationEntity.ORIGIN_MANUAL)
        }
        Result.Ok(Unit)
    }

    fun voidAllocation(allocationId: String): Result<Unit> = tx {
        val a = dao.allocation(allocationId) ?: return@tx err(LedgerError.UnknownEntry)
        // Pre-check: the UPDATE below is already limited to `voided_at IS NULL`, and the alloc_only_void trigger aborts the
        // transaction on a second void. tx would turn that abort into Err(Storage), which says nothing about why and is
        // reported to the failure log as a refusal. Refuse here so a caller gets AllocationAlreadyVoided instead.
        if (a.voidedAt != null) return@tx err(LedgerError.AllocationAlreadyVoided)
        if (dao.voidAllocation(allocationId, clock()) == 1) {
            // The before/after the other two void records carry (:1297 replaced, :1332 payment reversed): which payment the row was on,
            // which debt it was covering and by how much, so the trail says what reopened and by how much. Without it the record named
            // only the allocation id and the money that came back was invisible in the log.
            val at = clock()
            audit("allocation.void", "payment_allocation", allocationId,
                json("payment" to a.paymentEntryId, "debt" to a.debtEntryId, "amount" to a.amountMinor.toString()),
                json("voided_at" to at.toString()))
        }
        Result.Ok(Unit)
    }

    fun reverse(entryId: String, date: String, reason: String? = null): Result<LedgerEntryEntity> = tx {
        val o = dao.entry(entryId) ?: return@tx err(LedgerError.UnknownEntry)
        if (!IsoDate.isValid(date)) return@tx err(LedgerError.InvalidDate)
        // Same rule as recordDebt: nothing is dated after today (owner, 14 Dec 2026).
        if (date > todayIso()) return@tx err(LedgerError.FutureDate)
        // A reversal may not be dated before the row it cancels (22 Dec 2026). Both dates are typed, not re-judged, so this is
        // the ordering the merchant can reach by editing: a cancellation dated before its payment put the money back into a
        // statement before the payment had entered it, and a statement ending between the two dates showed a credit for a
        // payment it never held.
        if (date < o.entryDate) return@tx err(LedgerError.InvalidDate)
        if (o.type == EntryType.REVERSAL.name) return@tx err(LedgerError.CannotReverseReversal)
        if (dao.isReversed(entryId)) return@tx err(LedgerError.AlreadyReversed)
        if (o.type == EntryType.DEBT.name && dao.activeAllocationsOfDebt(entryId) > 0) return@tx err(LedgerError.DebtHasActiveAllocations)
        if (o.type == EntryType.PAYMENT.name) {
            // Voiding the allocations of a reversed payment is itself audited, one row per allocation.
            dao.activeAllocationsOfPayment(entryId).forEach { a ->
                dao.voidAllocation(a.id, clock())
                audit("allocation.void", "payment_allocation", a.id, json("payment" to entryId, "debt" to a.debtEntryId), json("reason" to "payment reversed"))
            }
        }
        val reversal = insertEntry(EntryType.REVERSAL, o.partyId, Side.valueOf(o.side), o.currency, Minor(o.amountMinor),
            -o.effectMinor, date, null, reason, entryId, null)
        // An archived party that gets money back comes back to the lists. Archiving is allowed only at zero on every surface
        // (deleteParty), so this reversal is the one write that can leave an archived party holding a balance - and nothing on
        // this path reactivated it, so the money sat outside every list until an import or a restore happened to touch it
        // (22 Dec 2026). The audit row is the one reactivateArchivedWithBalance writes, so the log and the row agree.
        val archivedAt = dao.party(o.partyId)?.archivedAt
        if (archivedAt != null && hasVisibleMoney(o.partyId, Side.valueOf(o.side), o.currency)) {
            dao.unarchiveParty(o.partyId)
            audit("party.reactivate", "party", o.partyId, json("archived_at" to archivedAt.toString()),
                json("archived_at" to null), "reversal")
        }
        Result.Ok(reversal)
    }

    /** Note edit (D-3): allowed, audited with old and new value and time. */
    fun editNote(entryId: String, newText: String?): Result<Unit> = tx {
        val o = dao.entry(entryId) ?: return@tx err(LedgerError.UnknownEntry)
        dao.setDescription(entryId, newText)
        audit("entry.note.edit", "ledger_entry", entryId, json("description" to o.description), json("description" to newText))
        Result.Ok(Unit)
    }

    /** Date edit (D-3): allowed, audited. Amount, currency and party can never be edited. */
    fun editEntryDate(entryId: String, newDate: String): Result<Unit> = tx {
        val o = dao.entry(entryId) ?: return@tx err(LedgerError.UnknownEntry)
        if (!IsoDate.isValid(newDate)) return@tx err(LedgerError.InvalidDate)
        // The same rule recordDebt and recordPayment apply, on the same boundary: nothing is dated after today (owner, 14 Dec 2026).
        // It belongs here as well, or the merchant reaches by an edit a state the app refuses to create: a row moved into the future
        // reduces the open debt now and falls in no cash period until its date arrives. A stored row is never re-judged - this is the
        // date being TYPED, not a row being read - so an existing book with a later row still opens and still restores.
        if (newDate > todayIso()) return@tx err(LedgerError.FutureDate)
        // The same rule recordDebt applies (domain EntryDates): a debt's date may not move past its own due date. Without this,
        // editing a date reached a state the app refuses to create, and every age figure was built on a due date before the debt.
        if (!app.qayyid.domain.EntryDates.dueIsAllowed(newDate, o.dueDate)) return@tx err(LedgerError.InvalidDate)
        // The order the reversal rule requires (22 Dec 2026) is checked at creation and must hold after an edit too: a reversal is
        // never dated before the row it cancels, and a row is never dated after the reversal that cancels it. Without this, the
        // refusal at creation is one edit away from the same broken statement.
        if (o.type == EntryType.REVERSAL.name) {
            val cancelled = o.reversesEntryId?.let { dao.entry(it) }
            if (cancelled != null && newDate < cancelled.entryDate) return@tx err(LedgerError.InvalidDate)
        } else {
            val reversal = dao.reversalIdOf(entryId)?.let { dao.entry(it) }
            if (reversal != null && newDate > reversal.entryDate) return@tx err(LedgerError.InvalidDate)
        }
        dao.setEntryDate(entryId, newDate)
        audit("entry.date.edit", "ledger_entry", entryId, json("entry_date" to o.entryDate), json("entry_date" to newDate))
        Result.Ok(Unit)
    }

    // ---- derived quantities ----
    fun balance(partyId: String, side: Side, currency: String) = dao.balance(partyId, side.name, currency)
    /** What is still open on a debt. A stale id is the same refusal every other lookup here gives, not a crash. */
    fun outstanding(debtId: String): Result<Long> =
        dao.entry(debtId)?.let { Result.Ok(it.amountMinor - dao.allocatedToDebt(debtId)) } ?: err(LedgerError.UnknownEntry)
    fun unallocated(paymentId: String): Result<Long> =
        dao.entry(paymentId)?.let { Result.Ok(it.amountMinor - dao.allocatedFromPayment(paymentId)) } ?: err(LedgerError.UnknownEntry)

    /**
     * balance = sum(outstanding of active debts) - sum(unallocated of active payments).
     * Four aggregate queries for the whole account, not two per entry: [verifyAll] runs this over every account,
     * so a per-entry loop made verification quadratic and issued one query per row on a large ledger.
     */
    fun identityHolds(partyId: String, side: Side, currency: String): Boolean {
        val s = side.name
        val debts = dao.activeAmount(partyId, s, currency, EntryType.DEBT.name)
        val pays = dao.activeAmount(partyId, s, currency, EntryType.PAYMENT.name)
        val allocatedToDebts = dao.allocatedToActiveDebts(partyId, s, currency)
        val allocatedFromPayments = dao.allocatedFromActivePayments(partyId, s, currency)
        return balance(partyId, side, currency) == (debts - allocatedToDebts) - (pays - allocatedFromPayments)
    }

    /** Verifies every account's identity. Returns the failing accounts (empty = all good). */
    fun verifyAll(): List<AccountRow> =
        dao.accounts().filter { !identityHolds(it.partyId, Side.valueOf(it.side), it.currency) }

    fun statement(partyId: String, side: Side, currency: String, from: String, to: String): Pair<Long, Long> {
        val opening = dao.openingBalance(partyId, side.name, currency, from)
        return opening to (opening + dao.periodEffect(partyId, side.name, currency, from, to))
    }

    /**
     * Records an action that happened outside the ledger but belongs to this book's log, such as a manual cashbook entry being
     * deleted. The ledger is append-only and audited; the cashbook hard-deletes, so without this row the one place a merchant can
     * look for "what happened to my book" would say nothing about it. Same chain, same actor, same shape as every other row.
     */
    fun auditExternal(action: String, type: String, id: String, before: String?, after: String?) =
        db.runInTransaction { audit(action, type, id, before, after) }

    fun auditBroken(): Long? = AuditChain.firstBroken(dao.auditAll())

    /**
     * Records that this database's data came from a backup (BACKUP_AND_RESTORE_DESIGN section 6, step 6: a RESTORE
     * event in the new database). Appended after the restore was verified, so it continues the restored chain
     * instead of breaking it. The action name follows the existing "area.what" shape (entry.create, allocation.void).
     */
    fun recordRestore(backupCreatedAt: Long): Result<Unit> = tx {
        audit("backup.restore", "backup_meta", "restore", null, json("created_at" to backupCreatedAt.toString()))
        Result.Ok(Unit)
    }

    /**
     * The currency row for [code], carrying that currency's real scale. The row used to be written with the default two
     * decimals for every code, which was harmless while nothing else could hold an amount, but it is what a backup file and
     * the shared box read the amounts against: a Kuwaiti dinar row saying two would make a file that lies about its scale.
     * The amounts themselves are unchanged integers of the smallest unit; only this metadata gets the true number.
     */
    private fun currencyRow(code: String): CurrencyEntity {
        val c = code.trim().uppercase()
        val n = app.qayyid.domain.Currencies.exponent(c)
        return CurrencyEntity(c, n, n)
    }
}
