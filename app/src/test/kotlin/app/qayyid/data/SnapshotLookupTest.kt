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

    @Test fun storedAllocationsWinAndTheRemainderSumsToBalance() {
        // d1 1000 on 01-01, d2 500 on 02-01; a 1200 payment manually allocated 300 to the NEWER debt; 900 has no rows.
        val es = listOf(entry("d1", "DEBT", 1000, "2026-01-01"), entry("d2", "DEBT", 500, "2026-02-01"), entry("p1", "PAYMENT", 1200, "2026-03-01"))
        val snap = Snapshot(null, listOf("YER"), parties, es, listOf(alloc("a1", "p1", "d2", 300)))
        // The stored row covers 300 of d2 first; the 900 remainder spreads oldest-first: 900 of d1.
        assertEquals(listOf("2026-01-01" to 100L, "2026-02-01" to 200L), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
        assertEquals(snap.balance("c1", Side.RECEIVABLE, "YER"), snap.openDebts("c1", Side.RECEIVABLE, "YER").sumOf { it.second })
    }

    @Test fun overpaymentRemainderKeepsTheSumHonest() {
        // One 500 debt, one 900 payment with no rows at all: 400 never lands on any debt, and the sum still equals the balance.
        val es = listOf(entry("d1", "DEBT", 500, "2026-01-01"), entry("p1", "PAYMENT", 900, "2026-01-02"))
        val snap = Snapshot(null, listOf("YER"), parties, es, emptyList())
        assertEquals(emptyList(), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
        assertEquals(-400L, snap.balance("c1", Side.RECEIVABLE, "YER"))
        // a partial stored row on the payment: 400 allocated, 500 remainder covers the debt exactly
        val snap2 = Snapshot(null, listOf("YER"), parties, es, listOf(alloc("a1", "p1", "d1", 400)))
        assertEquals(emptyList(), snap2.openDebts("c1", Side.RECEIVABLE, "YER"))
        assertEquals(snap2.balance("c1", Side.RECEIVABLE, "YER"), snap2.openDebts("c1", Side.RECEIVABLE, "YER").sumOf { it.second })
    }

    /**
     * The old rule, kept here as the reference: payments taken off the oldest debts first, same-date debts ordered by amount.
     * It is what every read used before stored rows existed, so it is what old data must still produce.
     */
    private fun oldEstimate(es: List<LedgerEntryEntity>): List<Pair<String, Long>> {
        var remaining = es.filter { it.type == "PAYMENT" }.sumOf { it.amountMinor }
        val open = ArrayList<Pair<String, Long>>()
        for ((date, amount) in es.filter { it.type == "DEBT" }.map { it.entryDate to it.amountMinor }.sortedWith(compareBy({ it.first }, { it.second }))) {
            var left = amount
            if (remaining > 0) { val applied = minOf(remaining, left); left -= applied; remaining -= applied }
            if (left > 0) open += date to left
        }
        return open
    }

    @Test fun legacyPaymentWithNoRowsReadsExactlyAsTheOldEstimate() {
        // Old data: payments were written before allocation rows existed, so nothing is stored. The figure must be the old
        // estimate, exactly. Distinct dates throughout: with two debts on one date the stored rule orders by id and the old
        // one by amount, which changes WHICH debt a payment covers first, never the sum - that is the only difference, and
        // it is the write path's own order, so stored rows and this spread still agree once rows exist.
        val es = listOf(
            entry("d1", "DEBT", 900, "2026-01-05"), entry("d2", "DEBT", 400, "2026-01-20"), entry("d3", "DEBT", 700, "2026-02-10"),
            entry("p1", "PAYMENT", 500, "2026-02-20"), entry("p2", "PAYMENT", 350, "2026-03-01"),
        )
        val snap = Snapshot(null, listOf("YER"), parties, es, emptyList())
        assertEquals(oldEstimate(es), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
        assertEquals(snap.balance("c1", Side.RECEIVABLE, "YER"), snap.openDebts("c1", Side.RECEIVABLE, "YER").sumOf { it.second })
    }

    @Test fun voidedAllocationRowsAreIgnored() {
        val es = listOf(entry("d1", "DEBT", 500, "2026-01-01"), entry("p1", "PAYMENT", 500, "2026-01-02"))
        val snap = Snapshot(null, listOf("YER"), parties, es, listOf(alloc("a1", "p1", "d1", 500, voided = 2L)))
        // The row is voided: the payment is all remainder again and still covers the debt.
        assertEquals(emptyList(), snap.openDebts("c1", Side.RECEIVABLE, "YER"))
    }
}
