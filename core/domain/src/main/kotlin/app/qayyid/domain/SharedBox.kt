package app.qayyid.domain

import java.security.MessageDigest

/**
 * The shared-box file: the text a member sends to the group and the others import. Pure Kotlin, no Android, no I/O.
 *
 * Shape, one file per box per day:
 *
 *     QAYYID-BOX 1
 *     box=<id>
 *     device=<id>
 *     device_name=<name>
 *     exported_at=<millis>
 *     from=<iso date>
 *     to=<iso date>
 *     ops=<count>
 *     checksum=<sha-256 hex of the operations section>
 *     --
 *     <one operation per line, tab separated, escaped>
 *     --
 *     <one customer per line, tab separated, escaped>
 *     --
 *     <one allocation per line, tab separated, escaped>
 *
 * Allocations travel too, and they have to. A payment's money is read at read time (domain Wallet), so the account's
 * balance is the same with or without them; but "how much of this debt is still open" is not. A file that carried the
 * payment and left its placements behind would make one phone say the customer still owes 500 and the other say 200,
 * which is the quiet divergence this whole format exists to prevent.
 *
 * The rules the import obeys, all of them here so they are testable without a phone:
 * - A file whose box id is not this book's box is refused whole: a file from another group never mixes in.
 * - A checksum that does not match is refused whole, and nothing is applied. The checksum is a plain SHA-256 with no key:
 *   it catches a file damaged or rewritten by accident on the way (a chat app, a truncated copy). It does NOT stop a
 *   person who edits the file on purpose, because that person can recompute it. What stands between a forged row and
 *   the book is the book's own rules on every row (a row that breaks them is refused), not this line.
 * - A format version newer than this build understands is refused whole, rather than half-read.
 * - An operation already present with the same last-modified time and the same payload is already there.
 * - Otherwise the newer last-modified time wins. Equal times break by device id, so two devices cannot fight over the
 *   same instant forever.
 * - An operation whose last-modified time is more than [MAX_SKEW_MILLIS] ahead of the importing device's clock is
 *   rejected, not applied: a phone with a wild clock cannot win every conflict and corrupt the other books.
 *
 * Device clocks drift. Newest-wins trusts the editing device's time, so a badly wrong clock can still win a conflict it
 * should lose; the skew guard bounds the damage to a day rather than to everything.
 */
object SharedBox {
    const val MAGIC = "QAYYID-BOX"

    /**
     * Highest format this build reads. Format 1 carries amounts in hundredths and says nothing about them; format 2 adds
     * one header line, `exponents=CODE:n,...`, naming the decimal places of every currency in the file whose smallest unit
     * is not a hundredth.
     *
     * A day file that holds only two-decimal amounts is still written as format 1, so a phone that has not updated keeps
     * importing ordinary files. A file that holds a three-decimal (or zero-decimal) amount is written as format 2 and an
     * older build refuses it whole ("update the app") instead of reading a Kuwaiti fils as a hundredth. The same check runs
     * the other way: a format 1 file that names a currency this build reads at another scale is refused whole, because its
     * integers were written by a build whose only rule was hundredths.
     */
    const val FORMAT = 2

    /** The first format whose files declare their currencies' decimal places. */
    const val SCALE_FORMAT = 2
    const val MAX_SKEW_MILLIS = 24L * 60 * 60 * 1000

    /** One ledger operation as the file carries it. [updatedAt] is what newest-wins compares. */
    class Op(
        val id: String,
        val type: String,
        val partyId: String,
        val side: String,
        val currency: String,
        val amountMinor: Long,
        val effectMinor: Long,
        val entryDate: String,
        /** The merchant's own reference (D-1, P-7): carried so an imported entry looks the same on every phone. */
        val reference: String,
        val dueDate: String?,
        val description: String?,
        val reversesEntryId: String?,
        val correctionOfId: String?,
        val actor: String,
        val purpose: String,
        val createdAt: Long,
        val updatedAt: Long,
        val deviceId: String,
    ) {
        /** The same operation, ignoring nothing: two rows are the same only when every stored field matches. */
        fun sameAs(o: Op): Boolean = id == o.id && type == o.type && partyId == o.partyId && side == o.side &&
            currency == o.currency && amountMinor == o.amountMinor && effectMinor == o.effectMinor &&
            entryDate == o.entryDate && reference == o.reference && dueDate == o.dueDate && description == o.description && reversesEntryId == o.reversesEntryId &&
            correctionOfId == o.correctionOfId && actor == o.actor && purpose == o.purpose &&
            createdAt == o.createdAt && updatedAt == o.updatedAt && deviceId == o.deviceId
    }

