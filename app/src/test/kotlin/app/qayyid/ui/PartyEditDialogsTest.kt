package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The edit and delete forms' own rules: what may be saved, and what is actually written.
 *
 * Each case is a way the form could quietly write the wrong thing into an audited row: a name that is only spaces, a phone
 * cleared to nothing but spaces saved as a phone number, a reason of spaces recorded as a reason, or a delete button that sends
 * a write the book refuses.
 */
class PartyEditDialogsTest {
    @Test fun aNameIsRequiredAndSpacesAreNotAName() {
        assertFalse("empty is refused", partyEditCanSave(""))
        assertFalse("spaces are refused", partyEditCanSave("   "))
        assertTrue("a name is saved", partyEditCanSave("علي"))
        assertTrue("and so is one with spaces around it", partyEditCanSave("  علي  "))
    }

    @Test fun theNameAndReasonAreTrimmedAndThePhoneBecomesNullWhenCleared() {
        val p = partyEditPayload("  علي  ", "  777123456  ", "  تصحيح الاسم  ")
        assertEquals("علي", p.name)
        assertEquals("777123456", p.phone)
        assertEquals("تصحيح الاسم", p.reason)
    }

    @Test fun aPhoneClearedToSpacesIsNoPhoneRatherThanAnEmptyOne() {
        assertNull(partyEditPayload("علي", "   ", "").phone)
        assertNull(partyEditPayload("علي", "", "").phone)
    }

    @Test fun aReasonLeftEmptyIsNoReasonRatherThanAnEmptyLineInTheLog() {
        assertNull(partyEditPayload("علي", "777", "").reason)
        assertNull(partyEditPayload("علي", "777", "   ").reason)
    }

    @Test fun theDeleteIsOnlyConfirmableWhenNothingIsOpen() {
        assertTrue("nothing open: the delete may go", deleteConfirmEnabled(null))
        assertFalse("money open: the sentence is shown and the button does nothing", deleteConfirmEnabled("باقي عليه 500"))
    }
}
