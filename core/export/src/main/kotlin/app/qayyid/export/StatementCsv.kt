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
     * "2026-03-09" -> "9/3/2026": the one date shape the app prints, day first, the way the merchant writes it by hand.
     * Every document and every export asks this function, so a statement cannot show one shape on the page and another
     * in the file, and the year is always there: a statement that spans two years has to say which year each row is in.
     * ISO stays the stored form and never reaches a page. Anything that is not an ISO date is returned unchanged, so a
     * label can never turn into a wrong date.
     *
     * Excel reads a text cell like this in the reader's own locale, or as text; the Excel file itself carries a real
     * date cell, so only the CSV and the text file are exposed to that.
     */
    fun dateText(iso: String): String {
        val p = iso.split("-")
        if (p.size != 3) return iso
        val d = p[2].trimStart('0'); val m = p[1].trimStart('0')
        if (d.isEmpty() || m.isEmpty() || d.toIntOrNull() == null || m.toIntOrNull() == null) return iso
        if (p[0].length != 4 || p[0].toIntOrNull() == null) return iso
        return "$d/$m/${p[0]}"
    }

    /**
     * The second line of a statement's bottom block, for a customer who holds money with the shop. It exists so the
     * same money is never printed twice: see [StatementTotals].
     */
    const val WALLET_LABEL = "رصيد المحفظة عنده"

    /** The one source of the D-23 statement wording, shared by CSV, Excel and PDF. */
    data class Wording(val debt: String, val payment: String, val remaining: String)

    fun wording(side: Side) = when (side) {
        Side.RECEIVABLE -> Wording("دين عنده", "دفع لي", "باقي الدين عنده")
        Side.PAYABLE -> Wording("دين له عندي", "ما دفعته له", Unsigned.SUPPLIER_SUMMARY)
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
        /** The merchant's note per entry id. It is the last column; an entry with none, and every other row, leaves the cell empty. */
        notes: Map<String, String> = emptyMap(),
        /** The vocabulary of the book: the business words unless the caller's book has its own. */
        words: StatementWords = Unsigned,
    ): ByteArray {
        // The row labels come from the book's own vocabulary, the same one the closing block already asks: a personal
        // statement cannot say «دين عنده» on a row and «عليه دين» on the line under it.
        val debtLabel = words.debtLabel(account.side)
        val paymentLabel = words.paymentLabel(account.side)
        val currencyName = currencyLabel(account.currency)
        val all = ledger.entries
        // Collected once: asking "is this entry reversed?" per row would make a large statement
        // quadratic (a 30k-row file would compare 900M times).
        val byId = all.associateBy { it.id }
        val reversedIds = HashSet<String>()
        // Only a cancellation dated inside the period counts: a statement that ended before it must not start saying
        // "cancelled" for an entry that was still standing on its last day.
        for (e in all) if (to == null || e.entryDate <= to) e.reversesId?.let { reversedIds.add(it) }
        val periodStart = from
        val periodEnd = to
        val opening =
            if (periodStart != null && periodEnd != null) ledger.statement(account, periodStart, periodEnd).first else 0L

        val rows = StringBuilder()
        rows.appendRow("التاريخ", "البيان", "العملة", Unsigned.DEBT_COLUMN, Unsigned.PAYMENT_COLUMN, Unsigned.BALANCE_COLUMN, Unsigned.BALANCE_WORD_COLUMN, Unsigned.CANCEL_COLUMN, XlsxStatement.NOTE_COLUMN)
        // The rows are ordered here, not by the caller: the running balance is only right in date order, and Ledger.entries
        // keeps insertion order. A stable sort by date keeps the order of entries inside one day as the caller gave it
        // (StatementExport.rowOrder orders the stored rows by date, creation time and reference before they get here).
        // This sort is by the date alone and it is stable, so rows of one day keep the order the caller handed in.
        // Callers must pass rows already in the book's order (app.qayyid.database.entryOrder: date, then when the row was
        // written, then the reference, then the id): the writer does not repeat that comparator, and a caller that does not
        // sort gets date order and nothing finer. Residual for the next cycle: this writer cannot repeat that comparator on
        // the rows it has, because Ledger.Entry carries the date and the id and neither createdAt nor the reference, so
        // carrying createdAt alone would still leave two rows of one day in the order they arrived. The fix is for the
        // domain row to carry both, and then the comparator can sit beside it in core/domain.
        var entries = all.filter { it.account == account }.sortedWith(compareBy { it.entryDate })
        if (periodStart != null && periodEnd != null) {
            rows.appendRow(dateText(periodStart), OPENING_LABEL, currencyName, "", "", Num(amount(Unsigned.magnitude(opening), account.currency)), words.rowWord(account.side, opening) ?: "", "", "")
            entries = entries.filter { it.entryDate >= periodStart && it.entryDate <= periodEnd }
        }

        var running = opening
        for (e in entries) {
            val label = when (e.type) {
                EntryType.DEBT -> debtLabel
                EntryType.PAYMENT -> paymentLabel
                EntryType.REVERSAL -> byId[e.reversesId].let { Unsigned.reversalLabel(it?.type, it?.entryDate?.let(::dateText)) }
            } + if (e.type != EntryType.REVERSAL && e.id in reversedIds) " - ملغى" else ""
            running += e.effect
            // Direction is the column, not a sign: a debt adds to "دين", a payment to "دفعة". A cancellation is neither: its
            // figure sits in its own column "إلغاء" and the label says which entry it cancels. All numbers are positive.
            val isCancel = e.type == EntryType.REVERSAL
            val debtCell = if (!isCancel && e.effect >= 0L) Num(amount(e.effect, account.currency)) else ""
            val payCell = if (!isCancel && e.effect < 0L) Num(amount(Unsigned.magnitude(e.effect), account.currency)) else ""
            val cancelCell = if (isCancel) Num(amount(Unsigned.magnitude(e.effect), account.currency)) else ""
            rows.appendRow(dateText(e.entryDate), label, currencyName, debtCell, payCell, Num(amount(Unsigned.magnitude(running), account.currency)), words.rowWord(account.side, running) ?: "", cancelCell, notes[e.id].orEmpty())
        }
        // The closing line, always: the same block the other three exporters print, so the file that exists to be
        // imported into an accounting program still says what is left on the account. A customer who holds money with the
        // shop gets two lines and neither carries a minus sign; with nothing held it is the one line. A statement whose
        // period holds no rows keeps its opening row and gets this line too, so the file never ends on a number the
        // reader has to interpret.
        for (line in StatementTotals.bottom(running, walletMinor, account.side, words = words))
            rows.appendRow("", line.label, currencyName, "", "", Num(amount(line.minor, account.currency)), line.word ?: "", "", "")
        return BOM + rows.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * All of one party's statements on one side, keyed by currency: one CSV per currency,
     * never a mixed file. Currencies with no entries do not appear.
     */
    fun exportParty(
        ledger: Ledger, partyId: String, side: Side, from: String? = null, to: String? = null,
        currencyLabel: (String) -> String = CurrencyNames::of,
        /** The vocabulary of the book: the business words unless the caller's book has its own. */
        words: StatementWords = Unsigned,
    ): Map<String, ByteArray> =
        ledger.accounts()
            .filter { it.partyId == partyId && it.side == side }
            .associate { it.currency to exportAccount(ledger, it, from, to, currencyLabel, words = words) }

    /** A number cell: written as is (a leading minus is a real sign, not a formula). */
    private class Num(val text: String)

    /**
     * The machine shape of an amount: 1250 minor units -> "12.50", always two decimals, no grouping, "-" for a
     * negative. Never rounds: minor units are integers.
     *
     * Two shapes, deliberately, and one rule for which output gets which. A figure a program reads or sums (this
     * file's cells, the Excel sheet) is this shape: plain, ungrouped, two decimals, no currency, because a thousands
     * comma would force the cell to be quoted and Excel would then read it as text and refuse to sum it. A figure a
     * person reads as prose (the text file, the PDF, a reminder) is the readable shape, `StatementExport.plain` in the
     * app: grouped thousands, the currency's short form after it, and a whole amount with no ".00", because "30,000 ر.ي"
     * reads better than "30000.00 ر.ي" where nothing is summed. The same money, the same currency, two readers, and the
     * two forms must always carry the same number. This paragraph is where that rule is written; the readable shape's
     * comment points here instead of restating it.
     */
    // The app's one amount rule, in its machine shape: no thousands separator, because Excel applies its own grouping
    // to a real number. The rule itself is written once, at app.qayyid.domain.amountText.
    fun amount(units: Long, currency: String): String =
        app.qayyid.domain.amountText(units, app.qayyid.domain.Currencies.exponent(currency), grouped = false)

    /**
     * Suggested file name for one exported statement, the owner's approved pattern:
     * كشف-<party name>-<currency name>-<yyyy-MM-dd>.csv
     * Unsafe characters (/ \ : * ? " < > |) become "-", every run of whitespace or dashes becomes
     * one "-", Arabic is kept as it is, and the whole name is capped at 80 characters (the party
     * name is what gets shortened, so the currency and the date always stay readable).
     *
     * [reserve] is room for what the caller adds to this name afterwards, such as a period suffix
     * or a longer extension. It is taken out of the same 80, so the name the merchant finally sees
     * still fits; the party name is what gives that room up.
     */
    fun fileName(
        partyName: String, currencyCode: String, date: String,
        currencyLabel: (String) -> String = CurrencyNames::of, reserve: Int = 0,
    ): String {
        val head = "كشف-"
        val tail = "-" + sanitize(currencyLabel(currencyCode)) + "-" + sanitize(date) + ".csv"
        val room = (MAX_FILE_NAME - head.length - tail.length - reserve).coerceAtLeast(0)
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
