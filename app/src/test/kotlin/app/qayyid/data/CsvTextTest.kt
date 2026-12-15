package app.qayyid.data

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Reading a file Excel wrote. A Windows machine with an Arabic locale writes CSV in the system code page, and reading those bytes
 * as UTF-8 turns every name into question marks - which an importer would then create as customers.
 */
class CsvTextTest {
    @Test fun utf8IsReadAsItIs() {
        val decoded = CsvText.decode("الاسم,المبلغ\nعلي,500\n".toByteArray(Charsets.UTF_8))
        assertNotNull(decoded)
        assertEquals("الاسم,المبلغ\nعلي,500\n", decoded!!.first)
        assertEquals("UTF-8", decoded.second)
    }

    @Test fun aByteOrderMarkIsRemovedRatherThanBecomingPartOfTheFirstName() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "الاسم\nعلي\n".toByteArray(Charsets.UTF_8)
        val decoded = CsvText.decode(bytes)!!
        assertEquals("الاسم\nعلي\n", decoded.first)
    }

    @Test fun aWindowsArabicFileIsReadInItsOwnCodePageRatherThanAsNoise() {
        val cp = Charset.forName("windows-1256")
        val decoded = CsvText.decode("الاسم,المبلغ\nعلي,500\n".toByteArray(cp))
        assertNotNull(decoded)
        assertEquals("windows-1256", decoded!!.second)
        assertEquals("الاسم,المبلغ\nعلي,500\n", decoded.first)
    }

    @Test fun anEmptyFileIsEmptyRatherThanRefused() {
        assertEquals("", CsvText.decode(ByteArray(0))!!.first)
    }
}
