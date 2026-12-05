package app.qayyid.backup

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A backup header names how many key-derivation rounds to run. The cap must never refuse a file this app wrote, and it
 * must refuse a count that would freeze the restore for minutes on a phone.
 */
class QybIterationCapTest {
    @Test fun theAppSOwnCountIsAlwaysAccepted() {
        // What the app writes today. If this ever fails, the cap is refusing our own files.
        assertTrue(Qyb.iterationsAccepted(Qyb.DEFAULT_ITERATIONS))
        assertTrue(Qyb.iterationsAccepted(1_200_000), "twice today's count still opens, so a later build can raise the cost")
    }

    @Test fun theHostileCountsAreRefused() {
        assertFalse(Qyb.iterationsAccepted(0), "zero rounds is not a file this app wrote")
        assertFalse(Qyb.iterationsAccepted(-1))
        assertFalse(Qyb.iterationsAccepted(1_200_001), "one round above the cap")
        assertFalse(Qyb.iterationsAccepted(5_000_000), "the old five-million ceiling")
    }

    @Test fun aRealFileStillOpensAndTheCapIsWellAboveWhatItCarries() {
        // A real round trip at a fast count proves the reader still runs; the cap's relation to what we write is asserted above.
        val data = "hello".toByteArray()
        val bo = java.io.ByteArrayOutputStream()
        Qyb.encrypt(bo, "pw".toCharArray(), ByteArray(32), mapOf("format_version" to 5L), iterations = 1_000).use { it.write(data) }
        val back = Qyb.decrypt(java.io.ByteArrayInputStream(bo.toByteArray()), Secret.Password("pw".toCharArray())).use { it.readBytes() }
        assertTrue(data.contentEquals(back))
        assertTrue(Qyb.iterationsAccepted(1_000), "the cap leaves room above what this test wrote")
    }
}