    /**
     * One customer or supplier as the file carries him. An operation points at a party by id, so a file that carried
     * only operations would land on a phone that has never heard of the customer and leave a debt with no name; the
     * parties travel with the operations for that reason.
     */
    class Party(
        val id: String,
        val name: String,
        val phone: String?,
        val isCustomer: Boolean,
        val isSupplier: Boolean,
        val archivedAt: Long?,
        val createdAt: Long,
        val updatedAt: Long,
        val deviceId: String,
    ) {
        fun sameAs(o: Party): Boolean = id == o.id && name == o.name && phone == o.phone && isCustomer == o.isCustomer &&
            isSupplier == o.isSupplier && archivedAt == o.archivedAt && createdAt == o.createdAt &&
            updatedAt == o.updatedAt && deviceId == o.deviceId
    }

    /**
     * One placement of a payment's money on a debt. Its amount never changes: money moves by voiding a row and writing
     * another, so the only thing that can happen to a row after it is written is that it is voided, and a void never
     * comes back. That is why the merge rule below is monotone instead of newest-wins.
     */
    class Allocation(
        val id: String,
        val paymentEntryId: String,
        val debtEntryId: String,
        val amountMinor: Long,
        val createdAt: Long,
        val voidedAt: Long?,
        val origin: String,
    ) {
        fun sameAs(o: Allocation): Boolean = id == o.id && paymentEntryId == o.paymentEntryId &&
            debtEntryId == o.debtEntryId && amountMinor == o.amountMinor && createdAt == o.createdAt &&
            voidedAt == o.voidedAt && origin == o.origin
    }

    class Header(
        val boxId: String,
        val deviceId: String,
        val deviceName: String,
        val exportedAt: Long,
        val from: String,
        val to: String,
        val opCount: Int,
        val checksum: String,
    )

    class File(val header: Header, val ops: List<Op>, val parties: List<Party>, val allocations: List<Allocation>)

    enum class ReadError {
        /** Not one of our files. */
        BAD_MAGIC,
        /** A format this build does not understand: refused whole rather than half-read. */
        NEWER_FORMAT,
        /** A required line is missing or unreadable. */
        CORRUPT,
        /** The sections do not match the checksum: the file was damaged or changed on the way. Says nothing about who changed it. */
        CHECKSUM,
        /** The file belongs to another box. */
        FOREIGN_BOX,
        /** The amounts are in a currency whose decimal places this build does not agree with: refused whole, never rescaled. */
        SCALE,
    }

    class ReadResult(val file: File?, val error: ReadError?) {
        val ok: Boolean get() = file != null
    }

    /** Writes the file. [ops] are written in the order given; the caller decides what "this day" means. */
    fun encode(boxId: String, deviceId: String, deviceName: String, exportedAt: Long, from: String, to: String,
               ops: List<Op>, parties: List<Party> = emptyList(), allocations: List<Allocation> = emptyList()): String {
        val body = ops.joinToString("\n") { line(it) }
        val partyBody = parties.joinToString("\n") { partyLine(it) }
        val allocBody = allocations.joinToString("\n") { allocLine(it) }
        // The currencies whose smallest unit is not a hundredth, and what it is instead. Empty means every amount in this
        // file is hundredths, which is what every build before this one assumed, so the file stays format 1.
        // Placements carry no currency of their own: their amount is in the currency of the payment they belong to, which
        // is an operation in this file or already in the book, so the operations are what name the currencies.
        val scales = ops.map { it.currency }.distinct()
            .map { it to Currencies.exponent(it) }.filter { it.second != Currencies.DEFAULT_EXPONENT }.sortedBy { it.first }
        val version = if (scales.isEmpty()) 1 else SCALE_FORMAT
        val scaleLine = if (scales.isEmpty()) emptyList() else listOf("exponents=" + scales.joinToString(",") { it.first + ":" + it.second })
        val head = listOf(
            "$MAGIC $version",
            *scaleLine.toTypedArray(),
            "box=" + esc(boxId),
            "device=" + esc(deviceId),
            "device_name=" + esc(deviceName),
            "exported_at=$exportedAt",
            "from=" + esc(from),
            "to=" + esc(to),
            "ops=${ops.size}",
            "parties=${parties.size}",
            "allocations=${allocations.size}",
            "checksum=" + sha256(body + "\n" + partyBody + "\n" + allocBody),
        )
        return head.joinToString("\n") + "\n--\n" + body + "\n--\n" + partyBody + "\n--\n" + allocBody + "\n"
    }

