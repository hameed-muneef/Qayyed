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
 * customer debt "دين عنده", customer payment "دفع لي", customer remaining "الدين باقي عنده";
 * supplier debt "دين له عندي", supplier payment "ما دفعته له", supplier remaining "الدين باقي له عندي".
 * A reversal row reads "إلغاء قيد" and an entry that was reversed is marked "ملغى" (design-system terms).
 */
object StatementCsv {

    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    /**
     * Label for the opening row of a period statement: the balance carried in from before the period, the first row of
     * the table with its amount in the running-balance column (chosen for the owner, December 2026, in these words).
     */
    const val OPENING_LABEL = "رصيد سابق"

    /** The one source of the D-23 statement wording, shared by CSV, Excel and PDF. */
    data class Wording(val debt: String, val payment: String, val remaining: String)

    fun wording(side: Side) = when (side) {
        Side.RECEIVABLE -> Wording("دين عنده", "دفع لي", "الدين باقي عنده")
        Side.PAYABLE -> Wording("دين له عندي", "ما دفعته له", "الدين باقي له عندي")
    }

    /**
     * One account's statement as CSV bytes. An account is one party, one side and one
     * currency, so every file is single-currency by construction. [from]/[to] (ISO dates)
     * bound the period; when given, an opening-balance row labelled "رصيد سابق" leads, carrying the balance before the
     * period in the running-balance column and nothing in the amount column.
     */
    fun exportAccount(
        ledger: Ledger, account: AccountKey, from: String? = null, to: String? = null,
        currencyLabel: (String) -> String = CurrencyNames::of,
    ): ByteArray {
        val w = wording(account.side)
        val currencyName = currencyLabel(account.currency)
        val all = ledger.entries
        // Collected once: asking "is this entry reversed?" per row would make a large statement
        // quadratic (a 30k-row file would compare 900M times).
        val reversedIds = HashSet<String>()
        for (e in all) e.reversesId?.let { reversedIds.add(it) }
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
    private fun guarded(t: String): String = if (t.isNotEmpty() && t[0] in "=+-@\t\r") "'" + t else t

    private fun String.escaped(): String =
        if (any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + replace("\"", "\"\"") + "\"" else this
}
