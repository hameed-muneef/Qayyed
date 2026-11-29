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
            val naive = app.qayyid.domain.CollectionReminders.fifoOpen(es.filter { it.type == "DEBT" }.map { it.entryDate to it.amountMinor }, es.filter { it.type == "PAYMENT" }.sumOf { it.amountMinor })
            assertEquals(naive, snap.openDebts(p.id, Side.RECEIVABLE, "YER"))
        }
    }
}
