package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.EntryType
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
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
    fun exportAccount(ledger: Ledger, account: AccountKey, from: String? = null, to: String? = null): ByteArray {
        val w = wording(account.side)
        val rows = StringBuilder()
        rows.appendRow("التاريخ", "البيان", "العملة", "المبلغ", w.remaining)

        var entries = ledger.entries.filter { it.account == account }
        if (from != null && to != null) {
            val (opening, _) = ledger.statement(account, from, to)
            rows.appendRow(from, w.remaining, account.currency, "", Minor(opening).display())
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
            rows.appendRow(e.entryDate, label, account.currency, Minor(e.effect).display(), Minor(running).display())
        }
        return BOM + rows.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * All of one party's statements on one side, keyed by currency: one CSV per currency,
     * never a mixed file. Currencies with no entries do not appear.
     */
    fun exportParty(ledger: Ledger, partyId: String, side: Side, from: String? = null, to: String? = null): Map<String, ByteArray> =
        ledger.accounts()
            .filter { it.partyId == partyId && it.side == side }
            .associate { it.currency to exportAccount(ledger, it, from, to) }

    private fun StringBuilder.appendRow(vararg fields: String) {
        append(fields.joinToString(",") { it.escaped() }).append("\r\n")
    }

    private fun String.escaped(): String =
        if (any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + replace("\"", "\"\"") + "\"" else this
}
