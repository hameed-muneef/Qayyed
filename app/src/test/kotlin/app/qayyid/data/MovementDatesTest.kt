package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The two date measures, as Fateh set them out (12 Dec 2026):
 *   «آخر حركة»  the latest effective date of any live movement, and a reversal is a live movement on its own date;
 *   «آخر سداد»  the latest effective date of an unreversed payment, so a reversed payment is not one.
 */
class MovementDatesTest {
    private fun e(id: String, type: String, date: String, party: String = "p1", reverses: String? = null) = LedgerEntryEntity(
        id = id, reference = id, type = type, partyId = party, side = "RECEIVABLE", currency = "YER",
        amountMinor = 1000L, effectMinor = 1000L, entryDate = date, dueDate = null, description = null,
        createdAt = 0L, reversesEntryId = reverses, correctionOfId = null, actor = "test",
    )

    @Test fun theNewestLiveMovementWins() {
        val es = listOf(e("d1", "DEBT", "2026-12-01"), e("d2", "DEBT", "2026-12-05"))
        assertEquals("2026-12-05", MovementDates.lastMovement(es, emptySet(), "p1"))
    }

    @Test fun aReversalIsAMovementOnItsOwnDate() {
        val es = listOf(e("d1", "DEBT", "2026-12-01"), e("r1", "REVERSAL", "2026-12-09", reverses = "d1"))
        assertEquals("2026-12-09", MovementDates.lastMovement(es, setOf("d1"), "p1"))
    }

    @Test fun theRowAReversalReversedIsNoLongerAMovement() {
        // the reversed debt is the newest ordinary row, and it must not be the answer
        val es = listOf(e("d1", "DEBT", "2026-11-20"), e("d2", "DEBT", "2026-12-07"), e("r2", "REVERSAL", "2026-12-08", reverses = "d2"))
        assertEquals("2026-12-08", MovementDates.lastMovement(es, setOf("d2"), "p1"))
        val onlyReversed = listOf(e("d2", "DEBT", "2026-12-07"))
        assertNull("nothing live at all", MovementDates.lastMovement(onlyReversed, setOf("d2"), "p1"))
    }

    @Test fun aReversedPaymentIsNotAPayment() {
        val es = listOf(e("p1", "PAYMENT", "2026-12-02"), e("p2", "PAYMENT", "2026-12-06"), e("r", "REVERSAL", "2026-12-07", reverses = "p2"))
        assertEquals("2026-12-02", MovementDates.lastPayment(es, setOf("p2"), "p1"))
    }

    @Test fun anotherPersonsRowsAreNotThisPersonsMovement() {
        val es = listOf(e("d1", "DEBT", "2026-12-01"), e("d9", "DEBT", "2026-12-10", party = "p2"))
        assertEquals("2026-12-01", MovementDates.lastMovement(es, emptySet(), "p1"))
    }
}
