package app.qayyid.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The combined Excel file carries the same header furniture as the single-currency one: the logo in the corner and a
 * frozen header. The single file freezes below its column-header row; the combined file's header block is its summary,
 * so it freezes below the last summary row and every currency section scrolls under it. Both leave column A of the top
 * rows free for the picture, which is why the combined title starts in column B.
 */
class CombinedSheetHeaderTest {
    private val logo = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4, 5)

    private fun rows() = listOf(
        XlsxStatement.Row("2026-11-01", "R-1", "دين عنده", 100_000L, 100_000L),
        XlsxStatement.Row("2026-11-02", "R-2", "دفع لي", -40_000L, 60_000L),
    )

    private fun sections(n: Int) = (1..n).map { i ->
        XlsxStatement.CurrencySection(if (i == 1) "YER" else "USD", if (i == 1) "ريال يمني" else "دولار أمريكي", 0L, rows(), 60_000L)
    }

    private fun combined(period: String? = null, logoPng: ByteArray? = null, sectionCount: Int = 1) =
        XlsxStatement.buildCombined(null, "علي", "العميل", "2026-11-29", Unsigned.BALANCE_COLUMN, sections(sectionCount),
            periodLine = period, debtLabel = "دين عنده", paymentLabel = "دفع لي", logoPng = logoPng)

    private fun zip(b: ByteArray): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes() }
        }
        return out
    }

    private fun text(z: Map<String, ByteArray>, name: String) = String(z[name] ?: error("no $name in ${z.keys}"), Charsets.UTF_8)

    private fun rowOf(sheet: String, n: Int) =
        Regex("""<row r="$n"[ >].*?</row>""", RegexOption.DOT_MATCHES_ALL).find(sheet)?.value ?: error("no row $n")

    @Test fun theLogoGoesIntoTheCombinedFileTheSameWayAsIntoTheSingleOne() {
        val z = zip(combined(logoPng = logo))
        assertTrue("xl/media/image1.png" in z, "the picture is in the package: ${z.keys}")
        assertTrue(logo.contentEquals(z.getValue("xl/media/image1.png")), "the same bytes are written")
        assertTrue(text(z, "[Content_Types].xml").contains("""<Default Extension="png" ContentType="image/png"/>"""))
        assertTrue(text(z, "[Content_Types].xml").contains("/xl/drawings/drawing1.xml"))
        assertTrue(text(z, "xl/worksheets/_rels/sheet1.xml.rels").contains("/drawing"))
        assertTrue(text(z, "xl/drawings/_rels/drawing1.xml.rels").contains("/image"))
        assertTrue(text(z, "xl/worksheets/sheet1.xml").contains("""<drawing r:id="rId1"/>"""))
        // One anchor for both files, so the picture cannot sit differently in the two.
        val single = zip(XlsxStatement.build(null, "علي", "العميل", "ريال يمني", "YER", "2026-11-29", Unsigned.BALANCE_COLUMN, rows(), 60_000L, logoPng = logo))
        assertEquals(text(single, "xl/drawings/drawing1.xml"), text(z, "xl/drawings/drawing1.xml"))
    }

    @Test fun withNoLogoThereIsNoPictureAtAll() {
        val z = zip(combined())
        assertFalse("xl/media/image1.png" in z, "no picture bytes")
        assertFalse("xl/drawings/drawing1.xml" in z, "no drawing part")
        assertFalse("xl/worksheets/_rels/sheet1.xml.rels" in z, "no sheet relationships")
        assertFalse(text(z, "[Content_Types].xml").contains("png"), "no png type")
        assertFalse(text(z, "xl/worksheets/sheet1.xml").contains("<drawing"), "no drawing element in the sheet")
    }

    @Test fun theSheetFreezesBelowTheLastSummaryRow() {
        for ((period, count) in listOf(null to 1, null to 2, "من 2026-11-01 إلى 2026-11-30" to 1, "من 2026-11-01 إلى 2026-11-30" to 3)) {
            val sheet = text(zip(combined(period, null, count)), "xl/worksheets/sheet1.xml")
            val frozen = Regex("""<pane ySplit="(\d+)" topLeftCell="A(\d+)" activePane="bottomLeft" state="frozen"/>""").find(sheet)
                ?: error("no frozen pane in the combined sheet")
            val split = frozen.groupValues[1].toInt()
            assertEquals(split + 1, frozen.groupValues[2].toInt(), "the top-left cell is the row under the split")
            // The row above the split is the last summary row: the summary header, then one row per currency, so the
            // split lands on the last currency row and the header sits above it inside the frozen part.
            assertTrue(rowOf(sheet, split).contains(">" + sections(count).last().currencyCode + "<"), "row $split carries the last currency")
            assertFalse(rowOf(sheet, split).contains("ملخص"), "row $split is a currency row, not the summary header")
            val headerRow = Regex("""<row r="(\d+)"[ >].*?</row>""", RegexOption.DOT_MATCHES_ALL).findAll(sheet)
                .firstOrNull { it.value.contains("ملخص") } ?: error("no summary header row in the combined sheet")
            assertTrue(headerRow.groupValues[1].toInt() < split, "the summary header stays above the split")
            val belowSplit = Regex("""<row r="${split + 1}"[ >].*?</row>""", RegexOption.DOT_MATCHES_ALL).find(sheet)?.value ?: ""
            assertFalse(belowSplit.contains("ملخص"), "the split is not above another summary row")
        }
    }

    @Test fun theTitleLeavesColumnAForThePicture() {
        val sheet = text(zip(combined()), "xl/worksheets/sheet1.xml")
        assertTrue(rowOf(sheet, 1).contains("""r="B1""""), "the title sits in B1")
        assertFalse(rowOf(sheet, 1).contains("""r="A1""""), "A1 stays free for the picture")
        assertTrue(rowOf(sheet, 1).contains("كشف حساب كلي"))
    }
}
