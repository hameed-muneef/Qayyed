package app.qayyid.data

import app.qayyid.backup.MiniJson
import app.qayyid.database.KeyWrapper
import app.qayyid.domain.IsoDate

/**
 * Versioned, strict format of the cashbook. Used for the encrypted file and for the `cashbook` record inside a backup.
 * Format 1: {"format":1,"entries":[{id,kind,category,currency,amountMinor,dateIso,note?}],"incomeCats":[],"expenseCats":[],"nonCashPaymentIds":[]}.
 * Reading never fills a missing or wrong field with a default: it throws, so a damaged file is never shown as good data.
 * A newer format number is refused (an older app must not guess at a newer file).
 *
 * Format 2 adds "exponents":{"CODE":n,...}, naming the decimal places of every currency represented in the file. A file is
 * only written as format 2 when it actually holds a currency whose smallest unit is not a hundredth, so an ordinary two-decimal
 * cashbook keeps opening in a build that stops at format 1. A format 2 file reaching an older build is refused whole by the
 * format check that was already there ("newer than this app supports"), which is the honest answer: that build would read a
 * Kuwaiti fils as a hundredth. This build checks the declared scale against its own currency rules on read, and refuses a
 * file that disagrees rather than rescaling it.
 *
 * Format 3 adds soft-cancellation metadata and append-only daily closing revisions. It is emitted only when the cashbook
 * actually contains one of those newer records, keeping ordinary cashbooks readable by older versions.
 */
object CashbookCodec {
    /** Highest format this build reads. */
    const val FORMAT = 3L

    /** The first format whose files declare the scale of the currencies they carry. */
    const val SCALE_FORMAT = 2L
    private val MAGIC = byteArrayOf('Q'.code.toByte(), 'C'.code.toByte(), 'B'.code.toByte(), 1)

    /**
     * A file this codec cannot read. [msg] is the outward reason and is unchanged by design: it is what the merchant's screen already says.
     * [cause] is the parser's own failure, kept so the diagnostics can say what actually went wrong instead of only that it did.
     */
    class FormatException(msg: String, cause: Throwable? = null) : Exception(msg, cause)

    fun toMap(s: CashbookSnapshot): Map<String, Any?> {
        val format = when {
            s.dailyClosings.isNotEmpty() || s.entries.any { it.cancelled || it.cancelledAt != null } -> FORMAT
            s.entries.any { app.qayyid.domain.Currencies.exponent(it.currency) != app.qayyid.domain.Currencies.DEFAULT_EXPONENT } -> SCALE_FORMAT
            else -> 1L
        }
        val result = linkedMapOf<String, Any?>(
            "format" to format,
            "entries" to s.entries.map { e ->
                val entry = linkedMapOf<String, Any?>(
                    "id" to e.id,
                    "kind" to e.kind.name,
                    "category" to e.category,
                    "currency" to e.currency,
                    "amountMinor" to e.amountMinor,
                    "dateIso" to e.dateIso,
                )
                if (format >= FORMAT) {
                    entry["cancelled"] = e.cancelled
                    entry["cancelledAt"] = e.cancelledAt
                }
                if (!e.note.isNullOrBlank()) entry["note"] = e.note
                entry
            },
            "incomeCats" to s.incomeCats,
            "expenseCats" to s.expenseCats,
            "nonCashPaymentIds" to s.nonCashPaymentIds.sorted(),
        )
        if (format >= SCALE_FORMAT) {
            result["exponents"] = (s.entries.map { it.currency } + s.dailyClosings.map { it.currency }).distinct()
                .associateWith { app.qayyid.domain.Currencies.exponent(it).toLong() }.toSortedMap()
        }
        if (format >= FORMAT) {
            result["dailyClosings"] = s.dailyClosings.map { closing ->
                linkedMapOf(
                    "dateIso" to closing.dateIso,
                    "currency" to closing.currency,
                    "revisions" to closing.revisions.map { revision ->
                        linkedMapOf(
                            "revision" to revision.revision.toLong(),
                            "closedAt" to revision.closedAt,
                            "expectedBalanceMinor" to revision.expectedBalanceMinor,
                            "incomeMinor" to revision.incomeMinor,
                            "expenseMinor" to revision.expenseMinor,
                            "customerCollectionsMinor" to revision.customerCollectionsMinor,
                            "supplierPaymentsMinor" to revision.supplierPaymentsMinor,
                            "countedMinor" to revision.countedMinor,
                            "differenceMinor" to revision.differenceMinor,
                            "status" to revision.status.name,
                            "note" to revision.note,
                            "correctionReason" to revision.correctionReason,
                            "transactionFingerprint" to revision.transactionFingerprint,
                        )
                    },
                )
            }
        }
        return result
    }

    fun json(s: CashbookSnapshot): String = MiniJson.write(toMap(s))

