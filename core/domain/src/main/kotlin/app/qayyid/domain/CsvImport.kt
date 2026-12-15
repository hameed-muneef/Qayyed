package app.qayyid.domain

/**
 * Reading a book out of a CSV file, so a merchant with his accounts already in Excel does not retype them.
 *
 * Pure: no file, no Android, no database. The caller picks the file, this decides what each row says, and the screen shows the
 * result before anything is written - which is the only order that is safe, because an import that writes as it reads cannot be
 * undone by the person who spotted the mistake in row 300.
 *
 * What it accepts, and why each one is a real file rather than a nicety:
 * - a header row in Arabic or English, matched through the app's own normalisation, so «الاسم» and "name" are the same column and
 *   a missing one is named rather than guessed. A file with no recognisable header is read in the app's own column order and
 *   says so, instead of silently importing the wrong column as money.
 * - RFC 4180 quoting: a note with a comma, a quote or a line break inside it is one field, because a merchant's note is prose.
 * - a byte-order mark, CRLF line ends, and Arabic-Indic digits: all three arrive from Excel on a Windows phone.
 * - amounts through [BookSearch.amountOf], so "1,250.00" and "١٢٥٠" mean what the search already means by them, at the currency's
 *   own decimals. Dates through [BookSearch.dateOf], so both shapes the app prints are read.
 *
 * What it refuses, per row and without stopping the file: a row with no name, an amount that is not a number, a date that is not
 * a date, a currency the app does not know, and a side or a type it cannot place. Every refusal carries its line number, and the
 * rest of the file is still read: one bad row in three hundred must not throw the other two hundred and ninety-nine away.
 */
object CsvImport {
    /** Why one row cannot be imported. [NO_NAME] and the rest are shown per row; nothing is written for any of them. */
    enum class Problem { NO_NAME, NO_AMOUNT, BAD_AMOUNT, BAD_DATE, UNKNOWN_CURRENCY, UNKNOWN_SIDE, UNKNOWN_TYPE, NO_COLUMNS }

    /** One row as the file said it. [amountMinor] and [date] are null exactly when [problem] says why. */
    class Row(
        /** 1-based line in the file, counting the header: what the merchant sees in Excel. */
        val line: Int,
        val name: String,
        val phone: String?,
        val side: Side?,
        val isDebt: Boolean?,
        val currency: String,
        val amountMinor: Long?,
        /** ISO date, or null when the row's date could not be read. */
        val date: String?,
        val note: String?,
        val problem: Problem?,
    ) {
        val ok: Boolean get() = problem == null
    }

    /** The whole file: its rows in file order, and whether a header was recognised or the default order was assumed. */
    class File(val rows: List<Row>, val headerUsed: Boolean, val problem: Problem? = null) {
        val ok: List<Row> get() = rows.filter { it.ok }
        val bad: List<Row> get() = rows.filterNot { it.ok }
        val isEmpty: Boolean get() = rows.isEmpty() && problem == null
    }

    /** The columns the app reads, in the order it assumes when the file has no header. */
    private val NAME = listOf("الاسم", "اسم", "name", "party", "customer", "supplier", "الطرف", "العميل", "المورد")
    private val PHONE = listOf("الهاتف", "الجوال", "الرقم", "phone", "mobile", "number")
    private val SIDE = listOf("النوع", "الجهة", "side", "type", "role")
    private val KIND = listOf("الحركة", "نوع الحركة", "kind", "entry", "movement")
    private val CURRENCY = listOf("العملة", "currency", "curr")
    private val AMOUNT = listOf("المبلغ", "amount", "value")
    private val DATE = listOf("التاريخ", "date")
    private val NOTE = listOf("ملاحظة", "الملاحظة", "البيان", "note", "description", "memo")

    /** The default order, used only when no header is recognised, and said out loud in [File.headerUsed]. */
    private val DEFAULT_ORDER = listOf("name", "phone", "side", "currency", "amount", "date", "note")

    fun parse(text: String): File {
        val cells = readRows(text)
        if (cells.isEmpty()) return File(emptyList(), headerUsed = false)
        val header = matchHeader(cells.first())
        val headerUsed = header != null
        val map = header ?: DEFAULT_ORDER.withIndex().associate { (i, key) -> key to i }
        val body = if (headerUsed) cells.drop(1) else cells
        val rows = ArrayList<Row>(body.size)
        // Line numbers count the header, so they match what Excel shows. A quoted field with a line break inside it is still ONE
        // row here; its number is the line the row started on.
        var line = if (headerUsed) 2 else 1
        for (r in body) {
            if (r.all { it.isBlank() }) { line++; continue }
            rows += row(line, r, map)
            line++
        }
        return File(rows, headerUsed)
    }

