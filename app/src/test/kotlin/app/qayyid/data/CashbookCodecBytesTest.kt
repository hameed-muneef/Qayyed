package app.qayyid.data

import app.qayyid.database.KeyWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The byte layout of an encrypted cashbook file, tested directly instead of through the store.
 *
 * The file is CashbookCodec.MAGIC (four bytes: 'Q', 'C', 'B', version 1) followed by the JSON wrapped by the key the
 * device holds ([KeyWrapper]: AES-GCM, nonce first, tag last). Everything here is about the bytes: what a good file
 * reads back as, and what happens to a damaged one, a cut one, one written under a key this device no longer has, and
 * one written by a newer build. The rule the cashbook is built on is that a damaged file is refused, never shown as a
 * book with a wrong amount in it.
 *
 * The wrapper here is a software AES-GCM one with the same shape as the device wrapper, so the tests run on a plain JVM.
 * AndroidKeyWrapper itself needs the Android Keystore and is covered where it lives.
 */
class CashbookCodecBytesTest {
    /** Same shape as the device wrapper: a fresh random 12-byte nonce, then the sealed bytes with their tag. */
    private class AesWrapper(seed: Int) : KeyWrapper {
        private val key = ByteArray(32) { i -> (i * 31 + seed).toByte() }
        private val random = SecureRandom()

        override fun wrap(plain: ByteArray): ByteArray {
            val nonce = ByteArray(12).also { random.nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            return nonce + c.doFinal(plain)
        }

        override fun unwrap(blob: ByteArray): ByteArray {
            // A wrapper that would rather return nonsense than throw is the failure this class exists to catch, so a
            // short blob is refused here instead of being padded out.
            if (blob.size < 12 + 16) throw IllegalArgumentException("sealed blob is too short")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
            return c.doFinal(blob, 12, blob.size - 12)
        }
    }

    /** Runs [block] and returns whatever it threw; fails the test when it returns a value instead. */
    private fun refusal(what: String, block: () -> Unit): Throwable {
        try {
            block()
        } catch (t: Throwable) {
            return t
        }
        throw AssertionError("$what was accepted; it must be refused")
    }

    private val wrapper = AesWrapper(1)
    private val otherKey = AesWrapper(2)

    private fun snapshot(): CashbookSnapshot = CashbookSnapshot(
        entries = listOf(
            CashEntry("e1", CashKind.INCOME, "مبيعات", "YER", 12_500, "2026-03-04", "دفعة أولى"),
            CashEntry("e2", CashKind.EXPENSE, "إيجار", "YER", 40_000, "2026-03-05", null),
            CashEntry("e3", CashKind.INCOME, "مبيعات", "USD", 1_000, "2026-03-06", "بيع بالدولار"),
        ),
        incomeCats = listOf("مبيعات", "تحصيل دين"),
        expenseCats = listOf("إيجار", "مواصلات"),
        nonCashPaymentIds = setOf("pay-9", "pay-2"),
        mode = Mode.BUSINESS,
    )

    private fun seal(s: CashbookSnapshot, w: KeyWrapper = wrapper): ByteArray =
        CashbookCodec.seal(CashbookCodec.json(s), w)

    private fun open(bytes: ByteArray, w: KeyWrapper = wrapper): CashbookSnapshot =
        CashbookCodec.fromMap(CashbookCodec.parse(CashbookCodec.unseal(bytes, w)), mode = Mode.BUSINESS)

    @Test fun aWrittenBookReadsBackWithEveryField() {
        val original = snapshot()
        val back = open(seal(original))
        assertEquals(original.entries.map { it.id }, back.entries.map { it.id })
        assertEquals(original.entries.map { it.kind }, back.entries.map { it.kind })
        assertEquals(original.entries.map { it.amountMinor }, back.entries.map { it.amountMinor })
        assertEquals(original.entries.map { it.dateIso }, back.entries.map { it.dateIso })
        assertEquals(original.entries.map { it.note }, back.entries.map { it.note })
        assertEquals(original.entries.map { it.currency }, back.entries.map { it.currency })
        assertEquals(original.incomeCats, back.incomeCats)
        assertEquals(original.expenseCats, back.expenseCats)
        assertEquals(original.nonCashPaymentIds, back.nonCashPaymentIds)
    }