    // The parser's exception is kept as the cause. The outward reason stays "not valid JSON" - the same sentence the merchant already reads -
    // so this is a diagnostic fix and not a copy change: nothing on any screen moves.
    fun parse(text: String): Map<String, Any?> = try { MiniJson.parseObject(text) } catch (e: Exception) { throw FormatException("not valid JSON", e) }

    private fun fail(msg: String): Nothing = throw FormatException(msg)

    private fun strList(m: Map<String, Any?>, key: String): List<String>? {
        if (!m.containsKey(key)) return null
        val l = m[key] as? List<*> ?: fail("$key is not a list")
        return l.map { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } ?: fail("$key has a bad item") }.distinct()
    }

    /** [legacy]: the pre-encryption file has no format number and may lack the category lists; entries are still checked strictly. */
    // [mode] has NO default, like CashbookSnapshot.mode and CashbookFiles: a record decoded under the wrong mode's rules is a silently wrong
    // book, so every caller names it. The default that used to sit here was never intended.
    fun fromMap(m: Map<String, Any?>, legacy: Boolean = false, mode: Mode): CashbookSnapshot {
        var format = 1L
        if (!legacy) {
            val f = m["format"] as? Long ?: fail("no format number")
            if (f > FORMAT) fail("format $f is newer than this app supports")
            if (f < 1) fail("bad format number")
            format = f
        }
        // What the file says its currencies' decimal places are, when it says anything at all.
        val declared: Map<String, Long> = if (format >= SCALE_FORMAT) {
            val raw = m["exponents"] as? Map<*, *> ?: fail("no exponents declaration")
            raw.entries.associate { (k, v) -> (k as? String ?: fail("bad exponents key")) to (v as? Long ?: fail("bad exponents value")) }
        } else emptyMap()
        val arr = m["entries"] as? List<*> ?: fail("entries missing")
        val ids = HashSet<String>()
        val entries = arr.map { raw ->
            val o = raw as? Map<*, *> ?: fail("entry is not an object")
            fun str(k: String): String = (o[k] as? String)?.takeIf { it.isNotBlank() } ?: fail("entry field $k missing")
            val kind = when (o["kind"]) { "INCOME" -> CashKind.INCOME; "EXPENSE" -> CashKind.EXPENSE; else -> fail("entry kind missing or unknown") }
            val id = str("id")
            val amount = o["amountMinor"] as? Long ?: fail("entry amount missing")
            // The same ceiling the sheet applies (Ledger.MAX_UNITS). It was a UI rule only, so a hand-built or edited file
            // could carry an entry of 10^15 minor that the sheet would never accept and every screen would then show.
            // The entry is named, so a refused restore says which row is wrong instead of looking like a damaged file.
            if (amount <= 0L) fail("entry " + id + " amount is not positive")
            if (amount > app.qayyid.domain.Ledger.MAX_UNITS) fail("entry " + id + " amount is above the limit")
            val currency = str("currency")
            if (currency.length > 8 || currency.any { it.isWhitespace() }) fail("entry currency is not a code")
            // The amount is an integer count of this currency's smallest unit, and only the currency's scale says which one.
            // A file that declares a different scale than this build reads was written by a build with a different rule:
            // refused, never rescaled, because rescaling would invent a number the merchant never typed.
            val mine = app.qayyid.domain.Currencies.exponent(currency)
            val theirs: Long = if (format >= SCALE_FORMAT) declared[currency] ?: fail("entry " + id + " currency " + currency + " has no declared scale")
                else app.qayyid.domain.Currencies.DEFAULT_EXPONENT.toLong()
            if (theirs != mine.toLong()) fail("entry " + id + " is in " + currency + " at " + theirs + " decimals, this app uses " + mine)
            val date = str("dateIso")
            if (!IsoDate.isValid(date)) fail("entry date is not a valid date")
            val note = when (val n = o["note"]) { null -> null; is String -> n.takeIf { it.isNotBlank() }; else -> fail("entry note is not text") }
            val cancelled = if (format >= 3) o["cancelled"] as? Boolean ?: fail("entry cancellation state missing") else false
            val cancelledAt = if (format >= 3) when (val at = o["cancelledAt"]) {
                null -> null
                is Long -> at.takeIf { it > 0L } ?: fail("entry cancellation time is invalid")
                else -> fail("entry cancellation time is invalid")
            } else null
            if (cancelled != (cancelledAt != null)) fail("entry cancellation state and time disagree")
            if (!ids.add(id)) fail("duplicate entry id")
            CashEntry(id, kind, str("category"), currency, amount, date, note, cancelled, cancelledAt)
        }
        val inc = strList(m, "incomeCats").takeUnless { it.isNullOrEmpty() }
            ?: (CashbookSnapshot.defaults(mode, CashKind.INCOME) + (if (legacy) strList(m, "customIncomeCats") ?: emptyList() else emptyList())).distinct()
        val exp = strList(m, "expenseCats").takeUnless { it.isNullOrEmpty() }
            ?: (CashbookSnapshot.defaults(mode, CashKind.EXPENSE) + (if (legacy) strList(m, "customExpenseCats") ?: emptyList() else emptyList())).distinct()
        val nonCash = (strList(m, "nonCashPaymentIds") ?: emptyList()).toSet()
        val closings = if (format >= 3) {
            val rawClosings = m["dailyClosings"] as? List<*> ?: fail("daily closings missing")
            val keys = HashSet<String>()
            rawClosings.map { raw ->
                val obj = raw as? Map<*, *> ?: fail("daily closing is not an object")
                fun string(key: String): String = stringFrom(obj, key)
                val date = string("dateIso")
                if (!IsoDate.isValid(date)) fail("daily closing date is invalid")
                val currency = string("currency")
                if (currency.length > 8 || currency.any { it.isWhitespace() }) fail("daily closing currency is not a code")
                val declaredScale = declared[currency] ?: fail("daily closing currency $currency has no declared scale")
                if (declaredScale != app.qayyid.domain.Currencies.exponent(currency).toLong())
                    fail("daily closing currency $currency has a different declared scale")
                if (!keys.add("$date\u001f$currency")) fail("duplicate daily closing")
                val rawRevisions = obj["revisions"] as? List<*> ?: fail("daily closing revisions missing")
                if (rawRevisions.isEmpty()) fail("daily closing has no revisions")
                val revisions = rawRevisions.mapIndexed { index, revRaw ->
                    val rev = revRaw as? Map<*, *> ?: fail("daily closing revision is not an object")
                    fun long(key: String): Long = rev[key] as? Long ?: fail("daily closing revision $key missing")
                    fun revisionString(key: String): String = stringFrom(rev, key)
                    fun optionalText(key: String): String? = when (val value = rev[key]) {
                        null -> null
                        is String -> value.takeIf { it.isNotBlank() }
                        else -> fail("daily closing revision $key is not text")
                    }
                    val number = long("revision")
                    if (number != index + 1L) fail("daily closing revisions are out of order")
                    val closedAt = long("closedAt")
                    if (closedAt <= 0L) fail("daily closing time is invalid")
                    val expected = long("expectedBalanceMinor")
                    val income = long("incomeMinor")
                    val expense = long("expenseMinor")
                    val customerCollections = long("customerCollectionsMinor")
                    val supplierPayments = long("supplierPaymentsMinor")
                    val counted = long("countedMinor")
                    val difference = long("differenceMinor")
                    if (income < 0L || expense < 0L || customerCollections < 0L || supplierPayments < 0L || counted < 0L)
                        fail("daily closing totals must not be negative")
                    if (difference != counted - expected) fail("daily closing difference is inconsistent")
                    val status = when (rev["status"]) {
                        "BALANCED" -> CashCloseStatus.BALANCED
                        "SHORTAGE" -> CashCloseStatus.SHORTAGE
                        "SURPLUS" -> CashCloseStatus.SURPLUS
                        else -> fail("daily closing status is missing or unknown")
                    }
                    val actualStatus = when {
                        difference == 0L -> CashCloseStatus.BALANCED
                        difference < 0L -> CashCloseStatus.SHORTAGE
                        else -> CashCloseStatus.SURPLUS
                    }
                    if (status != actualStatus) fail("daily closing status is inconsistent")
                    val fingerprint = revisionString("transactionFingerprint")
                    if (!Regex("[0-9a-f]{64}").matches(fingerprint)) fail("daily closing fingerprint is invalid")
                    val note = optionalText("note")
                    val reason = optionalText("correctionReason")
                    if (index == 0 && reason != null) fail("initial closing has a correction reason")
                    if (index > 0 && reason == null) fail("corrected closing has no reason")
                    CashCloseRevision(
                        number.toInt(), closedAt, expected, income, expense, customerCollections,
                        supplierPayments, counted, difference, status, note, reason, fingerprint,
                    )
                }
                CashbookClosing(date, currency, revisions)
            }
        } else emptyList()
        return CashbookSnapshot(entries, inc, exp, nonCash, mode, closings)
    }

    private fun stringFrom(map: Map<*, *>, key: String): String =
        (map[key] as? String)?.takeIf { it.isNotBlank() } ?: fail("daily closing $key missing")

    /** Encrypted file bytes: 4-byte magic and version, then the key-wrapped (AES-GCM) JSON. */
    fun seal(plainJson: String, wrapper: KeyWrapper): ByteArray = MAGIC + wrapper.wrap(plainJson.toByteArray(Charsets.UTF_8))

    fun unseal(bytes: ByteArray, wrapper: KeyWrapper): String {
        if (bytes.size < 5 || !bytes.copyOfRange(0, 3).contentEquals(MAGIC.copyOfRange(0, 3))) fail("not a cashbook file")
        if (bytes[3] > MAGIC[3]) fail("file version is newer than this app supports")
        return String(wrapper.unwrap(bytes.copyOfRange(4, bytes.size)), Charsets.UTF_8)
    }
}