    /** Reads a file, checking everything before any of it is used. [expectedBox] is this book's box, or null when the book has none. */
    fun decode(text: String, expectedBox: String?): ReadResult {
        val split = text.split("\n--\n")
        if (split.size < 2 || split.size > 4) return ReadResult(null, ReadError.CORRUPT)
        val headLines = split[0].split("\n").filter { it.isNotBlank() }
        if (headLines.isEmpty() || !headLines[0].startsWith("$MAGIC ")) return ReadResult(null, ReadError.BAD_MAGIC)
        val version = headLines[0].removePrefix("$MAGIC ").trim().toIntOrNull() ?: return ReadResult(null, ReadError.CORRUPT)
        if (version > FORMAT) return ReadResult(null, ReadError.NEWER_FORMAT)
        val h = HashMap<String, String>()
        for (l in headLines.drop(1)) {
            val i = l.indexOf('=')
            if (i > 0) h[l.substring(0, i)] = unesc(l.substring(i + 1))
        }
        val boxId = h["box"] ?: return ReadResult(null, ReadError.CORRUPT)
        val body = split[1].trimEnd('\n')
        val partyBody = if (split.size >= 3) split[2].trimEnd('\n') else ""
        val allocBody = if (split.size >= 4) split[3].trimEnd('\n') else ""
        // The checksum covers every section after the head, so a file damaged on the way, in any section, does not pass.
        // It is unkeyed: someone who rewrites a section can rewrite this line too, so it is an accident check, not a
        // signature. A keyed check (HMAC with a box key) would be a format and key decision, not made here.
        if (sha256(body + "\n" + partyBody + "\n" + allocBody) != h["checksum"]) return ReadResult(null, ReadError.CHECKSUM)
        val count = h["ops"]?.toIntOrNull() ?: return ReadResult(null, ReadError.CORRUPT)
        val ops = ArrayList<Op>()
        if (body.isNotEmpty()) for (l in body.split("\n")) {
            if (l.isBlank()) continue
            ops += parseLine(l) ?: return ReadResult(null, ReadError.CORRUPT)
        }
        if (ops.size != count) return ReadResult(null, ReadError.CORRUPT)
        val parties = ArrayList<Party>()
        if (partyBody.isNotEmpty()) for (l in partyBody.split("\n")) {
            if (l.isBlank()) continue
            parties += parseParty(l) ?: return ReadResult(null, ReadError.CORRUPT)
        }
        val partyCount = h["parties"]?.toIntOrNull() ?: 0
        if (parties.size != partyCount) return ReadResult(null, ReadError.CORRUPT)
        val allocations = ArrayList<Allocation>()
        if (allocBody.isNotEmpty()) for (l in allocBody.split("\n")) {
            if (l.isBlank()) continue
            allocations += parseAlloc(l) ?: return ReadResult(null, ReadError.CORRUPT)
        }
        if (allocations.size != (h["allocations"]?.toIntOrNull() ?: 0)) return ReadResult(null, ReadError.CORRUPT)
        if (expectedBox != null && boxId != expectedBox) return ReadResult(null, ReadError.FOREIGN_BOX)
        // The scale check, after everything else has been read and before anything is applied: every currency in the file
        // must sit at the number of decimals this build reads it at. A file that declares a different one came from a build
        // with a different rule, and applying it would store one phone's fils as another phone's hundredths.
        val declared: Map<String, Int> = if (version >= SCALE_FORMAT) {
            val line = h["exponents"] ?: return ReadResult(null, ReadError.CORRUPT)
            val out = HashMap<String, Int>()
            for (part in line.split(",")) {
                if (part.isBlank()) continue
                val i = part.lastIndexOf(':')
                if (i <= 0) return ReadResult(null, ReadError.CORRUPT)
                val code = part.substring(0, i).trim()
                val n = part.substring(i + 1).trim().toIntOrNull() ?: return ReadResult(null, ReadError.CORRUPT)
                if (code.isEmpty() || n < 0 || n > Currencies.MAX_EXPONENT) return ReadResult(null, ReadError.CORRUPT)
                out[code] = n
            }
            out
        } else emptyMap()
        val currenciesInFile = ops.map { it.currency }.distinct()
        for (c in currenciesInFile) {
            val mine = Currencies.exponent(c)
            val theirs = if (version >= SCALE_FORMAT) declared[c] ?: Currencies.DEFAULT_EXPONENT else Currencies.DEFAULT_EXPONENT
            if (mine != theirs) return ReadResult(null, ReadError.SCALE)
        }
        return ReadResult(File(Header(boxId, h["device"] ?: "", h["device_name"] ?: "", h["exported_at"]?.toLongOrNull() ?: 0L,
            h["from"] ?: "", h["to"] ?: "", count, h["checksum"] ?: ""), ops, parties, allocations), null)
    }

