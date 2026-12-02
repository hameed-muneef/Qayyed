package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CurrencyPolicyTest {
    @Test fun freeTierAllowsCountryUsdAndAnythingAlreadyUsed() {
        assertTrue(CurrencyPolicy.allowed("YER", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("USD", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("SAR", "YER", setOf("SAR"), pro = false))
        assertFalse(CurrencyPolicy.allowed("SAR", "YER", emptySet(), pro = false))
    }

    @Test fun proAllowsEverything() {
        assertTrue(CurrencyPolicy.allowed("SAR", "YER", emptySet(), pro = true))
        assertTrue(CurrencyPolicy.allowed("EUR", "YER", emptySet(), pro = true))
    }

    /** A lapsed plan must never make the merchant's own records unreachable: data wins over the licence. */
    @Test fun usedCurrencyStaysAllowedAfterThePlanLapses() {
        assertTrue(CurrencyPolicy.allowed("EUR", "YER", setOf("EUR"), pro = false))
    }

    @Test fun codesAreComparedIgnoringCaseAndSpace() {
        assertTrue(CurrencyPolicy.allowed(" usd ", "YER", emptySet(), pro = false))
        assertTrue(CurrencyPolicy.allowed("yer", "YER", emptySet(), pro = false))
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