    private fun row(line: Int, cells: List<String>, map: Map<String, Int>): Row {
        fun cell(key: String): String = map[key]?.let { cells.getOrNull(it) }?.trim().orEmpty()
        val name = cell("name")
        val phone = cell("phone").ifEmpty { null }
        val currency = cell("currency").uppercase()
        val note = cell("note").ifEmpty { null }
        val amountText = cell("amount")
        val dateText = cell("date")
        val side = sideOf(cell("side"))
        val kind = kindOf(cell("kind"))
        val amount = amountOf(amountText, currency)
        val date = BookSearch.dateOf(dateText)

        // The first thing wrong is what the row is told: a row with no name is not helped by also being told its amount is odd.
        val problem = when {
            name.isBlank() -> Problem.NO_NAME
            map.isEmpty() -> Problem.NO_COLUMNS
            currency.isBlank() || !Currencies.isKnown(currency) -> Problem.UNKNOWN_CURRENCY
            amountText.isBlank() -> Problem.NO_AMOUNT
            amount == null -> Problem.BAD_AMOUNT
            dateText.isBlank() -> Problem.BAD_DATE
            date == null -> Problem.BAD_DATE
            side == null -> Problem.UNKNOWN_SIDE
            kind == null -> Problem.UNKNOWN_TYPE
            else -> null
        }
        return Row(line, name, phone, side, kind, currency, amount, date, note, problem)
    }

    /**
     * The amount as the app already reads one: [BookSearch.amountOf] against the row's currency, so the decimals are that
     * currency's own and a thousands separator is not part of the number. Null when the text is not a number at all, or when the
     * currency is unknown (its decimals are then a guess, and a guessed decimal is a wrong amount).
     */
    private fun amountOf(text: String, currency: String): Long? {
        if (text.isBlank() || currency.isBlank() || !Currencies.isKnown(currency)) return null
        val q = BookSearch.parse(text)
        return BookSearch.amountOf(q, Currencies.exponent(currency))
    }

    /** Which side the row is on, in the words the app itself uses on both books, or null when the cell says neither. */
    private fun sideOf(text: String): Side? {
        val t = PersonSearch.normalize(text)
        // Both sides of every comparison go through the app's own normalisation: it folds the ta marbuta and the alef forms, so a
        // word typed with one spelling in the file must not be read differently from the same word written here.
        fun any(words: List<String>) = words.map(PersonSearch::normalize).toSet()
        return when {
            t.isEmpty() -> Side.RECEIVABLE // the common case: a file of customers, with the column left empty
            t in any(listOf("عميل", "العملاء", "customer", "customers", "عليه دين", "دين عنده", "receivable", "debt")) -> Side.RECEIVABLE
            t in any(listOf("مورد", "الموردون", "supplier", "suppliers", "له دين", "دين له عندي", "payable")) -> Side.PAYABLE
            else -> null
        }
    }

    /** Debt or payment, in the app's words and the file's. Null when the cell is neither, which is a refusal rather than a guess. */
    private fun kindOf(text: String): Boolean? {
        val t = PersonSearch.normalize(text)
        fun any(words: List<String>) = words.map(PersonSearch::normalize).toSet()
        return when {
            t.isEmpty() -> true // a book of debts: the ordinary file
            t in any(listOf("دين", "مديونية", "debt", "debts", "عليه دين")) -> true
            t in any(listOf("دفعة", "سداد", "payment", "payments", "دفع")) -> false
            else -> null
        }
    }

    /** Which known column each cell of the first row is, or null when the first row is not a header at all. */
    private fun matchHeader(first: List<String>): Map<String, Int>? {
        val map = HashMap<String, Int>()
        first.forEachIndexed { i, raw ->
            val t = PersonSearch.normalize(raw)
            val key = when {
                t in NAME.map(PersonSearch::normalize) -> "name"
                t in PHONE.map(PersonSearch::normalize) -> "phone"
                t in SIDE.map(PersonSearch::normalize) -> "side"
                t in KIND.map(PersonSearch::normalize) -> "kind"
                t in CURRENCY.map(PersonSearch::normalize) -> "currency"
                t in AMOUNT.map(PersonSearch::normalize) -> "amount"
                t in DATE.map(PersonSearch::normalize) -> "date"
                t in NOTE.map(PersonSearch::normalize) -> "note"
                else -> null
            }
            // The first match wins: a file that repeats a column is read by its first one rather than by whichever came last.
            if (key != null && key !in map) map[key] = i
        }
        return if (map.containsKey("name") && map.containsKey("amount")) map else null
    }

    /**
     * The file as rows of cells: RFC 4180, with quotes around a field that holds a comma, a quote or a line break, a doubled
     * quote inside a quoted field, CRLF or LF line ends, and a leading byte-order mark removed. A quoted field that is never
     * closed takes the rest of the file, which is what Excel writes for a broken export and what a reader must not turn into
     * hundreds of nonsense rows.
     */
    internal fun readRows(text: String): List<List<String>> {
        val clean = text.removePrefix("\uFEFF")
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < clean.length) {
            val c = clean[i]
            if (quoted) {
                when {
                    c == '"' && i + 1 < clean.length && clean[i + 1] == '"' -> { field.append('"'); i++ }
                    c == '"' -> quoted = false
                    else -> field.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true
                    ',' -> { row.add(field.toString()); field.clear() }
                    '\r' -> { /* the \n after it ends the row; a lone \r is not a line end here */ }
                    '\n' -> { row.add(field.toString()); field.clear(); rows.add(row); row = ArrayList() }
                    else -> field.append(c)
                }
            }
            i++
        }
        // The last row, when the file does not end with a line break.
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows.filterNot { r -> r.size == 1 && r[0].isBlank() }
    }
}
