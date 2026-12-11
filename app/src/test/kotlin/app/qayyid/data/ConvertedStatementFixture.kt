package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream

/**
 * One customer, three currencies, one of them with no rate typed.
 *
 * YER: 1,000 owed and 400 paid, so 600 stands. USD: 100 owed and 20 paid, so 80 stands.
 * SAR: 50 owed, and the person typed no rate for it. The base currency is YER and 1 USD is typed as 530 YER.
 *
 * The three figures in the real table are 600.00, 80 and 50.00. Adding them would give 730.00, which is not money in
 * any currency: that is the number no document may print, and the tests look for it by name.
 *
 * Every amount here is a debt or a payment that does not overpay, so no customer holds money with the shop and the closing
 * block is the single line the statement has always printed.
 */
object ConvertedStatementFixture {
    const val PARTY = "ali"
    const val TODAY = "2026-12-08"
    const val BASE = "YER"
    val CURRENCIES = listOf("YER", "USD", "SAR")

    /** 1 USD = 530 YER. SAR is deliberately absent: it is the currency with no rate typed. */
    val RATES: Map<String, Long> = mapOf("USD" to 530_000_000L)

    private fun party() = PartyEntity(PARTY, "علي محمد", null, true, false, null, 1L)

    private fun entry(id: String, type: String, amountMinor: Long, date: String, currency: String) =
        LedgerEntryEntity(id, "R-$id", type, PARTY, Side.RECEIVABLE.name, currency, amountMinor,
            if (type == "PAYMENT") -amountMinor else amountMinor, date, null, null, 1L, null, null, "t", "")

    val ENTRIES: List<LedgerEntryEntity> = listOf(
        entry("d1", "DEBT", 100_000L, "2026-11-01", "YER"),
        entry("d2", "DEBT", 10_000L, "2026-11-02", "USD"),
        entry("d3", "DEBT", 5_000L, "2026-11-03", "SAR"),
        entry("p1", "PAYMENT", 40_000L, "2026-11-05", "YER"),
        entry("p2", "PAYMENT", 2_000L, "2026-11-06", "USD"),
    )

    val SNAP = Snapshot(null, CURRENCIES, listOf(party()), ENTRIES)

    // What the document must say, worked out by hand from the rows above (minor units of the display currency, YER).
    const val YER_OWED = 60_000L
    const val USD_OWED = 8_000L
    const val SAR_OWED = 5_000L
    const val THE_SUM_THAT_IS_NOT_MONEY = YER_OWED + USD_OWED + SAR_OWED // 73,000 minor = 730.00
    const val CONVERTED_DEBTS = 5_400_000L // 1,000 + 100 x 530
    const val CONVERTED_PAYMENTS = 1_100_000L // 400 + 20 x 530
    const val CONVERTED_TOTAL = 4_300_000L // 600 + 80 x 530

    fun document() = StatementExport.convertedDocument(SNAP, PARTY, Side.RECEIVABLE, CURRENCIES, BASE, RATES, TODAY, null)!!

    /**
     * The same book with a rate typed for every currency, so nothing is left out of the estimate.
     *
     * It is what separates the two closing lines: with a currency missing the total is partial and states no direction (see
     * [PARTIAL_CLOSING]); with every currency converted it is the whole account and closes in the book's own words, exactly
     * as every other statement does.
     */
    val RATES_ALL: Map<String, Long> = RATES + mapOf("SAR" to 300_000_000L)

    fun documentAllRates() = StatementExport.convertedDocument(SNAP, PARTY, Side.RECEIVABLE, CURRENCIES, BASE, RATES_ALL, TODAY, null)!!

    /**
     * The label the closing line of this fixture's estimate carries. This fixture has a currency with no rate typed, so the
     * converted total is a sum of what could be converted and states no direction: it says so in the app's own words.
     */
    val PARTIAL_CLOSING = app.qayyid.S.noRateTail

    // ---- the CSV, read the way a reader's tool reads it: by label, not by position ----

    fun csvRows(): List<List<String>> =
        StatementExport.csvOneCurrency(SNAP, PARTY, Side.RECEIVABLE, CURRENCIES, BASE, RATES, TODAY)!!.bytes
            .toString(Charsets.UTF_8).removePrefix("\uFEFF").split("\r\n").filter { it.isNotBlank() }.map { it.split(",") }

    /** The three-cell rows of table one, one per currency, without its header row. */
    fun csvRealRows(): List<List<String>> = csvRows().filter { it.size == 3 && it[0] != "العملة" }

    /** The nine-cell rows of table two: the converted rows, then the totals and the closing block. */
    fun csvConvertedRows(): List<List<String>> {
        val all = csvRows()
        val header = all.indexOfFirst { it.size == 9 && it[0] == "التاريخ" }
        return all.drop(header + 1).takeWhile { it.size == 9 }
    }

    fun csvNoRateLines(): List<String> =
        csvRows().filter { it.size == 1 && it[0].startsWith(app.qayyid.S.oneCurrencyMissing) }.map { it[0] }

    fun csvRatesLine(): String = csvRows().last { it.size == 1 && it[0].startsWith(app.qayyid.S.statementRatesOn) }[0]

    // ---- the Excel sheet, read cell by cell ----

    fun sheet(): String {
        var out = ""
        ZipInputStream(ByteArrayInputStream(StatementExport.xlsxOneCurrency(SNAP, PARTY, Side.RECEIVABLE, CURRENCIES, BASE, RATES, TODAY)!!.bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; val t = String(z.readBytes(), Charsets.UTF_8); if (e.name == "xl/worksheets/sheet1.xml") out = t }
        }
        return out
    }

    fun xlsxRows(): List<String> =
        Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet()).map { it.value }.toList()

    /** A cell's text: the cached value after a formula, the plain value, or an inline string. */
    fun xlsxValue(row: String, col: String): String? =
        Regex("""<c r="$col\d+"[^>]*>(?:<f>[^<]*</f>)?(?:<v>([^<]*)</v>|<is><t[^>]*>([^<]*)</t></is>)""").find(row)
            ?.let { it.groupValues[1] + it.groupValues[2] }

    /** The three-cell rows of table one on the sheet: those between its header and the estimate's title. */
    fun xlsxRealRows(): List<String> {
        val all = xlsxRows()
        val header = all.indexOfFirst { it.contains(">البيان<") && !it.contains(">إلغاء<") }
        return all.drop(header + 1).takeWhile { it.contains("<v>") }
    }

    fun xlsxConvertedHeader(): Int = xlsxRows().indexOfFirst { it.contains(">البيان<") && it.contains(">إلغاء<") }

    /** The converted rows: those between the converted table's header and its first total line. */
    fun xlsxDataRows(): List<String> {
        val all = xlsxRows()
        return all.drop(xlsxConvertedHeader() + 1).takeWhile { !it.contains(">إجمالي ") }
    }

    /**
     * The last sheet row that states [label]. The last, not the only: the real table states "what is still owed" once per
     * currency, and the line that closes the estimate is the final one.
     */
    fun xlsxRowWith(label: String): String =
        xlsxRows().lastOrNull { it.contains(">$label<") } ?: error("no row for \"$label\"")

    // ---- the page, as the exact strings its renderer hands to the table ----

    fun pdf() = app.qayyid.export.StatementConverted.pdfCells(document()) { minor, currency -> StatementPdf.money(minor, currency) }

    /** "54,000" and "54000" are the same figure in two shapes; this reads either. */
    fun minor(text: String): Long = BigDecimal(text.replace(",", "").trim()).movePointRight(2).longValueExact()
}
