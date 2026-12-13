package app.qayyid.domain

import app.qayyid.domain.CollectionReminders.ReminderState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The two clocks, on the owner's rule of 13 Dec 2026: a debt that carries a due date is late from the day after that date,
 * with no N-day wait, and a debt without one keeps exactly the age rule the merchant has always had.
 */
class DueDateReminderTest {
    private val today = "2026-12-13"

    private fun item(date: String, due: String? = null, amount: Long = 100L) =
        CollectionReminders.OpenItem("p", Side.RECEIVABLE, "YER", date, amount, due = due)

    @Test fun aDebtPastItsDueDateIsLateEvenWhenTheAgeRuleWouldStaySilent() {
        // Written yesterday, due yesterday: the age rule with a 30-day setting says nothing at all.
        val byAge = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(item("2026-12-12")), ReminderState(), today, 30)
        assertFalse(byAge.due, "the age rule alone must stay silent here, or this case proves nothing")

        val withDue = CollectionReminders.assess(
            "p", Side.RECEIVABLE, "YER", listOf(item("2026-12-12", due = "2026-12-12")), ReminderState(), today, 30,
        )
        assertTrue(withDue.due, "a debt past its due date is late from the day after it, whatever the N-day setting says")
        assertEquals(today, withDue.nextReminderDate)
    }

    @Test fun aDueDateThatHasNotArrivedKeepsTheAccountQuietWhateverItsAge() {
        // A debt written 200 days ago with a due date still in the future: the merchant named a day, and the app does not
        // overrule it by reminding on age.
        val notYet = CollectionReminders.assess(
            "p", Side.RECEIVABLE, "YER", listOf(item("2026-05-27", due = "2026-12-20")), ReminderState(), today, 30,
        )
        assertFalse(notYet.due)
        assertEquals("2026-12-21", notYet.nextReminderDate)

        // The day itself is not late: the rule is the day AFTER the due date.
        val onTheDay = CollectionReminders.assess(
            "p", Side.RECEIVABLE, "YER", listOf(item("2026-12-01", due = "2026-12-13")), ReminderState(), today, 30,
        )
        assertFalse(onTheDay.due)
        assertEquals("2026-12-14", onTheDay.nextReminderDate)
    }

    @Test fun aDebtWithNoDueDateBehavesExactlyAsBefore() {
        val fresh = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(item("2026-12-12")), ReminderState(), today, 30)
        assertFalse(fresh.due)
        assertEquals("2027-01-12", fresh.nextReminderDate) // entry date + 30 + 1

        val old = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(item("2026-01-01")), ReminderState(), today, 30)
        assertTrue(old.due)
        assertEquals(today, old.nextReminderDate)

        // The N-day setting still moves with the merchant's own number.
        val lenient = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", listOf(item("2026-12-01")), ReminderState(), today, 60)
        assertFalse(lenient.due)
    }

    @Test fun theSpreadKeepsEachOpenDebtsDueDate() {
        val debts = listOf(
            CollectionReminders.FifoDebt("a", "2026-12-01", 500L, reference = "a", due = "2026-12-10"),
            CollectionReminders.FifoDebt("b", "2026-12-02", 500L, reference = "b"),
        )
        // A payment of 200 covers the oldest debt first, and the rest of it stays open with its own due date.
        val open = CollectionReminders.fifoOpenDetailed(debts, 200L)
        assertEquals(listOf("a", "b"), open.map { it.id })
        assertEquals(listOf(300L, 500L), open.map { it.amountMinor })
        assertEquals("2026-12-10", open[0].due)
        assertEquals(null, open[1].due)

        // The plain spread is unchanged: same dates and amounts, which is what every existing caller reads.
        assertEquals(listOf("2026-12-01" to 300L, "2026-12-02" to 500L), CollectionReminders.fifoOpen(debts, 200L))
    }

    @Test fun oneDatedInvoiceDoesNotSilenceTheUndatedInvoiceBesideIt() {
        // A 200-day-old invoice with no due date sits beside one dated for March. The account is late on the undated invoice,
        // and the next fire date is today - not March, which is what a per-account clock produced.
        val items = listOf(item("2026-05-27"), item("2026-12-01", due = "2027-03-01"))
        val a = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", items, ReminderState(), today, 30)
        assertTrue(a.due)
        assertEquals(today, a.nextReminderDate)
    }

    @Test fun oneOldUndatedInvoiceDoesNotPullADatedOneForward() {
        // The undated invoice is 2 days old, the dated one is due on the 20th. Nothing is late, and the first day either can be
        // is the 21st - the dated one - not the undated one's 30-day mark in January.
        val items = listOf(item("2026-12-10", due = "2026-12-20"), item("2026-12-11"))
        val a = CollectionReminders.assess("p", Side.RECEIVABLE, "YER", items, ReminderState(), today, 30)
        assertFalse(a.due)
        assertEquals("2026-12-21", a.nextReminderDate)
    }

    @Test fun theAgeTheAssessmentReportsIsMeasuredFromTheSameDayTheBadgeUses() {
        // Written 200 days ago, due yesterday: its age is one day, so the bucket is fresh. Store.repayment measures the badge
        // from the same day, so the two cannot say two ages for one debt.
        val a = CollectionReminders.assess(
            "p", Side.RECEIVABLE, "YER", listOf(item("2026-05-27", due = "2026-12-12")), ReminderState(), today, 30,
        )
        assertEquals(CollectionReminders.AgeBucket.FRESH, a.bucket)
        assertEquals("2026-12-12", a.oldestOpenDate)
    }
}
