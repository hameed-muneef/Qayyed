package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The receipt photo's file rules. Each case is a way a photo could land somewhere it does not belong, or a photo that is not a
 * receipt could be kept.
 */
class ReceiptPhotosTest {
    @Test fun theFileNameFollowsTheEntryAndStaysInTheFolder() {
        assertEquals("01J9Z8K4T3.jpg", ReceiptPhotos.fileName("01J9Z8K4T3"))
        // Nothing that walks out of the folder, and nothing hidden from it.
        assertEquals("_etc_passwd.jpg", ReceiptPhotos.fileName("/etc/passwd"))
        assertEquals("______secret.jpg", ReceiptPhotos.fileName("../../secret"))
        assertEquals("___.jpg", ReceiptPhotos.fileName("..."))
        assertEquals("entry.jpg", ReceiptPhotos.fileName(""))
    }

    @Test fun oneEntryHasOnePhotoWhicheverEntryItIs() {
        assertEquals(ReceiptPhotos.fileName("abc"), ReceiptPhotos.fileName("abc"))
        assertFalse(ReceiptPhotos.fileName("abc") == ReceiptPhotos.fileName("abd"))
    }

    @Test fun aPhotoUpToTheLimitIsKept() {
        assertTrue(ReceiptPhotos.accepts(1))
        assertTrue(ReceiptPhotos.accepts(ReceiptPhotos.MAX_BYTES))
    }

    @Test fun anEmptyOrOversizedPhotoIsRefused() {
        assertFalse("an empty stream is not a photo", ReceiptPhotos.accepts(0))
        assertFalse(ReceiptPhotos.accepts(ReceiptPhotos.MAX_BYTES + 1))
    }
}
