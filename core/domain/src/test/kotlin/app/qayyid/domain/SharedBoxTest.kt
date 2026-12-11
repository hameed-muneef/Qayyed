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
        "2026-12-01", "R-$id", null, desc, null, null, "merchant", "", 900L, updated, device)

    private fun file(ops: List<SharedBox.Op>, box: String = "box-1", parties: List<SharedBox.Party> = emptyList(),
                     allocations: List<SharedBox.Allocation> = emptyList()) =
        SharedBox.encode(box, "dev-a", "هاتف سالم", 5000L, "2026-12-01", "2026-12-01", ops, parties, allocations)

    private fun alloc(id: String = "a1", amount: Long = 2000, voided: Long? = null) =
        SharedBox.Allocation(id, "pay-1", "debt-1", amount, 900L, voided, "manual")

    private fun party(id: String, name: String = "سالم", updated: Long = 1000L, device: String = "dev-a") =
        SharedBox.Party(id, name, null, true, false, null, 900L, updated, device)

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
        val newer = SharedBox.FORMAT + 1
        val text = file(listOf(op("e1"))).replaceFirst("${SharedBox.MAGIC} 1", "${SharedBox.MAGIC} $newer")
        assertEquals(SharedBox.ReadError.NEWER_FORMAT, SharedBox.decode(text, "box-1").error)
    }

    // ---- per-currency decimal places in the file ----

    /** The same operation in another currency, so a test can build a file whose amounts are not hundredths. */
    private fun opIn(id: String, currency: String, amount: Long = 1234) =
        SharedBox.Op(id, "DEBT", "p1", "RECEIVABLE", currency, amount, amount, "2026-12-01", "R-$id", null, "دين قديم",
            null, null, "merchant", "", 900L, 1000L, "dev-a")

    @Test fun aTwoDecimalBoxKeepsWritingTheOlderFormatSoAnOlderPhoneStillReadsIt() {
        val text = file(listOf(op("e1"), opIn("e2", "USD")))
        assertTrue(text.startsWith("${SharedBox.MAGIC} 1"), "an all-hundredths file must stay format 1: " + text.lineSequence().first())
        assertTrue(!text.contains("exponents="), "no scale line when every currency is hundredths")
        assertTrue(SharedBox.decode(text, "box-1").ok)
    }

    @Test fun aThreeDecimalAmountRoundTripsWithoutLosingTheThirdDigit() {
        // 1234 fils is 1.234 dinar. The file carries the integer and the scale; nothing divides it on the way.
        val text = file(listOf(opIn("e1", "KWD", 1234)))
        assertTrue(text.startsWith("${SharedBox.MAGIC} ${SharedBox.SCALE_FORMAT}"), text.lineSequence().first())
        assertTrue(text.contains("exponents=KWD:3"), "the scale line names the currency and its decimals")
        val r = SharedBox.decode(text, "box-1")
        assertTrue(r.ok, "read failed: ${r.error}")
        assertEquals(1234L, r.file!!.ops.single().amountMinor)
        assertEquals("1.234", amountText(1234L, Currencies.exponent("KWD")))
    }

    @Test fun aFileWhoseDeclaredScaleDisagreesIsRefusedWholeAndNotRescaled() {
        // The file says its dinars are thousandths; this build reads a dinar as thousandths too, so agree. Now make the
        // file claim two decimals for the same amount: that is a file from a build with a different rule, and reading it
        // would store 12.34 where the other phone meant 1.234. Refused whole.
        val honest = file(listOf(opIn("e1", "KWD", 1234)))
        val lying = honest.replace("exponents=KWD:3", "exponents=KWD:2")
        assertEquals(SharedBox.ReadError.SCALE, SharedBox.decode(lying, "box-1").error)
    }

    @Test fun aLegacyFileNamingACurrencyThisBuildReadsAtAnotherScaleIsRefused() {
        // No build before this one could select a three-decimal currency, so such a file can only be hand-made. It still
        // must not be read as hundredths: the answer is the scale refusal, not a silent 10x error. The head is not part of
        // the checksum, so this is exactly the shape an older build would have written for a dinar book.
        val legacy = file(listOf(opIn("e1", "KWD", 1234))).lines()
            .filterNot { it.startsWith("exponents=") }
            .joinToString("\n")
            .replaceFirst("${SharedBox.MAGIC} ${SharedBox.SCALE_FORMAT}", "${SharedBox.MAGIC} 1")
        assertEquals(SharedBox.ReadError.SCALE, SharedBox.decode(legacy, "box-1").error)
    }

    @Test fun aScaleFileWithNoScaleLineIsRefusedAsCorrupt() {
        val text = file(listOf(opIn("e1", "KWD", 1234))).lines().filterNot { it.startsWith("exponents=") }.joinToString("\n")
        assertEquals(SharedBox.ReadError.CORRUPT, SharedBox.decode(text, "box-1").error)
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

    @Test fun partiesTravelWithTheOperations() {
        val r = SharedBox.decode(file(listOf(op("e1")), parties = listOf(party("p1"), party("p2", name = "ناصر"))), "box-1")
        assertTrue(r.ok, "read failed: ${r.error}")
        assertEquals(2, r.file!!.parties.size)
        assertEquals("ناصر", r.file!!.parties[1].name)
        assertTrue(party("p1").sameAs(r.file!!.parties[0]))
    }

    @Test fun changingAPartyInTheFileBreaksTheChecksum() {
        val text = file(listOf(op("e1")), parties = listOf(party("p1"))).replace("سالم", "مسالم")
        assertEquals(SharedBox.ReadError.CHECKSUM, SharedBox.decode(text, "box-1").error)
    }

    @Test fun partyCountMustMatchTheLines() {
        val text = file(listOf(op("e1")), parties = listOf(party("p1"))).replace("parties=1", "parties=2")
        // The header is not part of the checksum, so this is caught by the count, not the checksum.
        assertEquals(SharedBox.ReadError.CORRUPT, SharedBox.decode(text, "box-1").error)
    }

    @Test fun allocationsTravelWithTheFile() {
        val r = SharedBox.decode(file(listOf(op("e1")), allocations = listOf(alloc(), alloc("a2", amount = 700, voided = 1200L))), "box-1")
        assertTrue(r.ok, "read failed: ${r.error}")
        assertEquals(2, r.file!!.allocations.size)
        assertTrue(alloc().sameAs(r.file!!.allocations[0]))
        assertEquals(1200L, r.file!!.allocations[1].voidedAt)
    }

    @Test fun changingAPlacementInTheFileBreaksTheChecksum() {
        val text = file(listOf(op("e1")), allocations = listOf(alloc())).replace("\t2000\t", "\t9000\t")
        assertEquals(SharedBox.ReadError.CHECKSUM, SharedBox.decode(text, "box-1").error)
    }

    @Test fun allocationCountMustMatchTheLines() {
        val text = file(listOf(op("e1")), allocations = listOf(alloc())).replace("allocations=1", "allocations=2")
        assertEquals(SharedBox.ReadError.CORRUPT, SharedBox.decode(text, "box-1").error)
    }

    @Test fun aPlacementLandsOnceAndAVoidTravelsButNeverComesBack() {
        val local = mapOf(
            "a1" to alloc("a1"),                                  // live here
            "a2" to alloc("a2", voided = 1500L),                  // voided here
            "a3" to alloc("a3"),                                  // live here, but the file says a different amount
        )
        val d = SharedBox.mergeAllocations(local, listOf(
            alloc("a1", voided = 2000L),                          // voided there: void it here too
            alloc("a2"),                                          // live there, voided here: a void is never undone
            alloc("a3", amount = 999),                            // amounts are never rewritten
            alloc("a4"),                                          // not here yet: apply
            alloc("a5", voided = 1600L),                          // already voided there and unknown here: apply as voided
        ))
        assertEquals(listOf(
            SharedBox.Decision.UPDATE,
            SharedBox.Decision.LOCAL_WINS,
            SharedBox.Decision.LOCAL_WINS,
            SharedBox.Decision.NEW,
            SharedBox.Decision.NEW,
        ), d.map { it.second })
    }

    @Test fun anUnchangedPlacementIsAlreadyThere() {
        assertEquals(listOf(SharedBox.Decision.SAME),
            SharedBox.mergeAllocations(mapOf("a1" to alloc()), listOf(alloc())).map { it.second })
    }

    @Test fun partiesFollowTheSameNewestWinsRule() {
        val local = mapOf("p1" to party("p1", name = "سالم", updated = 2000L))
        val d = SharedBox.mergeParties(local, listOf(
            party("p1", name = "سالم علي", updated = 3000L),   // newer: apply
            party("p1", name = "سالم", updated = 1000L),        // older: keep
            party("p2", name = "ناصر"),                          // unknown: new
            party("p3", name = "خالد", updated = 5_000L + SharedBox.MAX_SKEW_MILLIS + 1), // wild clock: rejected
        ), importerNow = 5_000L)
        // Incoming order is preserved, so the two copies of p1 are judged separately: newer wins, older loses.
        assertEquals(listOf(
            SharedBox.Decision.UPDATE,
            SharedBox.Decision.LOCAL_WINS,
            SharedBox.Decision.NEW,
            SharedBox.Decision.REJECTED_FUTURE,
        ), d.map { it.second })
    }
}
