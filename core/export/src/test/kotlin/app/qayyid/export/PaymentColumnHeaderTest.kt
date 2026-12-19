package app.qayyid.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A column header names a column, not a row's direction. The payment column used to be headed with the party's own row phrase in
 * the XLSX and the PDF («دفع لي», «ما دفعته له») while the CSV and the converted sheet headed it with the neutral word, so the same
 * column had two names depending on which document the merchant opened (19 Dec 2026, the owner's call: the neutral word wins).
 *
 * The PDF is not readable here - a JVM test cannot take text out of a PDF - so this case pins the XLSX and the CSV, and the PDF's
 * header reads the same constant (Unsigned.PAYMENT_COLUMN) in StatementPdf's two header arrays. Saying that plainly beats a case that
 * claims to cover all four documents.
 */
class PaymentColumnHeaderTest {
    private fun sheetOf(b: ByteArray): String {
        var out = ""
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val t = String(z.readBytes(), Charsets.UTF_8)
                if (e.name == "xl/worksheets/sheet1.xml") out = t
            }
        }
        return out
    }

    private val rows = listOf(XlsxStatement.Row("2026-01-04", "P-1", "دفع لي", -1_000L, 2_000L))

    @Test fun thePaymentColumnIsHeadedWithTheColumnWordAndNotWithThePartysRowPhrase() {
        val sheet = sheetOf(
            XlsxStatement.build(
                null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", Unsigned.ROW_BALANCE_COLUMN, rows, 2_000L,
                debtLabel = "دين عنده", paymentLabel = "دفع لي",
            )
        )
        // The header row is the one that carries «التاريخ»: the row's own cell says «دفع لي» too, so the whole sheet cannot answer
        // this - only the row above the figures can.
        val header = Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.single { it.contains("التاريخ") }
        assertTrue(header.contains(">" + Unsigned.PAYMENT_COLUMN + "<"), "the payment column is not headed with the column's own word")
        assertFalse(header.contains("دفع لي"), "the payment column is headed with a row phrase again")
        // The row itself still says what the row says: the phrase did not leave the document, it left the header.
        assertTrue(sheet.contains("دفع لي"), "the row's own word is gone, not just the header")
    }

    /**
     * The debt column beside the payment column follows the same rule: a header names the column, and the row's own direction is in the
     * word column. It was headed «دين عنده» / «دين له عندي» in the PDF and the XLSX while the payment column beside it had gone neutral
     * (audit, 19 Dec 2026).
     */
    @Test fun theDebtColumnIsHeadedWithTheColumnWordToo() {
        val sheet = sheetOf(
            XlsxStatement.build(
                null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", Unsigned.ROW_BALANCE_COLUMN, rows, 2_000L,
                debtLabel = "دين عنده", paymentLabel = "دفع لي",
            )
        )
        val header = Regex("<row [^>]*>.*?</row>", RegexOption.DOT_MATCHES_ALL).findAll(sheet).map { it.value }.single { it.contains("التاريخ") }
        assertTrue(header.contains(">" + Unsigned.DEBT_COLUMN + "<"), "the debt column is not headed with the column's own word")
        assertFalse(header.contains("دين عنده"), "the debt column is headed with a row phrase again")
    }

    /**
     * The two words themselves, which is what this case can see: the column header and the act are different words. It does not read a
     * CSV - the CSV header is asserted in StatementCsvTest, which builds one - and the name says so rather than promising a check it
     * does not make (audit, 19 Dec 2026).
     */
    @Test fun theColumnWordAndTheActWordAreDifferentWords() {
        assertTrue(Unsigned.PAYMENT_COLUMN.isNotEmpty())
        assertTrue(Unsigned.PAYMENT_COLUMN != Unsigned.PAYMENT_WORD, "the column word and the act word are the same again")
    }
}