    enum class Decision {
        /** Not in this book yet: apply it. */
        NEW,
        /** Already here with the same last-modified time and the same content: nothing to do. */
        SAME,
        /** Here, and the incoming copy is newer: apply it. */
        UPDATE,
        /** Here, and this book's copy is newer or wins the tie: keep it. */
        LOCAL_WINS,
        /** Its last-modified time is too far ahead of this device's clock: do not apply it, tell the merchant. */
        REJECTED_FUTURE,

        /**
         * Its dates cannot be used: one does not parse, or the due date falls before the entry's own date. Do not apply it, and name
         * the row. Such a row would sit in the balance while falling out of every date-filtered period (aging reads an unreadable date
         * as today), so the merchant would see money in a total he cannot find in any statement. The import layer decides this one, not
         * [merge]: it needs the row's fields rather than the clocks, and the rule it applies is the same one the direct write, the date
         * edit and the restore apply (domain [EntryDates]).
         */
        REJECTED_BAD_DATE,
    }

    /**
     * What to do with every incoming operation. Pure, so the whole conflict rule is tested without a database: the
     * caller applies NEW and UPDATE and reports the rest.
     */
    fun merge(local: Map<String, Op>, incoming: List<Op>, importerNow: Long, skew: Long = MAX_SKEW_MILLIS): List<Pair<String, Decision>> =
        incoming.map { inc ->
            val here = local[inc.id]
            val decision = when {
                inc.updatedAt > importerNow + skew -> Decision.REJECTED_FUTURE
                here == null -> Decision.NEW
                here.sameAs(inc) -> Decision.SAME
                inc.updatedAt > here.updatedAt -> Decision.UPDATE
                inc.updatedAt < here.updatedAt -> Decision.LOCAL_WINS
                // Same instant: the device id decides, so two devices cannot both think they won.
                inc.deviceId > here.deviceId -> Decision.UPDATE
                else -> Decision.LOCAL_WINS
            }
            inc.id to decision
        }

    /** The same rule for parties, so a customer renamed on one phone is renamed on the others by the same newest-wins. */
    fun mergeParties(local: Map<String, Party>, incoming: List<Party>, importerNow: Long, skew: Long = MAX_SKEW_MILLIS): List<Pair<String, Decision>> =
        incoming.map { inc ->
            val here = local[inc.id]
            val decision = when {
                inc.updatedAt > importerNow + skew -> Decision.REJECTED_FUTURE
                here == null -> Decision.NEW
                here.sameAs(inc) -> Decision.SAME
                inc.updatedAt > here.updatedAt -> Decision.UPDATE
                inc.updatedAt < here.updatedAt -> Decision.LOCAL_WINS
                inc.deviceId > here.deviceId -> Decision.UPDATE
                else -> Decision.LOCAL_WINS
            }
            inc.id to decision
        }

