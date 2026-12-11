package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CurrencyPolicyTest {
    /**
     * No plan gate (owner, 11 Dec 2026): every code is allowed on a book with no token, including the ones the old split
     * locked and the ones the app does not know yet.
     */
    @Test fun everyCurrencyIsAllowedOnAFreeBook() {
        assertTrue(CurrencyPolicy.allowed("YER", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("USD", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("SAR", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("EUR", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("KWD", "YER", emptySet(), pro = false))
    }

    /** Nothing is gated, so the plan, the country and the data cannot change the answer. */
    @Test fun thePlanDoesNotChangeTheAnswer() {
        assertTrue(CurrencyPolicy.allowed("SAR", "YER", emptySet(), pro = true))
        assertTrue(CurrencyPolicy.allowed("SAR", "SA", setOf("SAR"), pro = false))
        assertTrue(CurrencyPolicy.allowed(" usd ", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("yer", "SA", emptySet(), pro = false))
    }

    /**
     * The D-11 free rule is dormant, not deleted: it is what the 300-entry model restores, so it still answers the way it
     * always did, including the clause that data wins over the licence.
     */
    @Test fun theDormantFreeRuleStillAnswersForTheThreeHundredModel() {
        assertTrue(CurrencyPolicy.freeAllowed("YER", "YER", emptySet()))
        assertTrue(CurrencyPolicy.freeAllowed("USD", "YER", emptySet()))
        assertTrue(CurrencyPolicy.freeAllowed("SAR", "YER", setOf("SAR")))
        assertFalse(CurrencyPolicy.freeAllowed("SAR", "YER", emptySet()))
    }

    @Test fun countryCurrencyIsNeverSwitchedOff() {
        assertEquals(CurrencyPolicy.Disable.Country, CurrencyPolicy.canDisable("YER", "YER", "USD", "USD", 0))
    }

    @Test fun defaultAndDisplayAreNeverSwitchedOff() {
        assertEquals(CurrencyPolicy.Disable.Default, CurrencyPolicy.canDisable("SAR", "YER", "SAR", "USD", 0))
        assertEquals(CurrencyPolicy.Disable.Display, CurrencyPolicy.canDisable("SAR", "YER", "USD", "SAR", 0))
    }

    /** The count is what the refusal shows, so it must be the real one, not a boolean. */
    @Test fun aCurrencyHoldingRecordsIsRefusedWithTheirCount() {
        assertEquals(CurrencyPolicy.Disable.InUse(7), CurrencyPolicy.canDisable("SAR", "YER", "USD", "USD", 7))
    }

    @Test fun anEmptyForeignCurrencyMayBeSwitchedOff() {
        assertEquals(CurrencyPolicy.Disable.Ok, CurrencyPolicy.canDisable("SAR", "YER", "USD", "USD", 0))
    }
}
