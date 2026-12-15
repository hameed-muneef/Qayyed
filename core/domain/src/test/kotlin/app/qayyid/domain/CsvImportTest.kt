package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reading a merchant's own CSV. Every case is a shape his Excel actually writes, and the refusals are as important as the
 * successes: a row that cannot be read has to say why and leave the rest of the file alone.
 */
class CsvImportTest {
    @Test fun anArabicHeaderFileIsReadWithItsOwnColumnOrder() {
        val text = "\uFEFFالاسم,العملة,المبلغ,التاريخ,ملاحظة\r\n" +
            "علي,YER,\"1,250.00\",1/12/2026,\"خضار, وفواكه\"\r\n"
        val f = CsvImport.parse(text)
        assertTrue(f.headerUsed)
        assertEquals(1, f.rows.size)
        val r = f.rows[0]
        assertTrue(r.ok, "problem was " + r.problem)
        assertEquals("علي", r.name)
        assertEquals("YER", r.currency)
        // 1,250.00 at two decimals is 125000 minor: the separator is not part of the number.
        assertEquals(125_000L, r.amountMinor)
        assertEquals("2026-12-01", r.date)
        // The quoted note keeps its comma, which is what quoting is for.
        assertEquals("خضار, وفواكه", r.note)
        assertTrue(r.isDebt == true)
        assertEquals(Side.RECEIVABLE, r.side)
    }

    @Test fun aFileWithNoHeaderIsReadInTheAppsOrderAndSaysSo() {
        val f = CsvImport.parse("علي,777123456,عميل,YER,500,2026-12-01,\n")
        assertFalse(f.headerUsed)
        assertEquals(1, f.rows.size)
        assertEquals("علي", f.rows[0].name)
        assertEquals(50_000L, f.rows[0].amountMinor)
    }

    @Test fun arabicIndicDigitsAreReadLikeWesternOnes() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ\nعلي,YER,١٢٥٠,2026-12-01\n")
        assertEquals(125_000L, f.rows[0].amountMinor)
    }

    @Test fun aPaymentRowIsAPayment() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ,الحركة\nعلي,YER,500,2026-12-01,دفعة\n")
        assertEquals(false, f.rows[0].isDebt)
    }

    @Test fun aBadDateIsRefusedWithItsLineAndTheRestOfTheFileIsStillRead() {
        val f = CsvImport.parse(
            "الاسم,العملة,المبلغ,التاريخ\n" +
                "علي,YER,500,2026-12-01\n" +
                "سالم,YER,700,31/2/2026\n" +
                "فهد,YER,900,2026-12-03\n",
        )
        assertEquals(3, f.rows.size)
        assertEquals(2, f.ok.size)
        val bad = f.bad.single()
        assertEquals(CsvImport.Problem.BAD_DATE, bad.problem)
        // The line counts the header, so it is the line Excel shows.
        assertEquals(3, bad.line)
        assertEquals("سالم", bad.name)
        assertNull(bad.date)
    }

    @Test fun aCurrencyTheAppDoesNotKnowIsRefusedRatherThanGuessed() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ\nعلي,XYZ,500,2026-12-01\n")
        assertEquals(CsvImport.Problem.UNKNOWN_CURRENCY, f.rows[0].problem)
        assertNull(f.rows[0].amountMinor)
    }

    @Test fun aRowWithNoNameIsRefused() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ\n,YER,500,2026-12-01\n")
        assertEquals(CsvImport.Problem.NO_NAME, f.rows[0].problem)
    }

    @Test fun aSideOrATypeTheFileDoesNotSayIsTheOrdinaryCustomerDebt() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ,النوع,الحركة\nعلي,YER,500,2026-12-01,,\n")
        val r = f.rows[0]
        assertTrue(r.ok)
        assertEquals(Side.RECEIVABLE, r.side)
        assertTrue(r.isDebt == true)
    }

    @Test fun aWordForTheSideThatIsNeitherIsRefused() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ,النوع\nعلي,YER,500,2026-12-01,شريك\n")
        assertEquals(CsvImport.Problem.UNKNOWN_SIDE, f.rows[0].problem)
    }

    @Test fun aSupplierRowIsTheOtherSide() {
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ,النوع\nالمزرعة,YER,500,2026-12-01,مورد\n")
        assertEquals(Side.PAYABLE, f.rows[0].side)
    }

    @Test fun aQuotedFieldThatIsNeverClosedTakesTheRestOfTheFileRatherThanInventingRows() {
        val rows = CsvImport.readRows("الاسم,ملاحظة\nعلي,\"نص لم يُغلق\nسالم,700\n")
        // Two lines of text, one row: the unclosed quote swallowed the rest instead of producing a row per line.
        assertEquals(2, rows.size)
        assertEquals(2, rows[1].size)
    }

    @Test fun blankLinesAreSkippedAndAnEmptyFileIsEmpty() {
        assertTrue(CsvImport.parse("").isEmpty)
        val f = CsvImport.parse("الاسم,العملة,المبلغ,التاريخ\n\n\n")
        assertTrue(f.rows.isEmpty())
    }

    @Test fun aHeaderWithoutANameOrAnAmountColumnIsNotAHeader() {
        // Only the currency and the date are recognisable, so the first row is data in the app's order: it is refused as a row
        // rather than quietly importing the currency column as a customer's name.
        val f = CsvImport.parse("العملة,التاريخ\nYER,2026-12-01\n")
        assertFalse(f.headerUsed)
        assertEquals(2, f.rows.size)
        assertTrue(f.rows.all { !it.ok })
    }
}