    @Test fun theFileStartsWithItsOwnMagicAndVersion() {
        val bytes = seal(snapshot())
        assertEquals('Q'.code.toByte(), bytes[0])
        assertEquals('C'.code.toByte(), bytes[1])
        assertEquals('B'.code.toByte(), bytes[2])
        assertEquals(1.toByte(), bytes[3])
        // Nothing readable in the clear: the JSON field names only exist sealed.
        assertTrue("the file is not the JSON in the clear", !String(bytes, Charsets.ISO_8859_1).contains("amountMinor"))
    }

    /**
     * Every single-byte change in the wrapped part must be refused. This is the claim the store depends on: a flipped
     * bit never turns 12,500 into 12,900 and never comes back as a book at all.
     */
    @Test fun everyChangedByteIsRefusedRatherThanReadAsABook() {
        val good = seal(snapshot())
        var refused = 0
        for (at in 4 until good.size) {
            for (mask in intArrayOf(0x01, 0x80)) {
                val damaged = good.copyOf()
                damaged[at] = (damaged[at].toInt() xor mask).toByte()
                val failure = refusal("byte $at mask $mask") { open(damaged) }
                assertTrue("byte $at: a refusal, not a different book", failure is Exception)
                refused++
            }
        }
        assertEquals("every byte of the body was tried", 2 * (good.size - 4), refused)
    }

    @Test fun aTruncatedFileIsRefused() {
        val good = seal(snapshot())
        for (size in listOf(0, 1, 3, 4, 5, 12, good.size / 2, good.size - 1)) {
            val cut = good.copyOf(size)
            refusal("a file cut to $size bytes") { open(cut) }
        }
    }

    /** A file the device can no longer open: it was written under a key this install does not have any more. */
    @Test fun aFileFromAnOlderKeyIsRefused() {
        val older = seal(snapshot(), otherKey)
        refusal("an older key") { open(older, wrapper) }
        // ...and it is the key, not the file: the same bytes open with the key they were written under.
        assertEquals(3, open(older, otherKey).entries.size)
    }

    @Test fun aFileFromANewerBuildIsRefusedAsANewerFile() {
        val newer = seal(snapshot())
        newer[3] = 2
        val failure = refusal("a file from a newer build") { open(newer) }
        assertTrue("a newer version is named as such: ${failure.message}", failure is CashbookCodec.FormatException)
    }

    @Test fun somethingThatIsNotACashbookFileIsRefused() {
        for (bytes in listOf(ByteArray(0), ByteArray(40).also { SecureRandom().nextBytes(it) }, "{}".toByteArray())) {
            val failure = refusal("bytes that are not a cashbook") { open(bytes) }
            assertTrue("not a cashbook file: ${failure.message}", failure is CashbookCodec.FormatException)
        }
    }

    /** The wrapper is not the last line of defence: a sealed file whose text is not the cashbook is still refused. */
    @Test fun sealedTextThatIsNotABookIsRefusedAfterOpening() {
        val text = CashbookCodec.unseal(CashbookCodec.seal("{\"hello\":1}", wrapper), wrapper)
        assertEquals("{\"hello\":1}", text)
        val failure = refusal("sealed text that is not a book") { CashbookCodec.fromMap(CashbookCodec.parse(text), mode = Mode.BUSINESS) }
        assertTrue(failure is CashbookCodec.FormatException)
    }

    /** Two saves of the same book are different bytes: the nonce moves, so a file cannot be recognised by its bytes. */
    @Test fun theSameBookSealedTwiceIsNotTheSameBytes() {
        val s = snapshot()
        assertNotEquals(seal(s).toList(), seal(s).toList())
        assertEquals(3, open(seal(s)).entries.size)
    }

    /** A book with no entries is a book: it round-trips rather than being refused as empty. */
    @Test fun anEmptyBookRoundTrips() {
        val empty = CashbookSnapshot(entries = emptyList(), mode = Mode.BUSINESS)
        val back = open(seal(empty))
        assertEquals(0, back.entries.size)
        assertEquals(empty.incomeCats, back.incomeCats)
    }
}
