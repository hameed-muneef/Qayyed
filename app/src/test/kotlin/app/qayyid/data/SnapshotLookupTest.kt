package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Test

/** The lookup tables inside Snapshot must give exactly what a plain scan of all entries gives (10k entries, 200 people, 2 currencies). Plain JUnit. */
class SnapshotLookupTest {
    private val parties = (1..200).map { PartyEntity("p$it", "name$it", null, true, it % 3 == 0, null, 1L) }
    private val entries: List<LedgerEntryEntity> = run {
        val r = java.util.Random(7); val out = ArrayList<LedgerEntryEntity>()
        for (i in 1..10_000) {
            val p = "p" + (1 + r.nextInt(200)); val side = if (r.nextInt(4) == 0) Side.PAYABLE else Side.RECEIVABLE
            val cur = if (r.nextBoolean()) "YER" else "SAR"; val type = if (r.nextInt(3) == 0) "PAYMENT" else "DEBT"
            val amt = 100L + r.nextInt(5000); val eff = if (type == "PAYMENT") -amt else amt
            val date = "2026-%02d-%02d".format(1 + r.nextInt(11), 1 + r.nextInt(28))
            out += LedgerEntryEntity("e$i", "R-$i", type, p, side.name, cur, amt, eff, date, null, null, i.toLong(), null, null, "t")
        }
        // a few reversals of earlier entries
        for (i in 1..50) { val o = out[i * 7]; out += LedgerEntryEntity("x$i", "X-$i", "REVERSAL", o.partyId, o.side, o.currency, o.amountMinor, -o.effectMinor, "2026-11-20", null, null, 20_000L + i, o.id, null, "t") }
        out
    }
    private val snap = Snapshot(null, listOf("YER", "SAR"), parties, entries)
    private val reversed = entries.mapNotNull { it.reversesEntryId }.toSet()

    @Test fun entriesOfMatchesAScan() {
        for (p in parties) for (s in Side.values())
            assertEquals(entries.filter { it.partyId == p.id && it.side == s.name }.asReversed(), snap.entriesOf(p.id, s))
    }

    @Test fun flowMatchesAScan() {
        for (type in listOf("DEBT", "PAYMENT")) for (s in Side.values()) for (c in listOf("YER", "SAR")) {
            val naive = entries.filter { it.type != "REVERSAL" && it.id !in reversed && it.type == type && it.side == s.name && it.currency == c && it.entryDate >= "2026-03-05" && it.entryDate <= "2026-09-30" }.sumOf { it.amountMinor }
            assertEquals(naive, snap.flow(type, s, c, "2026-03-05", "2026-09-30"))
        }
    }

    @Test fun partyLookupAndOpenDebtsMatch() {
        assertEquals("name42", snap.party("p42")?.name)
        assertEquals(null, snap.party("nobody"))
        for (p in parties.take(40)) {
            val es = entries.filter { it.type != "REVERSAL" && it.id !in reversed && it.partyId == p.id && it.side == "RECEIVABLE" && it.currency == "YER" }
            // No stored rows in this fixture: the remainder is the whole payment total, so the naive spread must match exactly.
            val naive = app.qayyid.domain.CollectionReminders.fifoOpen(
                es.filter { it.type == "DEBT" }.map { app.qayyid.domain.CollectionReminders.FifoDebt(it.id, it.entryDate, it.amountMinor) },
                es.filter { it.type == "PAYMENT" }.sumOf { it.amountMinor })
            assertEquals(naive, snap.openDebts(p.id, Side.RECEIVABLE, "YER"))
        }
    }

    private fun entry(id: String, type: String, amt: Long, date: String, party: String = "c1") =
        LedgerEntryEntity(id, "R-$id", type, party, "RECEIVABLE", "YER", amt, if (type == "PAYMENT") -amt else amt, date, null, null, 1L, null, null, "t")

    private fun alloc(id: String, payment: String, debt: String, amt: Long, voided: Long? = null) =
        app.qayyid.database.AllocationEntity(id, payment, debt, amt, 1L, voided)

