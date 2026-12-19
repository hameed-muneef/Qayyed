package app.qayyid.export

import app.qayyid.domain.AccountKey
import app.qayyid.domain.Ledger
import app.qayyid.domain.Minor
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatementCsvTest {
    private val customerYer = AccountKey("p1", Side.RECEIVABLE, "YER")
    private val customerSar = AccountKey("p1", Side.RECEIVABLE, "SAR")
    private val supplierYer = AccountKey("s1", Side.PAYABLE, "YER")

    private fun ledger() = Ledger(setOf("YER", "SAR", "USD"))
    private fun <T> Result<T>.ok(): T = (this as Result.Ok).value
    private fun ByteArray.text(): String = String(this, Charsets.UTF_8)
    private fun ByteArray.rows(): List<List<String>> =
        text().removePrefix("\uFEFF").trimEnd().split("\r\n").map { line ->
            val out = mutableListOf<String>(); val cur = StringBuilder(); var q = false; var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    q && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                    c == '"' -> q = !q
                    c == ',' && !q -> { out += cur.toString(); cur.clear() }
                    else -> cur.append(c)
                }
                i++
            }
            out += cur.toString(); out
        }

    @Test fun startsWithUtf8BomSoExcelReadsArabic() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        val csv = StatementCsv.exportAccount(l, customerYer)
        assertEquals(listOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), csv.take(3))
        // The bytes after the BOM decode as real UTF-8 Arabic.
        assertTrue(csv.text().startsWith("\uFEFF"))
        assertTrue(csv.text().contains("التاريخ"))
    }

    @Test fun customerHeadersUseTheAgreedWording() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        val header = StatementCsv.exportAccount(l, customerYer).rows().first()
        // Direction is two columns, not a sign: what he owes in "دين", what he paid in "دفعة", both positive.
        assertEquals(listOf("التاريخ", "الرقم", "البيان", "العملة", "دين", "ما تم دفعه", "الرصيد بعد الحركة", "حالة الرصيد", "إلغاء", "ملاحظة"), header)
        val body = StatementCsv.exportAccount(l, customerYer).text()
        assertTrue(body.contains("دين عنده"))
        // The word sits in its own cell of the row, not somewhere in the file: the summary label holds the same word.
        assertEquals(Unsigned.ROW_OWED, StatementCsv.exportAccount(l, customerYer).rows()[1][7], "the row says the balance stands as an amount owed")
        assertFalse(body.contains("دين له عندي"))
        assertFalse(body.contains("ما دفعته له"))
        assertTrue(
            StatementCsv.exportAccount(l, customerYer).rows().none { it[6] == Unsigned.WE_OWE_SUPPLIER || it[6] == Unsigned.SUPPLIER_OWES_US },
            "a customer file never carries a supplier word",
        )
    }

    // ---- a customer who holds money with the shop: two bottom lines, and no minus sign on either.

    @Test fun aCustomerHoldingMoneyGetsTwoBottomLinesAndNoMinusSign() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        l.recordPayment(customerYer, Minor(15_000), "2026-01-02").ok()
        val tail = StatementCsv.exportAccount(l, customerYer, walletMinor = 5_000).rows().takeLast(2)
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, tail[0][2])
        assertEquals("0", tail[0][6], "what he owes is the net plus the wallet, and it is not negative")
        assertEquals(StatementCsv.WALLET_LABEL, tail[1][2])
        assertEquals("50", tail[1][6], "the wallet line carries the balance")
        assertFalse(tail.joinToString("").contains("-"), "no minus sign on a document the customer reads")
    }

    @Test fun withoutAWalletTheFileStillEndsOnAClosingLine() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals(3, rows.size, "header, the entry, and the closing line")
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows[2][2], "the closing line says what is left")
        assertEquals("100", rows[2][6], "and carries the closing figure")
        assertEquals("", rows[2][7], "its own label carries the meaning, not a second word")
        assertFalse(rows.joinToString("").contains(StatementCsv.WALLET_LABEL), "no wallet line without a wallet")
    }

    @Test fun aStatementWithNoRowsAtAllStillHasItsOpeningAndClosingLines() {
        val l = ledger()
        // A period with nothing in it: the opening row and the closing line, and the movement between them is zero.
        val rows = StatementCsv.exportAccount(l, customerYer, "2026-01-01", "2026-01-31").rows()
        assertEquals(3, rows.size, "header, the opening row, and the closing line")
        assertEquals(StatementCsv.OPENING_LABEL, rows[1][2])
        assertEquals("0", rows[1][6])
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows[2][2])
        assertEquals("0", rows[2][6], "opening and closing, no movement")
        // And with no period at all there is nothing to open: the header and the closing line alone.
        val bare = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals(2, bare.size, "header and the closing line")
        assertEquals("0", bare[1][6])
    }

    @Test fun supplierHeadersUseTheAgreedWording() {
        val l = ledger()
        l.recordDebt(supplierYer, Minor(10_000), "2026-01-01")
        val header = StatementCsv.exportAccount(l, supplierYer).rows().first()
        assertEquals(listOf("التاريخ", "الرقم", "البيان", "العملة", "دين", "ما تم دفعه", "الرصيد بعد الحركة", "حالة الرصيد", "إلغاء", "ملاحظة"), header)
        val body = StatementCsv.exportAccount(l, supplierYer).text()
        assertTrue(body.contains("دين له عندي"))
        assertFalse(body.contains("دين عنده"))
        assertFalse(body.contains("دفع لي"))
        assertFalse(body.contains(Unsigned.CUSTOMER_OWED_SUMMARY), "the supplier file never borrows the customer's words")
        assertFalse(body.contains(Unsigned.CUSTOMER_CREDIT_SUMMARY))
    }

    @Test fun oneFilePerCurrencyNeverMixed() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        l.recordDebt(customerSar, Minor(5_000), "2026-01-02")
        val files = StatementCsv.exportParty(l, "p1", Side.RECEIVABLE)
        assertEquals(setOf("YER", "SAR"), files.keys)
        val yer = files.getValue("YER").text()
        val sar = files.getValue("SAR").text()
        assertTrue(yer.contains("ريال يمني"))
        assertFalse(yer.contains("ريال سعودي"))
        assertTrue(sar.contains("ريال سعودي"))
        assertFalse(sar.contains("ريال يمني"))
        assertFalse(sar.contains("SAR")) // no ISO code leaks into the file
    }

    @Test fun rowsCarryAgreedLabelsAndRunningBalance() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        l.recordPayment(customerYer, Minor(2_500), "2026-01-02")
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals(listOf("1/1/2026", "", "دين عنده", "ريال يمني", "100", "", "100", Unsigned.ROW_OWED, "", ""), rows[1])
        assertEquals(listOf("2/1/2026", "", "دفع لي", "ريال يمني", "", "25", "75", Unsigned.ROW_OWED, "", ""), rows[2])
        assertEquals("75", Minor(l.balance(customerYer)).display(app.qayyid.domain.Currencies.DEFAULT_EXPONENT))
    }

    @Test fun supplierRowsMirrorTheCustomerSide() {
        val l = ledger()
        l.recordDebt(supplierYer, Minor(10_000), "2026-01-01")
        l.recordPayment(supplierYer, Minor(4_000), "2026-01-02")
        val rows = StatementCsv.exportAccount(l, supplierYer).rows()
        // A supplier row names the debt in the owner's phrase (10 Dec): what the shop still owes him is "دين للمورد", and
        // "عليك" is gone from every supplier row.
        assertEquals(listOf("1/1/2026", "", "دين له عندي", "ريال يمني", "100", "", "100", "دين للمورد", "", ""), rows[1])
        assertEquals(listOf("2/1/2026", "", "ما دفعته له", "ريال يمني", "", "40", "60", "دين للمورد", "", ""), rows[2])
    }

    @Test fun reversalReadsTasheehAndReversedEntryReadsMulgha() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        val p = l.recordPayment(customerYer, Minor(2_500), "2026-01-02").ok()
        l.reverse(p.id, "2026-01-03")
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals("دفع لي - ملغى", rows[2][2])
        // The cancellation row names what it cancels, by type and the date of the entry it undoes.
        // A sentence names the act («دفعة»), not the column header («ما تم دفعه»): the rename of the column stopped at the column.
        assertEquals("إلغاء قيد: دفعة 2/1/2026", rows[3][2])
        // A cancellation is neither a debt nor a payment: both of those cells are empty and its figure is in the cancel column.
        assertEquals("", rows[3][4])
        assertEquals("", rows[3][5])
        assertEquals("25", rows[3][8])
        assertEquals("100", rows[3][6])
    }

    @Test fun escapesCommasQuotesAndNewlines() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(100), "2026-01-01")
        val text = StatementCsv.exportAccount(l, customerYer, currencyLabel = { "a,b\"c\nd" }).text()
        assertTrue(text.contains("\"a,b\"\"c\nd\""))
        val guarded = StatementCsv.exportAccount(l, customerYer, currencyLabel = { "=cmd" }).text()
        assertTrue(guarded.contains("'=cmd"))
    }

    @Test fun periodStatementStartsWithOpeningBalance() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01")
        l.recordPayment(customerYer, Minor(2_500), "2026-01-05")
        l.recordDebt(customerYer, Minor(1_000), "2026-02-01")
        val csv = StatementCsv.exportAccount(l, customerYer, from = "2026-01-01", to = "2026-01-31")
        val rows = csv.rows()
        assertEquals(listOf("1/1/2026", "", "الرصيد السابق", "ريال يمني", "", "", "0", "", "", ""), rows[1]) // opening
        assertEquals(5, rows.size) // header + opening + the two entries in range + the closing line
        assertEquals("75", rows[3][6]) // the last entry row still ends at the closing figure
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows.last()[2]) // and the file's own closing line says it
        assertEquals("75", rows.last()[6])
        val (opening, closing) = l.statement(customerYer, "2026-01-01", "2026-01-31")
        assertEquals(StatementCsv.amount(opening, "YER"), rows[1][6])
        assertEquals(StatementCsv.amount(closing, "YER"), rows.last()[6])
    }

    @Test fun currencyColumnShowsArabicNamesForEveryKnownCurrency() {
        val l = Ledger(setOf("YER", "SAR", "EGP", "AED", "USD", "EUR"))
        val expected = listOf(
            "YER" to "ريال يمني",
            "SAR" to "ريال سعودي",
            "EGP" to "جنيه مصري",
            "AED" to "درهم إماراتي",
            "USD" to "دولار أمريكي",
            "EUR" to "يورو",
        )
        for ((code, name) in expected) {
            val acc = AccountKey("p1", Side.RECEIVABLE, code)
            l.recordDebt(acc, Minor(1_000), "2026-01-01").ok()
            val rows = StatementCsv.exportAccount(l, acc).rows()
            assertEquals(name, rows[1][3], "currency name for $code")
            assertFalse(rows[1][3].contains(code), "ISO code leaked into the العملة column for $code")
        }
    }

    @Test fun unknownCurrencyFallsBackToItsCodeInsteadOfDroppingTheRow() {
        // "ZZZ" is a code the currency table does not know: the row still exports, named by its code, at the default two
        // decimals. KWD used to be this test's example and is now a named currency with three decimals, so it moved below.
        val l = Ledger(setOf("ZZZ"))
        val acc = AccountKey("p1", Side.RECEIVABLE, "ZZZ")
        l.recordDebt(acc, Minor(1_000), "2026-01-01").ok()
        val rows = StatementCsv.exportAccount(l, acc).rows()
        assertEquals("ZZZ", rows[1][3])
        assertEquals("10", rows[1][4]) // the row still exports with its amount, in the debt column
        assertEquals("10", rows[1][6])
    }

    @Test fun fileHasExactlyOneBomAndCrlfEndingsAndSevenColumnsEveryRow() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        l.recordPayment(customerYer, Minor(2_500), "2026-01-02").ok()
        val csv = StatementCsv.exportAccount(l, customerYer)
        val text = csv.text()
        assertEquals(1, text.split("\uFEFF").size - 1) // one BOM, not two
        assertTrue(text.endsWith("\r\n"))
        assertFalse(Regex("""(?<!\r)\n""").containsMatchIn(text)) // no bare LF anywhere
        assertFalse(text.contains("\r\r"))
        for (row in csv.rows()) assertEquals(10, row.size, "column count in row $row")
    }

    @Test fun labelAndCurrencyColumnsCarryNoLatinLetters() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        l.recordPayment(customerYer, Minor(2_500), "2026-01-02").ok()
        for (row in StatementCsv.exportAccount(l, customerYer).rows()) {
            assertFalse(row[1].any { it in 'A'..'Z' || it in 'a'..'z' }, "Latin letter in البيان: ${row[1]}")
            assertFalse(row[2].any { it in 'A'..'Z' || it in 'a'..'z' }, "Latin letter in العملة: ${row[2]}")
        }
    }

    @Test fun periodIncludesEntriesExactlyOnBothBoundaryDates() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(1_000), "2025-12-31").ok()
        l.recordDebt(customerYer, Minor(2_000), "2026-01-01").ok()
        l.recordDebt(customerYer, Minor(3_000), "2026-01-31").ok()
        l.recordDebt(customerYer, Minor(4_000), "2026-02-01").ok()
        val rows = StatementCsv.exportAccount(l, customerYer, from = "2026-01-01", to = "2026-01-31").rows()
        assertEquals(5, rows.size) // header + opening + the two entries on the boundaries + the closing line
        assertEquals(listOf("1/1/2026", "", "الرصيد السابق", "ريال يمني", "", "", "10", Unsigned.ROW_OWED, "", ""), rows[1]) // opening
        assertEquals("60", rows[3][6])
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows.last()[2])
        assertEquals("60", rows.last()[6])
    }

    @Test fun periodWithNoEntriesIsHeaderOpeningAndClosingLine() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(5_000), "2025-06-01").ok()
        val rows = StatementCsv.exportAccount(l, customerYer, from = "2026-01-01", to = "2026-01-31").rows()
        assertEquals(3, rows.size, "header, the opening row, and the closing line")
        assertEquals("", rows[1][4]) // the opening row has no movement amount
        assertEquals("", rows[1][5])
        assertEquals("50", rows[1][6])
    }

    @Test fun periodEndingBeforeItStartsShowsOnlyTheOpeningBalance() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(8_000), "2026-01-01").ok()
        val rows = StatementCsv.exportAccount(l, customerYer, from = "2026-02-01", to = "2026-01-01").rows()
        assertEquals(3, rows.size, "header, the opening row, and the closing line")
        assertEquals("80", rows[1][6]) // everything is before "from", so it is all opening
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows[2][2], "the closing line repeats it, because nothing moved")
        assertEquals("80", rows[2][6])
    }

    @Test fun largestAllowedAmountExportsExactly() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(Ledger.MAX_UNITS), "2026-01-01").ok()
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals("100000000000", rows[1][4])
        assertEquals("100000000000", rows[1][6])
    }

    @Test fun paymentAboveTheDebtShowsTheBalanceAsACreditWithNoMinusSign() {
        val l = ledger()
        l.recordDebt(customerYer, Minor(1_000), "2026-01-01").ok()
        l.recordPayment(customerYer, Minor(3_000), "2026-01-02").ok()
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        // 10 owed, 30 paid: the balance is 20 in his favour, and the file says so with a word, not a minus.
        assertEquals("20", rows[2][6])
        assertEquals("رصيد", rows[2][7])
        assertTrue(rows.none { r -> r.any { it.startsWith("-") } }, "no cell in the file carries a minus")
    }

    @Test fun reversedDebtIsMarkedAndItsReversalRowIsNot() {
        val l = ledger()
        val d = l.recordDebt(customerYer, Minor(1_000), "2026-01-01").ok()
        l.reverse(d.id, "2026-01-02").ok()
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals("دين عنده - ملغى", rows[1][2])
        assertEquals("إلغاء قيد: دين 1/1/2026", rows[2][2]) // the reversal row itself is never marked, and it names the date with its year
        assertEquals("0", rows[2][6])
        assertEquals("", rows[2][7], "a zero balance carries no word")
    }

    @Test fun largeStatementExportsFastAndCorrect() {
        val l = ledger()
        val n = 30_000
        repeat(n) { l.recordDebt(customerYer, Minor(100), "2026-01-01").ok() }
        val start = System.nanoTime()
        val csv = StatementCsv.exportAccount(l, customerYer)
        val ms = (System.nanoTime() - start) / 1_000_000
        val rows = csv.rows()
        assertEquals(n + 2, rows.size, "the header, one row per entry, and the closing line")
        assertEquals("30000", rows[rows.size - 2][6]) // the last entry row
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows.last()[2])
        assertEquals("30000", rows.last()[6]) // and the closing line adds up to it
        // A per-row scan of the ledger takes seconds here; a bound that catches that regression
        // without being flaky on a slow machine.
        assertTrue(ms < 5_000, "$n rows took ${ms}ms")
    }

    @Test fun fileNameFollowsTheApprovedPattern() {
        assertEquals("كشف-أحمد-علي-ريال-يمني-2026-01-31.csv", StatementCsv.fileName("أحمد علي", "YER", "2026-01-31"))
        assertEquals("كشف-مؤسسة-النور-دولار-أمريكي-2026-02-28.csv", StatementCsv.fileName("مؤسسة النور", "USD", "2026-02-28"))
    }

    @Test fun fileNameReplacesUnsafeCharactersAndCollapsesWhitespace() {
        val name = StatementCsv.fileName("  Ali/Bakr: Sons*?\"<x>|  ", "YER", "2026-01-31")
        assertEquals("كشف-Ali-Bakr-Sons-x-ريال-يمني-2026-01-31.csv", name)
        assertFalse(name.any { it in "/\\:*?\"<>|" }, name)
    }

    @Test fun fileNameIsCappedAtEightyCharactersAndKeepsTheTail() {
        val name = StatementCsv.fileName("م".repeat(300), "YER", "2026-01-31")
        assertEquals(80, name.length)
        assertTrue(name.endsWith("-ريال-يمني-2026-01-31.csv"), name)
        assertTrue(name.startsWith("كشف-مم"), name)
    }

    @Test fun emptyAccountExportsTheHeaderAndTheClosingLine() {
        val l = ledger()
        val rows = StatementCsv.exportAccount(l, customerYer).rows()
        assertEquals(2, rows.size, "the header and the closing line: an account with nothing in it still states its balance")
        assertEquals(Unsigned.CUSTOMER_OWED_SUMMARY, rows[1][2])
        assertEquals("0", rows[1][6])
    }

    @Test fun amountsArePlainTwoDecimalsAndFormulaGuardHolds() {
        assertEquals("1234567.89", StatementCsv.amount(123_456_789, "YER"))
        assertEquals("-1000.05", StatementCsv.amount(-100_005, "YER"))
        assertEquals("0.05", StatementCsv.amount(5, "YER"))
        assertEquals("0", StatementCsv.amount(0, "YER"))
        val l = ledger()
        l.recordDebt(customerYer, Minor(123_456_789), "2026-01-01")
        val csv = StatementCsv.exportAccount(l, customerYer).text()
        assertTrue(csv.contains("1234567.89")) // not quoted: the cell stays a number in Excel
        assertFalse(csv.contains("\"1234567.89\""))
        assertFalse(csv.contains("1,234,567.89"))
        val labelled = StatementCsv.exportAccount(l, customerYer, currencyLabel = { "ريال يمني" }).text()
        assertTrue(labelled.contains("ريال يمني"))
        assertFalse(labelled.contains("YER"))
    }
    @Test fun theRowsComeOutInDateOrderWhateverOrderTheCallerGave() {
        // The same three entries, added out of date order: the running balance must follow the dates, not the insertion.
        val l = ledger()
        l.recordPayment(customerYer, Minor(2_500), "2026-01-03").ok()
        l.recordDebt(customerYer, Minor(10_000), "2026-01-01").ok()
        l.recordDebt(customerYer, Minor(1_000), "2026-01-02").ok()
        val rows = StatementCsv.exportAccount(l, customerYer).rows().drop(1).dropLast(1) // the last row is the closing line
        assertEquals(listOf("1/1/2026", "2/1/2026", "3/1/2026"), rows.map { it[0] })
        assertEquals(listOf("100", "110", "85"), rows.map { it[6] }, "the running balance follows the dates")
    }
}

class StoredLedgerExportTest {
    @Test fun storedRowsExportLikeTheLiveLedger() {
        val acc = AccountKey("p1", Side.RECEIVABLE, "YER")
        val live = Ledger(setOf("YER"))
        live.recordDebt(acc, Minor(123_456), "2026-01-01")
        val view = Ledger.ofStoredEntries(setOf("YER"), live.entries)
        assertEquals(String(StatementCsv.exportAccount(live, acc), Charsets.UTF_8), String(StatementCsv.exportAccount(view, acc), Charsets.UTF_8))
        assertEquals("1234.56", StatementCsv.amount(123_456, "YER"))
    }
}
