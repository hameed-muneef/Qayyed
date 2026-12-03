package app.qayyid.ui

import app.qayyid.S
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
        val text = S.customerReminderText(wrapped, "5,000", "ر.ي")
        // The name sits inside the isolate, and the amount and currency stay outside it, in their own order.
        assertTrue(text.contains(wrapped))
        assertTrue(text.contains("5,000"))
        assertTrue(text.contains("ر.ي"))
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