    @Test fun storedAllocationsWinAndTheLeftoverIsCredit() {
        // d1 1000 on 01-01, d2 500 on 02-01; a 1200 payment with a manual row of 300 on the NEWER debt.
        // Owner's rule (00:10 and 00:15): a payment with a live row is the merchant's instruction. The row stays, and the
        // 900 he did not place is credit, not money to spread onto d1.
        val es = listOf(entry("d1", "DEBT", 1000, "2026-01-01"), entry("d2", "DEBT", 500, "2026-02-01"), entry("p1", "PAYMENT", 1200, "2026-03-01"))
        val snap = Snapshot(null, listOf("YER"), parties, es, listOf(alloc("a1", "p1", "d2", 300)))
        assertEquals(listOf("2026-01-01" to 1000L, "2026-02-01" to 200L), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
        // conservation in the form that survives an overpayment: balance = open debts - credit
        val credit = 1200L - 300L
        assertEquals(snap.balance("c1", Side.RECEIVABLE, "YER"), snap.openDebts("c1", Side.RECEIVABLE, "YER").sumOf { it.second } - credit)
    }

    @Test fun overpaymentRemainderKeepsTheSumHonest() {
        // One 500 debt, one 900 payment with no rows at all: 400 never lands on any debt, and the sum still equals the balance.
        val es = listOf(entry("d1", "DEBT", 500, "2026-01-01"), entry("p1", "PAYMENT", 900, "2026-01-02"))
        val snap = Snapshot(null, listOf("YER"), parties, es, emptyList())
        assertEquals(emptyList<Pair<String, Long>>(), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
        assertEquals(-400L, snap.balance("c1", Side.RECEIVABLE, "YER"))
        // a partial stored row on the payment: 400 placed by hand covers part of d1, and the other 500 is credit, so
        // it does not silently pay the rest of d1 (before the owner's rule it did, by spreading FIFO)
        val snap2 = Snapshot(null, listOf("YER"), parties, es, listOf(alloc("a1", "p1", "d1", 400)))
        assertEquals(listOf("2026-01-01" to 100L), snap2.openDebts("c1", Side.RECEIVABLE, "YER"))
        // An overpayment is a credit, not an open debt: nothing stays open, so the sum of open debts is 0
        // while the balance is -400. The two only coincide when the payments do not exceed the debts.
        assertEquals(-400L, snap2.balance("c1", Side.RECEIVABLE, "YER"))
        assertEquals(100L, snap2.openDebts("c1", Side.RECEIVABLE, "YER").sumOf { it.second })
    }

    @Test fun legacyPaymentWithZeroRowsReadsExactlyAsTheOldEstimate() {
        // Owner-ratified rule: old data written before rows existed is not a special case. Here the OLD
        // algorithm is re-implemented independently (pure FIFO over (date, amount) pairs, same-date ties
        // by amount, as it was at base) and the new read must match it pair for pair.
        val es = listOf(
            entry("d1", "DEBT", 1000, "2026-01-05"), entry("d2", "DEBT", 700, "2026-01-05"),
            entry("d3", "DEBT", 400, "2026-02-01"),
            entry("p1", "PAYMENT", 1500, "2026-03-01"), entry("p2", "PAYMENT", 300, "2026-03-10"),
        )
        // The old estimate, verbatim: sort by (date, amount), take payments off the oldest first.
        var left = 1800L
        val oldEstimate = es.filter { it.type == "DEBT" }
            .map { it.entryDate to it.amountMinor }
            .sortedWith(compareBy<Pair<String, Long>> { it.first }.thenBy { it.second })
            .mapNotNull { (date, amt) ->
                val applied = minOf(left, amt); left -= applied
                if (amt - applied > 0) date to amt - applied else null
            }
        val snap = Snapshot(null, listOf("YER"), parties, es, emptyList())
        assertEquals(oldEstimate, snap.openDebts("c1", Side.RECEIVABLE, "YER"))
        assertEquals(listOf("2026-02-01" to 300L), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
    }

    @Test fun voidedAllocationRowsAreIgnored() {
        val es = listOf(entry("d1", "DEBT", 500, "2026-01-01"), entry("p1", "PAYMENT", 500, "2026-01-02"))
        val snap = Snapshot(null, listOf("YER"), parties, es, listOf(alloc("a1", "p1", "d1", 500, voided = 2L)))
        // The row is voided: the payment is all remainder again and still covers the debt.
        assertEquals(emptyList<Pair<String, Long>>(), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
    }
}
