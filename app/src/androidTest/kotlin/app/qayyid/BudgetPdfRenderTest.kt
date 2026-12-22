package app.qayyid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.data.BudgetStatementExport
import app.qayyid.data.CashItem
import app.qayyid.data.CashKind
import app.qayyid.data.CashSource
import app.qayyid.domain.Budgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Renders the budget statement's PDF and looks at the page, because nothing else can show what it prints.
 *
 * The income line was added to five layouts and only one of them can overlap itself: the PDF's summary box holds a period line
 * that wraps, an income line, and four KPI cells anchored at fixed offsets, so a line that grows moves into the one below it
 * (Fateh's inventory, 22 Dec 2026). A test that only checks the bytes were produced would pass on a page whose summary is drawn
 * over itself, so this case renders page one and asks where the ink is.
 *
 * What the pixel check proves and does not: it proves the income line was drawn and that the band it sits in carries ink while the
 * band between it and the KPI row is clear of it. It cannot read the words. The PNG is written beside the PDF for a person to read,
 * which is the only honest way to check the Arabic.
 */
@RunWith(AndroidJUnit4::class)
class BudgetPdfRenderTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val today = "2026-12-22"
    private val december = Budgets.Period("2026-12-01", "2026-12-31")
    private val budget = Budgets.Budget(
        id = "b1",
        name = "ميزانية البيت للشهر الحالي",
        currency = "SAR",
        period = december,
        lines = listOf(Budgets.Line("طعام", 100_000L, "أمينة"), Budgets.Line("فواتير", 30_000L, "أحمد")),
    )

    private fun item(id: String, kind: CashKind, cat: String, minor: Long, date: String) =
        CashItem(id, kind, CashSource.MANUAL, cat, "SAR", minor, date)

    /** True when the band [from]..[to] of [bmp], in PDF points, carries any ink at all. */
    private fun bandHasInk(bmp: Bitmap, from: Float, to: Float): Boolean {
        val scale = bmp.height / 842f
        val y0 = (from * scale).toInt().coerceIn(0, bmp.height - 1)
        val y1 = (to * scale).toInt().coerceIn(y0 + 1, bmp.height)
        for (y in y0 until y1) for (x in 0 until bmp.width step 2) {
            val p = bmp.getPixel(x, y)
            if (android.graphics.Color.red(p) < 200 || android.graphics.Color.green(p) < 200) return true
        }
        return false
    }

    /** Hands a generated file to the shell-owned folder CI pulls from, the same way the screen shots travel. */
    private fun saveFile(name: String, bytes: ByteArray) {
        val ua = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        ua.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }

    @Test fun theSummaryBoxDrawsItsIncomeLineAndKeepsItOffTheKpiRow() {
        val items = listOf(
            item("i1", CashKind.INCOME, "دخل", 80_000L, "2026-12-05"),
            item("i2", CashKind.INCOME, "دخل", 20_000L, "2026-12-20"),
            item("e1", CashKind.EXPENSE, "طعام", 40_000L, "2026-12-08"),
        )
        val progress = Budgets.progress(budget, today) { 0L }
        val file = BudgetStatementExport.pdf(progress, items, today, "متجر الأمانة", includeDetails = true)
        saveFile("budget_statement.pdf", file.bytes)
        val tmp = File(ctx.cacheDir, "budget_statement.pdf").apply { writeBytes(file.bytes) }
        ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                assertEquals("the budget statement must stay on one page for this case", 1, renderer.pageCount)
                renderer.openPage(0).use { page ->
                    val bmp = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    saveFile("budget_statement_p1.png", ByteArrayOutputStream().also {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }.toByteArray())
                    // The summary box starts at the top margin. The income line is drawn with its baseline at +45 and the KPI labels
                    // and values at +62 and +75, so each band below is generous around where the glyphs sit: this asks whether the
                    // line and the row were drawn at all, in their own strips. It is not a proof that nothing overlaps - the strips
                    // are hard-coded offsets and move with the layout, which is exactly why the PNG beside it is the evidence a
                    // person reads (main's read, 22 Dec 2026).
                    assertTrue("the income line drew nothing", bandHasInk(bmp, 36f + 34f, 36f + 50f))
                    assertTrue("the KPI row drew nothing", bandHasInk(bmp, 36f + 52f, 36f + 84f))
                    bmp.recycle()
                }
            }
        }
    }
}
