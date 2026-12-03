package app.qayyid.ui

import app.qayyid.S
import app.qayyid.database.AllocationEntity
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.data.Snapshot
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reminder sentence as it goes to WhatsApp. A Latin name inside an Arabic sentence is wrapped so the words after it
 * keep their place; an Arabic name is left exactly as typed; and when there is no name the sentence is built without
 * one, never with the app's or the shop's.
 */
class ReminderNameTest {
    @Test fun anArabicNameIsLeftExactlyAsTyped() {
        assertEquals("علي", isolateName("علي"))
        assertEquals("عبد الله", isolateName("عبد الله"))
    }

    @Test fun aLatinNameIsIsolatedInsideTheSentence() {
        val wrapped = isolateName("Ahmed Ali")
        assertEquals("\u2066Ahmed Ali\u2069", wrapped)
        // The whole sentence, built by the same function the reminder sheet and the link ask: the name sits inside the
        // isolate and the amount and currency stay outside it, in their own order.
        assertEquals(
            "السلام عليكم \u2066Ahmed Ali\u2069، تذكير ودّي بأن المبلغ المستحق 5,000 ر.ي. شكرًا لك.",
            reminderMessageText("Ahmed Ali", 500_000, "YER"),
        )
    }

    /**
     * The reminder states what the customer OWES, which is his open debts, not his balance. A customer with 500 open and
     * 400 the shop holds for him gets a message naming 500 and nothing else: the held credit is his money, and a reminder
     * that netted it off would understate the debt or read as if he had paid it.
     *
     * The case: two debts of 500 and a payment of 900 placed by hand on the older one. The balance is 100, the open debt
     * is 500, and the shop holds 400. The message is built from the collection row the reminder screen itself uses.
     */
    @Test fun theReminderStatesTheOpenDebtAndNeverTheHeldCredit() {
        val party = PartyEntity("p1", "علي", null, true, false, null, 1L)
        fun entry(id: String, type: String, amount: Long, effect: Long, date: String) =
            LedgerEntryEntity(id, "R-$id", type, "p1", Side.RECEIVABLE.name, "YER", amount, effect, date, null, null, 1L, null, null, "t", "")
        val snap = Snapshot(
            null, listOf("YER"), listOf(party),
            listOf(
                entry("d1", "DEBT", 50_000, 50_000, "2026-11-01"),
                entry("d2", "DEBT", 50_000, 50_000, "2026-11-02"),
                entry("e3", "PAYMENT", 90_000, -90_000, "2026-11-03"),
            ),
            allocations = listOf(AllocationEntity("a1", "e3", "d1", 50_000, 1L, null, AllocationEntity.ORIGIN_MANUAL)),
        )
        val item = snap.collection(java.time.LocalDate.parse("2026-12-01")).single()
        assertEquals("what he owes is his open debts", 50_000L, item.openMinor)
        assertEquals("and the money the shop holds for him is carried apart", 40_000L, item.heldMinor)

        val message = reminderMessageText(item.name, item.openMinor, item.currency)
        assertEquals("السلام عليكم علي، تذكير ودّي بأن المبلغ المستحق 500 ر.ي. شكرًا لك.", message)
        assertFalse("the held credit is his money, not a discount: $message", message.contains("400"))
        assertFalse("nor is the balance netted into it: $message", message.contains("100"))
    }

    @Test fun aNameWithNoLettersAtAllIsNotTreatedAsLatin() {
        assertEquals("١٢٣", isolateName("١٢٣"))
    }

    @Test fun whatTheSheetShowsIsWhatWhatsAppReceives() {
        val message = reminderMessageText("Ahmed Ali", 500_000, "YER")
        // The sheet shows [message]; the link carries it through its own encoding. Decoded back, it must be the same
        // string, character for character, isolate included: a merchant reading one thing and sending another is the
        // exact failure this pins.
        val link = app.qayyid.domain.Phone.whatsappLink("967771234567", message)
        val carried = java.net.URLDecoder.decode(link.substringAfter("?text="), "UTF-8")
        assertEquals(message, carried)
        assertTrue("the isolate around a Latin name must travel", carried.contains("\u2066Ahmed Ali\u2069"))
    }

    @Test fun theSentenceNeverFallsBackToTheAppName() {
        val text = S.customerReminderText("", "5,000", "ر.ي")
        assertFalse("the app's name must never stand in for a customer", text.contains(S.appName))
        assertFalse(text.contains("قيّد"))
    }
}
