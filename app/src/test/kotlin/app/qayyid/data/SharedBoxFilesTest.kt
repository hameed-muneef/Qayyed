package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * The file on its way in and out, tested without a phone: the name the merchant sees, and the reader that has to refuse
 * a file too large to be ours rather than load it.
 */
class SharedBoxFilesTest {

    @Test fun theNameCarriesTheShopAndTheDay() {
        assertEquals("محل_الحاج_سالم_2026-12-03.qayyidbox", SharedBoxFiles.fileName("2026-12-03", "محل الحاج سالم"))
    }

    @Test fun aNameThatCouldEscapeTheFolderOrBreakTheFilesystemIsMadeSafe() {
        val name = SharedBoxFiles.fileName("2026-12-03", "../../etc/passwd\u0000")
        assertTrue(name, !name.contains("/") && !name.contains("..") && !name.contains("\u0000"))
        assertTrue(name, name.endsWith(".qayyidbox"))
    }

    @Test fun anEmptyShopNameStillGivesAUsableName() {
        assertEquals("box_2026-12-03.qayyidbox", SharedBoxFiles.fileName("2026-12-03", "   "))
    }

    @Test fun aLongShopNameIsCappedSoTheFileCanStillBeWritten() {
        val name = SharedBoxFiles.fileName("2026-12-03", "ا".repeat(200))
        assertTrue(name.length < 64)
    }

    @Test fun theFileIsReadBackExactlyAsItWasWritten() {
        val text = "QAYYID-BOX 1\nbox=b1\n--\nحركة فيها تاب\tوسطر\n--\n\n"
        assertEquals(text, SharedBoxFiles.readFrom { ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)) })
    }

    @Test fun aFileTooLargeToBeOursIsRefusedRatherThanLoaded() {
        val big = ByteArray(SharedBoxFiles.MAX_BYTES + 1) { 'a'.code.toByte() }
        assertNull(SharedBoxFiles.readFrom { ByteArrayInputStream(big) })
    }

    @Test fun anUnreadableFileIsRefusedAndNothingIsThrown() {
        assertNull(SharedBoxFiles.readFrom { null })
    }
}
