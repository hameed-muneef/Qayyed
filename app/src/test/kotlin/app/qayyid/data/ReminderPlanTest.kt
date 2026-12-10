package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.CollectionReminders
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reminder plan as a set of accounts: which (party, side, currency) accounts one run can name.
 *
 * The plan must name every account that has something open, exactly once, and never an account that has nothing open.
 * The cases that matter are the ones across parties and across currencies, plus the currency that holds a debt but is
 * not in the book's enabled list: a merged entry from the other phone can land in a currency this phone never enabled,
 * and the plan reads the open debts itself, so it must not depend on that list.
 *
 * NOT RUN: written against 79c014d3ac68bc7a47bf4469dc92e3d8c2a581b6 and never executed here.
 */
class ReminderPlanTest {
    private val today = "2026-12-01"

    private fun party(id: String, name: String, customer: Boolean = true, supplier: Boolean = false, archived: Long? = null) =
        PartyEntity(id, name, null, customer, supplier, archived, 1L)

    private fun entry(id: String, partyId: String, type: String, currency: String, amount: Long,
                      side: Side = Side.RECEIVABLE, date: String = "2026-01-01") =
        LedgerEntryEntity(id, "R-$id", type, partyId, side.name, currency, amount,
            if (type == "PAYMENT") -amount else amount, date, null, null, 1L, null, null, "t")

    private fun plan(snap: Snapshot) =
        ReminderPlanner.due(snap, state = { CollectionReminders.ReminderState() }, today = today, dueAfterDays = 30)

    private fun keys(snap: Snapshot) = ReminderPlanner.accountKeys(snap)

    @Test fun oneAccountPerCurrencyAndNeverTheSameAccountTwice() {
        val parties = listOf(party("c1", "Salem"))
        val entries = listOf(
            entry("d1", "c1", "DEBT", "YER", 500),
            entry("d2", "c1", "DEBT", "SAR", 700),
            entry("d3", "c1", "DEBT", "YER", 300),
        )
        val snap = Snapshot(null, listOf("YER", "SAR"), parties, entries)

        val due = plan(snap)
        assertEquals(listOf("c1|RECEIVABLE|SAR", "c1|RECEIVABLE|YER"), due.map { it.key }.sorted())
        assertEquals(2, keys(snap).size)
        assertEquals("the plan names every account the settings hold state for", keys(snap).sorted(), due.map { it.key }.sorted())
        assertEquals(listOf("Salem"), due.map { it.name }.distinct())
    }

    /**
     * A currency that holds an open debt but is not in the book's enabled list is still an account with money on it.
     * A shared-box merge writes the entry without creating a currency row on this phone (LedgerRepository.applyEntry),
     * so this state is reachable, and the snapshot's own rule is that every money surface reads the currencies that hold
     * data rather than the enabled list.
     */
    @Test fun aCurrencyThatHoldsAnOpenDebtIsPlannedEvenWhenTheEnabledListDoesNotNameIt() {
        val parties = listOf(party("c1", "Salem"))
        val entries = listOf(entry("d1", "c1", "DEBT", "SAR", 700))
        val snap = Snapshot(null, listOf("YER"), parties, entries)

        assertEquals(listOf("SAR"), snap.inUseCurrencies)
        assertTrue("the snapshot holds the open SAR debt", snap.openDebts("c1", Side.RECEIVABLE, "SAR").isNotEmpty())
        assertEquals(listOf("c1|RECEIVABLE|SAR"), plan(snap).map { it.key })
    }

    @Test fun twoCustomersWithTheSameNameAreTwoAccounts() {
        val parties = listOf(party("c1", "Ali"), party("c2", "Ali"))
        val entries = listOf(entry("d1", "c1", "DEBT", "YER", 500), entry("d2", "c2", "DEBT", "YER", 500))
        val due = plan(Snapshot(null, listOf("YER"), parties, entries))
        assertEquals(listOf("c1", "c2"), due.map { it.partyId }.sorted())
    }

    @Test fun anAccountWithNothingOpenIsNotPlanned() {
        val parties = listOf(party("c1", "Salem"), party("c2", "Nadia"))
        val entries = listOf(
            entry("d1", "c1", "DEBT", "YER", 500),
            entry("p1", "c1", "PAYMENT", "YER", 500),
            entry("d2", "c2", "DEBT", "YER", 400),
            entry("p2", "c2", "PAYMENT", "YER", 400),
        )
        val snap = Snapshot(null, listOf("YER"), parties, entries)
        assertEquals(emptyList<String>(), keys(snap))
        assertEquals(emptyList<ReminderPlanner.Due>(), plan(snap))
    }

    @Test fun theSupplierSideOfAMixedPartyIsNotACollectionReminder() {
        val parties = listOf(party("c1", "Ali", customer = true, supplier = true))
        val entries = listOf(
            entry("d1", "c1", "DEBT", "YER", 500),
            entry("d2", "c1", "DEBT", "YER", 900, side = Side.PAYABLE),
        )
        val due = plan(Snapshot(null, listOf("YER"), parties, entries))
        assertEquals(listOf("c1|RECEIVABLE|YER"), due.map { it.key })
    }

    @Test fun anArchivedCustomerIsNotPlanned() {
        val parties = listOf(party("c1", "Salem", archived = 99L))
        val entries = listOf(entry("d1", "c1", "DEBT", "YER", 500))
        assertEquals(emptyList<ReminderPlanner.Due>(), plan(Snapshot(null, listOf("YER"), parties, entries)))
    }

    @Test fun aDebtInsideTheGracePeriodIsHeldBackAndItsAccountStillHasState() {
        val parties = listOf(party("c1", "Salem"), party("c2", "Nadia"))
        val entries = listOf(
            entry("d1", "c1", "DEBT", "YER", 500, date = "2026-11-25"), // 6 days old: inside the 30-day rule
            entry("d2", "c2", "DEBT", "YER", 500, date = "2026-01-01"),
        )
        val snap = Snapshot(null, listOf("YER"), parties, entries)
        assertEquals(listOf("c1|RECEIVABLE|YER", "c2|RECEIVABLE|YER"), keys(snap).sorted())
        assertEquals(listOf("c2"), plan(snap).map { it.partyId })
    }
}
