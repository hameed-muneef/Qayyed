package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Side

/**
 * Exports a ledger statement (كشف حساب) as CSV bytes: UTF-8 with a BOM so Excel
 * opens the Arabic correctly, one file per currency (currencies are never mixed
 * in one file). Pure Kotlin, no Android; the UI layer saves or shares the bytes.
 *
 * Wording is the owner-agreed wording (D-23), never reworded:
 * customer debt "دين عنده", customer payment "دفع لي", customer remaining "باقي الدين عنده";
 * supplier debt "دين له عندي", supplier payment "ما دفعته له", supplier remaining "الدين باقي له عندي".
 * A reversal row reads "إلغاء قيد" and an entry that was reversed is marked "ملغى" (design-system terms).
 */
object StatementCsv {

    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    /** Owner-approved label for the opening row of a period statement. */
    const val OPENING_LABEL = "الرصيد السابق"

    /**
     * The second line of a statement's bottom block, for a customer who holds money with the shop. It exists so the
     * same money is never printed twice: see [StatementTotals].
     */
    const val WALLET_LABEL = "رصيد المحفظة عنده"

    /** The one source of the D-23 statement wording, shared by CSV, Excel and PDF. */
    data class Wording(val debt: String, val payment: String, val remaining: String)

    fun wording(side: Side) = when (side) {
        Side.RECEIVABLE -> Wording("دين عنده", "دفع لي", "باقي الدين عنده")
        Side.PAYABLE -> Wording("دين له عندي", "ما دفعته له", "الدين باقي له عندي")
    }

    /**
     * One account's statement as CSV bytes. An account is one party, one side and one
     * currency, so every file is single-currency by construction. [from]/[to] (ISO dates)
     * bound the period; when given, an opening-balance row labelled "الرصيد السابق" leads.
     */
    fun exportAccount(
        ledger: Ledger, account: AccountKey, from: String? = null, to: String? = null,
        currencyLabel: (String) -> String = CurrencyNames::of,
        /** The customer's wallet balance at the end of the statement. Zero writes nothing extra. */
        walletMinor: Long = 0L,
    ): ByteArray {
        val w = wording(account.side)
        val currencyName = currencyLabel(account.currency)
        val all = ledger.entries
        // Collected once: asking "is this entry reversed?" per row would make a large statement
        // quadratic (a 30k-row file would compare 900M times).
        val reversedIds = HashSet<String>()
        // Only a cancellation dated inside the period counts: a statement that ended before it must not start saying
        // "cancelled" for an entry that was still standing on its last day.
        for (e in all) if (to == null || e.entryDate <= to) e.reversesId?.let { reversedIds.add(it) }
        val periodStart = from
        val periodEnd = to
        val opening =
            if (periodStart != null && periodEnd != null) ledger.statement(account, periodStart, periodEnd).first else 0L

        val rows = StringBuilder()
        rows.appendRow("التاريخ", "البيان", "العملة", "المبلغ", w.remaining)
        var entries = all.filter { it.account == account }
        if (periodStart != null && periodEnd != null) {
            rows.appendRow(periodStart, OPENING_LABEL, currencyName, "", Num(amount(opening)))
            entries = entries.filter { it.entryDate >= periodStart && it.entryDate <= periodEnd }
        }

        var running = opening
        for (e in entries) {
            val label = when (e.type) {
                EntryType.DEBT -> w.debt
                EntryType.PAYMENT -> w.payment
                EntryType.REVERSAL -> "إلغاء قيد"
            } + if (e.type != EntryType.REVERSAL && e.id in reversedIds) " - ملغى" else ""
            running += e.effect
            rows.appendRow(e.entryDate, label, currencyName, Num(amount(e.effect)), Num(amount(running)))
        }
        // A customer who holds money with the shop gets two lines instead of one, and neither carries a minus sign.
        // With no wallet balance this file stays what it has always been: the rows end on the last entry, and no
        // summary line is added here (the other exporters have a bottom block; this one never did).
        if (walletMinor > 0L)
            for (line in StatementTotals.bottom(w.remaining, running, walletMinor))
                rows.appendRow("", line.label, currencyName, Num(amount(line.minor)), "")
        return BOM + rows.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * All of one party's statements on one side, keyed by currency: one CSV per currency,
     * never a mixed file. Currencies with no entries do not appear.
     */
    fun exportParty(
        ledger: Ledger, partyId: String, side: Side, from: String? = null, to: String? = null,
        currencyLabel: (String) -> String = CurrencyNames::of,
    ): Map<String, ByteArray> =
        ledger.accounts()
            .filter { it.partyId == partyId && it.side == side }
            .associate { it.currency to exportAccount(ledger, it, from, to, currencyLabel) }

    /** A number cell: written as is (a leading minus is a real sign, not a formula). */
    private class Num(val text: String)

    /** 1250 minor units -> "12.50"; always two decimals, no grouping, "-" for negative. Never rounds: minor units are integers. */
    fun amount(units: Long): String {
        val neg = units < 0
        val whole = if (neg) -(units / 100) else units / 100
        val frac = if (neg) -(units % 100) else units % 100
        // No thousands separator: a comma would force the cell to be quoted and Excel would read
        // it as text, so the merchant could not sum the column. Excel applies its own grouping.
        return (if (neg) "-" else "") + whole + "." + frac.toString().padStart(2, '0')
    }

    /**
     * Suggested file name for one exported statement, the owner's approved pattern:
     * كشف-<party name>-<currency name>-<yyyy-MM-dd>.csv
     * Unsafe characters (/ \ : * ? " < > |) become "-", every run of whitespace or dashes becomes
     * one "-", Arabic is kept as it is, and the whole name is capped at 80 characters (the party
     * name is what gets shortened, so the currency and the date always stay readable).
     */
    fun fileName(
        partyName: String, currencyCode: String, date: String,
        currencyLabel: (String) -> String = CurrencyNames::of,
    ): String {
        val head = "كشف-"
        val tail = "-" + sanitize(currencyLabel(currencyCode)) + "-" + sanitize(date) + ".csv"
        val room = (MAX_FILE_NAME - head.length - tail.length).coerceAtLeast(0)
        return head + sanitize(partyName).take(room) + tail
    }

    /** Owner-approved cap for a suggested file name, in characters. */
    private const val MAX_FILE_NAME = 80

    /** Characters no file system or share sheet accepts become "-"; whitespace and dash runs become one "-". */
    private fun sanitize(raw: String): String =
        raw.trim()
            .replace(Regex("""[/\\:*?"<>|]"""), "-")
            .replace(Regex("""\s+"""), "-")
            .replace(Regex("-{2,}"), "-")
            .trim('-')

    private fun StringBuilder.appendRow(vararg fields: Any) {
        append(fields.joinToString(",") { f -> if (f is Num) f.text.escaped() else guarded(f as String).escaped() }).append("\r\n")
    }

    /** CSV injection guard: a text cell that Excel could read as a formula gets a leading apostrophe. */
    /** A text cell Excel could read as a formula (leading = + - @, tab or CR) gets a leading apostrophe. Numbers never pass through here. */
    fun guarded(t: String): String = if (t.isNotEmpty() && t[0] in "=+-@\t\r") "'" + t else t

    private fun String.escaped(): String =
        if (any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + replace("\"", "\"\"") + "\"" else this
}
