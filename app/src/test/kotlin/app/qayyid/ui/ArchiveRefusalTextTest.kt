package app.qayyid.ui

import app.qayyid.S
import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The archive refusal's detail. Dead code in this build (nothing can archive yet), tested now so the sentence is not invented later under
 * pressure: it names the side, the amount and the currency, says both when both are open, and names a currency the merchant has hidden.
 */
class ArchiveRefusalTextTest {
    private fun party(id: String) = PartyEntity(id, "علي", null, true, true, null, 1L)

    private fun entry(id: String, type: String, partyId: String, amount: Long, currency: String, side: Side) =
        LedgerEntryEntity(id, "R-$id", type, partyId, side.name, currency, amount,
            if (type == "PAYMENT") -amount else amount, "2026-12-01", null, null, 1L, null, null, "t")

    private fun snap(vararg e: LedgerEntryEntity) = Snapshot(null, listOf("YER"), listOf(party("p")), e.toList())

    @Test fun nothingOpenMeansNoRefusal() {
        assertNull(archiveRefusalText(snap(), "p", listOf("YER")))
    }

    @Test fun theOpenSideIsNamedWithItsAmountAndCurrency() {
        val s = snap(entry("d1", "DEBT", "p", 5_000, "YER", Side.RECEIVABLE))
        val text = archiveRefusalText(s, "p", listOf("YER"))!!
        assertEquals(S.archiveRefused(S.archiveOwes(formatMinor(5_000, "YER"), "YER")), text)
    }

    @Test fun bothSidesOpenSaysBothRatherThanPickingOne() {
        val s = snap(
            entry("d1", "DEBT", "p", 5_000, "YER", Side.RECEIVABLE),
            entry("d2", "DEBT", "p", 3_000, "YER", Side.PAYABLE),
        )
        val text = archiveRefusalText(s, "p", listOf("YER"))!!
        assertTrue("the receivable side is named", text.contains(S.archiveOwes(formatMinor(5_000, "YER"), "YER")))
        assertTrue("and so is the payable side", text.contains(S.archiveOwed(formatMinor(3_000, "YER"), "YER")))
    }

    @Test fun aHiddenCurrencyIsNamedInsteadOfBeingSkipped() {
        // The merchant hid SAR from his lists; the money is still there and still blocks, so the sentence says so rather than going quiet.
        val s = Snapshot(null, listOf("YER", "SAR"), listOf(party("p")),
            listOf(entry("d1", "DEBT", "p", 5_000, "SAR", Side.RECEIVABLE)))
        val text = archiveRefusalText(s, "p", listOf("YER"))!!
        assertTrue("the hidden currency is named", text.contains(S.currencyShort("SAR")))
        assertTrue("and marked as hidden", text.contains(S.archiveCurrencyHidden))
    }
}
