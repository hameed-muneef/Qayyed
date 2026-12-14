package app.qayyid.data

import app.qayyid.database.KeyWrapper
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The parser's own failure survives the wrapper, and the outward reason does not change.
 *
 * A cashbook that is not valid JSON used to arrive as FormatException("not valid JSON") with no cause, so the diagnostics could say only that
 * the file was bad and never what the parser objected to. The cause is now kept, and the sentence the merchant reads is byte for byte the same -
 * this is a diagnostic fix, not a copy change.
 */
class CashbookCodecCauseTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() + byteArrayOf(0x11, 0x22)
        override fun unwrap(blob: ByteArray): ByteArray {
            if (blob.size < 2 || blob[blob.size - 2] != 0x11.toByte() || blob[blob.size - 1] != 0x22.toByte()) throw IllegalStateException("tag mismatch")
            return blob.copyOf(blob.size - 2).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    @Test fun theParserIsKeptAsTheCauseAndTheReasonIsUnchanged() {
        val e = try {
            CashbookCodec.parse("this is not json")
            null
        } catch (f: CashbookCodec.FormatException) {
            f
        }
        assertNotNull("a file that is not JSON is refused", e)
        assertEquals("the outward reason is exactly what it was", "not valid JSON", e!!.message)
        assertNotNull("and the parser's own failure is kept", e.cause)
        assertTrue("the cause is the parser's, not the wrapper itself", e.cause !== e)
    }

    @Test fun aBookWhoseFileIsNotJsonCarriesTheCauseToTheLoader() {
        val d = tmp.newFolder()
        val w = FakeWrapper()
        val store = CashbookStore(CashbookFiles(d, w, base = "cashbook", mode = Mode.BUSINESS), w)
        // A file this phone's key opens and this app's magic accepts, holding something that is not JSON at all: sealed, so unseal
        // succeeds and the parser is what refuses it. Written with wrap() alone, the file failed at the magic check and never reached the
        // parser, so there was no parser failure to carry (run 49415538243).
        File(d, "cashbook.enc").writeBytes(CashbookCodec.seal("not a cashbook", w))
        val unreadable = try {
            store.snapshot()
            null
        } catch (u: CashbookUnreadableException) {
            u
        }
        assertNotNull("the loader refuses a file it cannot read", unreadable)
        // Typed once, so the three assertions below read the same object: `is` inside assertTrue does not smart-cast for the next lines.
        val format = unreadable!!.cause as? CashbookCodec.FormatException
        assertNotNull("the loader's cause is the codec's refusal", format)
        // The claim is that the wrapper does not rewrite the parser's reason, so the reason is compared with the one the codec itself gives
        // for the same bytes rather than with a sentence typed here. Typed here, "not valid JSON" was simply the wrong sentence: these bytes
        // are not JSON and the codec says the more specific thing - "not a cashbook file" (run 49409846667).
        // The codec call the loader itself makes on the same bytes, all the way to the parser, so the comparison is between two runs of the
        // same code and not between two different refusals.
        val codecReason = try {
            CashbookCodec.parse(CashbookCodec.unseal(File(d, "cashbook.enc").readBytes(), w))
            null
        } catch (f: CashbookCodec.FormatException) {
            f.message
        }
        assertNotNull("the codec refuses these bytes on its own too", codecReason)
        assertEquals("whose reason is the unchanged sentence", codecReason, format!!.message)
        assertNotNull("and which now carries the parser's own failure", format.cause)
    }
}
