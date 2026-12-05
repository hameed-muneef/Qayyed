package app.qayyid

import app.qayyid.data.SharedBoxFiles
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which opened files this app accepts. Every answer here decides whether a merchant's file is read or silently ignored, so
 * each one is pinned: a file of ours opens, anything else never does.
 */
class BoxFileIntentTest {

    private val view = "android.intent.action.VIEW"

    @Test fun aBoxFileByExtensionOpens() {
        assertTrue(isBoxFileIntent(view, "content://com.android.providers.downloads.documents/document/42%3A%D8%B5%D9%86%D8%AF%D9%88%D9%82.qayyidbox", null))
    }

    @Test fun theExtensionIsNotCaseSensitive() {
        assertTrue(isBoxFileIntent(view, "file:///storage/emulated/0/Download/BOX.QAYYIDBOX", null))
    }

    @Test fun ourOwnMimeTypeOpensEvenWithoutTheExtension() {
        assertTrue(isBoxFileIntent(view, "content://com.whatsapp.provider.media/item/7712", SharedBoxFiles.TYPE))
    }

    @Test fun aGenericBinaryTypeIsNotOursByItself() {
        // Any binary file the system hands over is typed octet-stream: that alone must never make it ours.
        assertFalse(isBoxFileIntent(view, "content://com.whatsapp.provider.media/item/7712", SharedBoxFiles.MIME))
    }

    @Test fun anotherBinaryFileDoesNotOpen() {
        assertFalse(isBoxFileIntent(view, "content://com.android.providers.downloads.documents/document/99%3Aphoto.zip", "application/zip"))
    }

    @Test fun aFileWhoseNameMerelyMentionsOursDoesNotOpen() {
        assertFalse(isBoxFileIntent(view, "file:///storage/emulated/0/Download/qayyidbox.txt", "text/plain"))
    }

    @Test fun aShareIsNotAnOpen() {
        assertFalse(isBoxFileIntent("android.intent.action.SEND", "content://com.whatsapp.provider.media/item/7712.qayyidbox", null))
    }

    @Test fun noFileMeansNoOpen() {
        assertFalse(isBoxFileIntent(view, null, SharedBoxFiles.TYPE))
        assertFalse(isBoxFileIntent(null, "file:///storage/emulated/0/Download/a.qayyidbox", null))
    }

    @Test fun aQueryOrFragmentAfterTheNameStillCounts() {
        assertTrue(isBoxFileIntent(view, "file:///storage/emulated/0/Download/a.qayyidbox?x=1", null))
        assertTrue(isBoxFileIntent(view, "file:///storage/emulated/0/Download/a.qayyidbox#top", null))
    }
}