    /**
     * Placements merge by one rule only: a row that is not here yet lands, and a row that is voided on either side is
     * voided on both. Amounts are never rewritten and a void is never undone, because the alternative is two phones
     * quietly disagreeing about how much of a debt is still open.
     */
    fun mergeAllocations(local: Map<String, Allocation>, incoming: List<Allocation>): List<Pair<String, Decision>> =
        incoming.map { inc ->
            val here = local[inc.id]
            val decision = when {
                here == null -> Decision.NEW
                here.sameAs(inc) -> Decision.SAME
                here.voidedAt != null -> Decision.LOCAL_WINS
                inc.voidedAt != null -> Decision.UPDATE
                else -> Decision.LOCAL_WINS
            }
            inc.id to decision
        }

    // ---- line format: tab separated, backslash escapes, so a description with a tab or a newline survives ----

    private fun line(o: Op): String = listOf(
        o.id, o.type, o.partyId, o.side, o.currency, o.amountMinor.toString(), o.effectMinor.toString(), o.entryDate,
        o.reference, o.dueDate ?: "", o.description ?: "", o.reversesEntryId ?: "", o.correctionOfId ?: "", o.actor, o.purpose,
        o.createdAt.toString(), o.updatedAt.toString(), o.deviceId,
    ).joinToString("\t") { esc(it) }

    private fun parseLine(l: String): Op? {
        val f = l.split("\t").map { unesc(it) }
        if (f.size != 18) return null
        return Op(
            id = f[0], type = f[1], partyId = f[2], side = f[3], currency = f[4],
            amountMinor = f[5].toLongOrNull() ?: return null,
            effectMinor = f[6].toLongOrNull() ?: return null,
            entryDate = f[7],
            reference = f[8],
            dueDate = f[9].ifEmpty { null },
            description = f[10].ifEmpty { null },
            reversesEntryId = f[11].ifEmpty { null },
            correctionOfId = f[12].ifEmpty { null },
            actor = f[13], purpose = f[14],
            createdAt = f[15].toLongOrNull() ?: return null,
            updatedAt = f[16].toLongOrNull() ?: return null,
            deviceId = f[17],
        )
    }

    private fun partyLine(p: Party): String = listOf(
        p.id, p.name, p.phone ?: "", if (p.isCustomer) "1" else "0", if (p.isSupplier) "1" else "0",
        p.archivedAt?.toString() ?: "", p.createdAt.toString(), p.updatedAt.toString(), p.deviceId,
    ).joinToString("\t") { esc(it) }

    private fun parseParty(l: String): Party? {
        val f = l.split("\t").map { unesc(it) }
        if (f.size != 9) return null
        return Party(
            id = f[0], name = f[1], phone = f[2].ifEmpty { null },
            isCustomer = f[3] == "1", isSupplier = f[4] == "1",
            archivedAt = f[5].toLongOrNull(), createdAt = f[6].toLongOrNull() ?: return null,
            updatedAt = f[7].toLongOrNull() ?: return null, deviceId = f[8],
        )
    }

    private fun allocLine(a: Allocation): String = listOf(
        a.id, a.paymentEntryId, a.debtEntryId, a.amountMinor.toString(), a.createdAt.toString(),
        a.voidedAt?.toString() ?: "", a.origin,
    ).joinToString("\t") { esc(it) }

    private fun parseAlloc(l: String): Allocation? {
        val f = l.split("\t").map { unesc(it) }
        if (f.size != 7) return null
        return Allocation(
            id = f[0], paymentEntryId = f[1], debtEntryId = f[2],
            amountMinor = f[3].toLongOrNull() ?: return null,
            createdAt = f[4].toLongOrNull() ?: return null,
            voidedAt = f[5].toLongOrNull(), origin = f[6],
        )
    }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> { sb.append('\t'); i += 2; continue }
                    'n' -> { sb.append('\n'); i += 2; continue }
                    'r' -> { sb.append('\r'); i += 2; continue }
                    '\\' -> { sb.append('\\'); i += 2; continue }
                }
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    private fun sha256(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }
}
