package app.qayyid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.data.StatementPdf
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Renders the statement PDF to images, because nothing else can show what the page actually prints.
 *
 * A PdfDocument cannot be read back, on a device or under Robolectric, so every other statement test pins the words and
 * the arithmetic that go into the page and never the page itself. PdfRenderer is device-only, which makes an instrumented
 * run the one honest place to look at the drawn result: the merchant's note under a description, the note on a
 * cancellation row, a noted row that reaches the bottom of a page and must move whole, and a long figure with its word
 * line inside the summary box.
 *
 * Each case writes its PDF and one PNG per page into the folder CI pulls, so the pages can be looked at afterwards and
 * the PDF kept beside them if an image looks wrong.
 */
@RunWith(AndroidJUnit4::class)
class StatementRenderTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val today = "2026-12-04"
    private val note = "ملاحظة: العميل طلب تأجيل السداد إلى نهاية الشهر، ووافقنا على ذلك بعد اتفاق واضح على أن يُسدد المبلغ كاملًا " +
        "دون أي خصم، وأن يُسجل أي اتفاق جديد كتابةً حتى لا يختلف الحساب بعد ذلك، وقد أُبلغ بذلك مرة أخرى عند آخر زيارة."

    private fun row(id: String, ref: String, type: String, date: String, amount: Long, effect: Long,
                    desc: String? = null, createdAt: Long = 1L, reverses: String? = null) =
        LedgerEntryEntity(id, ref, type, "p1", Side.RECEIVABLE.name, "YER", amount, effect, date, null, desc,
            createdAt, reverses, null, "t", "")

    /** Writes the statement, then renders every page to a PNG next to the PDF. Returns the page count. */
    private fun renderAndKeep(case: String, rows: List<LedgerEntryEntity>, walletMinor: Long = 0L): Int {
        val out = ByteArrayOutputStream()
        StatementPdf.write(out, rows, "مريم", Side.RECEIVABLE, "YER", today, null, 0L,
            rows.filter { it.type == "REVERSAL" }.mapNotNull { it.reversesEntryId }.toSet(),
            "متجر الأمانة", "+967771234567", walletMinor, rows.associateBy { it.id })
        val bytes = out.toByteArray()
        assertTrue("case $case produced no PDF bytes", bytes.isNotEmpty())
        saveFile("statement_$case.pdf", bytes)
        val tmp = File(ctx.cacheDir, "statement_$case.pdf").apply { writeBytes(bytes) }
        val pages = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { page ->
                        val bmp = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val png = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                        assertTrue("page ${i + 1} of $case rendered nothing", png.size > 1000)
                        saveFile("statement_${case}_p${i + 1}.png", png)
                        bmp.recycle()
                    }
                }
                renderer.pageCount
            }
        }
        return pages
    }

    @Test fun aLongNoteIsPrintedUnderItsDescription() {
        val rows = listOf(
            row("d1", "R-1", "DEBT", "2026-11-02", 120_000L, 120_000L, note),
            row("p1", "R-2", "PAYMENT", "2026-11-20", 50_000L, -50_000L, "دفعة"),
        )
        assertEquals("the long note must not push the statement onto a second page", 1, renderAndKeep("long_note", rows))
    }

    @Test fun aNoteOnACancellationRowIsPrinted() {
        val rows = listOf(
            row("d1", "R-1", "DEBT", "2026-11-02", 120_000L, 120_000L, "دين"),
            row("p1", "R-2", "PAYMENT", "2026-11-20", 50_000L, -50_000L, "دفعة"),
            row("r1", "R-3", "REVERSAL", "2026-11-25", 50_000L, 50_000L, note, createdAt = 2L, reverses = "p1"),
        )
        assertEquals(1, renderAndKeep("note_on_cancellation", rows))
    }

    @Test fun aNotedRowAtTheBottomOfAPageMovesWhole() {
        // Enough rows to fill more than one page, with a note on the rows around every page boundary.
        val rows = (1..44).map { i ->
            val noted = i % 11 == 0
            row("d$i", "R-$i", "DEBT", "2026-11-%02d".format((i % 28) + 1), 10_000L, 10_000L, if (noted) note else null, createdAt = i.toLong())
        }
        val pages = renderAndKeep("noted_row_page_break", rows)
        assertTrue("the statement should be more than one page, was $pages", pages > 1)
    }

    @Test fun aLongFigureKeepsItsWordLineInsideTheSummaryBox() {
        // A nine-figure amount and money in the wallet: the summary box has to hold the figure and the word line under it.
        val rows = listOf(
            row("d1", "R-1", "DEBT", "2026-11-02", 999_999_999_999L, 999_999_999_999L, "دين كبير"),
            row("p1", "R-2", "PAYMENT", "2026-11-20", 500_000L, -500_000L, "دفعة في المحفظة", createdAt = 2L),
        )
        assertEquals(1, renderAndKeep("long_figure_summary", rows, walletMinor = 500_000L))
    }

    /** Hands a generated file to the shell-owned folder CI pulls from, the same way the screen shots travel. */
    private fun saveFile(name: String, bytes: ByteArray) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        ua.executeShellCommand("mkdir -p /data/local/tmp/qscreens").close()
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$name")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }
}
