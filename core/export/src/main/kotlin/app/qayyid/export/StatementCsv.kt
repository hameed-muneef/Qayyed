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
 * A reversal row reads "تصحيح" and an entry that was reversed is marked "ملغى" (design-system terms).
 */
object StatementCsv {

    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    private data class Wording(val debt: String, val payment: String, val remaining: String)

    private fun wording(side: Side) = when (side) {
        Side.RECEIVABLE -> Wording("دين عنده", "دفع لي", "الدين باقي عنده")
        Side.PAYABLE -> Wording("دين له عندي", "ما دفعته له", "الدين باقي له عندي")
    }

    /**
     * One account's statement as CSV bytes. An account is one party, one side and one
     * currency, so every file is single-currency by construction. [from]/[to] (ISO dates)
     * bound the period; when given, an opening-balance row leads, using the remaining wording.
     */
    fun exportAccount(ledger: Ledger, account: AccountKey, from: String? = null, to: String? = null, currencyLabel: (String) -> String = { it }): ByteArray {
        val w = wording(account.side)
        val rows = StringBuilder()
        rows.appendRow("التاريخ", "البيان", "العملة", "المبلغ", w.remaining)

        var entries = ledger.entries.filter { it.account == account }
        if (from != null && to != null) {
            val (opening, _) = ledger.statement(account, from, to)
            rows.appendRow(from, w.remaining, currencyLabel(account.currency), "", Num(amount(opening)))
            entries = entries.filter { it.entryDate >= from && it.entryDate <= to }
        }

        var running = if (from != null && to != null) ledger.statement(account, from, to).first else 0L
        for (e in entries) {
            val label = when (e.type) {
                EntryType.DEBT -> w.debt
                EntryType.PAYMENT -> w.payment
                EntryType.REVERSAL -> "تصحيح"
            } + if (e.type != EntryType.REVERSAL && ledger.isReversed(e.id)) " - ملغى" else ""
            running += e.effect
            rows.appendRow(e.entryDate, label, currencyLabel(account.currency), Num(amount(e.effect)), Num(amount(running)))
        }
        return BOM + rows.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * All of one party's statements on one side, keyed by currency: one CSV per currency,
     * never a mixed file. Currencies with no entries do not appear.
     */
    fun exportParty(ledger: Ledger, partyId: String, side: Side, from: String? = null, to: String? = null, currencyLabel: (String) -> String = { it }): Map<String, ByteArray> =
        ledger.accounts()
            .filter { it.partyId == partyId && it.side == side }
            .associate { it.currency to exportAccount(ledger, it, from, to, currencyLabel) }

    /** A number cell: written as is (a leading minus is a real sign, not a formula). */
    private class Num(val text: String)

    /** 1250 minor units -> "12.50"; always two decimals, thousands separators, "-" for negative. Never rounds: minor units are integers. */
    internal fun amount(units: Long): String {
        val neg = units < 0
        val whole = if (neg) -(units / 100) else units / 100
        val frac = if (neg) -(units % 100) else units % 100
        val g = whole.toString().reversed().chunked(3).joinToString(",").reversed()
        return (if (neg) "-" else "") + g + "." + frac.toString().padStart(2, '0')
    }

    private fun StringBuilder.appendRow(vararg fields: Any) {
        append(fields.joinToString(",") { f -> if (f is Num) f.text.escaped() else guarded(f as String).escaped() }).append("\r\n")
    }

    /** CSV injection guard: a text cell that Excel could read as a formula gets a leading apostrophe. */
    private fun guarded(t: String): String = if (t.isNotEmpty() && t[0] in "=+-@\t\r") "'" + t else t

    private fun String.escaped(): String =
        if (any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + replace("\"", "\"\"") + "\"" else this
}
