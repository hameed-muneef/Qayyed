package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shared-box file and its conflict rule, tested without a phone: a round trip, every refusal, and each branch of
 * newest-wins including the clock guard and the tie-break.
 */
class SharedBoxTest {
    private fun op(
        id: String, updated: Long = 1000L, device: String = "dev-a", amount: Long = 5000,
        desc: String? = "دين قديم", type: String = "DEBT",
    ) = SharedBox.Op(id, type, "p1", "RECEIVABLE", "YER", amount, if (type == "PAYMENT") -amount else amount,
        "2026-12-01", desc, null, null, "merchant", "", 900L, updated, device)

    private fun file(ops: List<SharedBox.Op>, box: String = "box-1") =
        SharedBox.encode(box, "dev-a", "هاتف سالم", 5000L, "2026-12-01", "2026-12-01", ops)

    @Test fun aFileSurvivesARoundTrip() {
        val ops = listOf(op("e1"), op("e2", type = "PAYMENT", amount = 2000), op("e3", desc = "وصف فيه\tتاب و\nسطر جديد"))
        val r = SharedBox.decode(file(ops), "box-1")
        assertTrue(r.ok, "read failed: ${r.error}")
        assertEquals("box-1", r.file!!.header.boxId)
        assertEquals(3, r.file!!.ops.size)
        assertEquals("وصف فيه\tتاب و\nسطر جديد", r.file!!.ops[2].description)
        assertTrue(ops[0].sameAs(r.file!!.ops[0]))
    }

    @Test fun anotherBoxIsRefusedWhole() {
        assertEquals(SharedBox.ReadError.FOREIGN_BOX, SharedBox.decode(file(listOf(op("e1")), box = "other"), "box-1").error)
    }

    @Test fun aChangedFileIsRefusedByItsChecksum() {
        val text = file(listOf(op("e1"))).replace("5000", "9000")
        assertEquals(SharedBox.ReadError.CHECKSUM, SharedBox.decode(text, "box-1").error)
    }

    @Test fun aNewerFormatIsRefusedRatherThanHalfRead() {
        val text = file(listOf(op("e1"))).replaceFirst("${SharedBox.MAGIC} 1", "${SharedBox.MAGIC} 2")
        assertEquals(SharedBox.ReadError.NEWER_FORMAT, SharedBox.decode(text, "box-1").error)
    }

    @Test fun somethingThatIsNotOurFileIsRefused() {
        assertEquals(SharedBox.ReadError.BAD_MAGIC, SharedBox.decode("hello\n--\nworld", "box-1").error)
        assertEquals(SharedBox.ReadError.CORRUPT, SharedBox.decode("no separator here", "box-1").error)
    }

    @Test fun aFileWithNoBoxYetIsAcceptedWhenTheBookHasNoBox() {
        assertTrue(SharedBox.decode(file(listOf(op("e1")), box = "box-1"), null).ok)
    }

    @Test fun mergeAppliesOnlyWhatIsNewOrNewer() {
        val local = mapOf("e1" to op("e1", updated = 1000L), "e2" to op("e2", updated = 2000L))
        val incoming = listOf(
            op("e1", updated = 1000L),              // same time, same content: already there
            op("e2", updated = 3000L),              // newer: apply
            op("e3"),                               // unknown: new
            op("e4", updated = 500L),               // older than nothing? it is new, so new
        )
        val d = SharedBox.merge(local, incoming, importerNow = 10_000L).toMap()
        assertEquals(SharedBox.Decision.SAME, d["e1"])
        assertEquals(SharedBox.Decision.UPDATE, d["e2"])
        assertEquals(SharedBox.Decision.NEW, d["e3"])
        assertEquals(SharedBox.Decision.NEW, d["e4"])
    }

    @Test fun anOlderCopyNeverOverwritesANewerOne() {
        val local = mapOf("e1" to op("e1", updated = 5000L))
        val d = SharedBox.merge(local, listOf(op("e1", updated = 4000L)), importerNow = 10_000L).toMap()
        assertEquals(SharedBox.Decision.LOCAL_WINS, d["e1"])
    }

    @Test fun aWildClockIsRejectedRatherThanTrusted() {
        val now = 1_000_000L
        val far = op("e9", updated = now + SharedBox.MAX_SKEW_MILLIS + 1)
        assertEquals(SharedBox.Decision.REJECTED_FUTURE, SharedBox.merge(emptyMap(), listOf(far), now).toMap()["e9"])
        val near = op("e8", updated = now + SharedBox.MAX_SKEW_MILLIS - 1)
        assertEquals(SharedBox.Decision.NEW, SharedBox.merge(emptyMap(), listOf(near), now).toMap()["e8"])
    }

    @Test fun theSameInstantBreaksByDeviceSoBothSidesAgree() {
        val a = op("e1", updated = 7000L, device = "dev-a")
        val b = op("e1", updated = 7000L, device = "dev-b")
        // The same pair, seen from either side, produces opposite decisions, so exactly one wins.
        assertEquals(SharedBox.Decision.UPDATE, SharedBox.merge(mapOf("e1" to a), listOf(b), 10_000L).toMap()["e1"])
        assertEquals(SharedBox.Decision.LOCAL_WINS, SharedBox.merge(mapOf("e1" to b), listOf(a), 10_000L).toMap()["e1"])
    }

    @Test fun anEmptyFileIsValidAndChangesNothing() {
        val r = SharedBox.decode(file(emptyList()), "box-1")
        assertTrue(r.ok)
        assertEquals(0, r.file!!.ops.size)
        assertEquals(emptyList(), SharedBox.merge(emptyMap(), r.file!!.ops, 10_000L))
        assertNull(r.error)
    }
}
