package app.qayyid

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.qayyid.data.ShareStatement
import app.qayyid.data.StatementFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The share intent for a statement: a chooser around ACTION_SEND, the right type, a content:// URI that really serves the same bytes, and the greeting text. Nothing is started or sent. */
@RunWith(AndroidJUnit4::class)
class ShareStatementTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun pdfShareIntentServesTheFile() {
        val bytes = ByteArray(2000) { (it % 251).toByte() }
        val chooser = ShareStatement.intent(ctx, StatementFile("كشف مريم 2026-11-29.pdf", bytes), "x", "السلام عليكم")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION") val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("application/pdf", send.type)
        assertEquals("السلام عليكم", send.getStringExtra(Intent.EXTRA_TEXT))
        @Suppress("DEPRECATION") val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals(ctx.packageName + ".files", uri.authority)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val read = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assertArrayEquals(bytes, read)
    }

    @Test fun oldCopiesAreRemovedAndOnlyCacheSharedIsExposed() {
        ShareStatement.intent(ctx, StatementFile("a.csv", byteArrayOf(1)), "x")
        ShareStatement.intent(ctx, StatementFile("b.csv", byteArrayOf(2)), "x")
        val files = java.io.File(ctx.cacheDir, "shared").listFiles()!!.map { it.name }
        assertEquals(listOf("b.csv"), files)
        assertFalse(ShareStatement.mimeOf("b.csv") != "text/csv")
        // a file outside cache/shared is not served
        val other = java.io.File(ctx.filesDir, "secret.txt").apply { writeText("x") }
        val bad = runCatching { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", other) }
        assertTrue(bad.isFailure)
    }

    /** The CI emulators have no WhatsApp: both entry points must say so (ActivityNotFoundException) and never fall back to a chooser or a browser. */
    @Test fun withoutWhatsappTheShareAndTheLinkFailCleanly() {
        val pm = ctx.packageManager
        val installed = listOf("com.whatsapp", "com.whatsapp.w4b").any { runCatching { pm.getPackageInfo(it, 0) }.isSuccess }
        if (installed) {
            // A phone that has WhatsApp is the phone a merchant uses, so the case has to assert there too. Returning here reported green
            // with no assertion at all: the only environment it proved anything in was the one nobody ships to.
            val r1 = runCatching { ShareStatement.startWhatsapp(ctx, StatementFile("a.pdf", byteArrayOf(1)), "x") }
            assertTrue("with WhatsApp installed the share must be served, not refused: " + r1.exceptionOrNull(), r1.isSuccess)
            val r2 = runCatching { ShareStatement.openWhatsappLink(ctx, "https://wa.me/967771234567?text=a") }
            assertTrue("with WhatsApp installed the link must be served, not refused: " + r2.exceptionOrNull(), r2.isSuccess)
            return
        }
        val r1 = runCatching { ShareStatement.startWhatsapp(ctx, StatementFile("a.pdf", byteArrayOf(1)), "x") }
        assertTrue("r1=${r1.exceptionOrNull()}", r1.exceptionOrNull() is android.content.ActivityNotFoundException)
        val r2 = runCatching { ShareStatement.openWhatsappLink(ctx, "https://wa.me/967771234567?text=a") }
        assertTrue("r2=${r2.exceptionOrNull()}", r2.exceptionOrNull() is android.content.ActivityNotFoundException)
    }
}
