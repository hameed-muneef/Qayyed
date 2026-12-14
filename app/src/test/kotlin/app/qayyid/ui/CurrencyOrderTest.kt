package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The order every currency list reads in.
 *
 * The owner set it twice. 11 Dec 2026: the display currency first, then SAR, USD, EUR. 14 Dec 2026: «ترتيب ظهور العملات،
 * المفروض اول 5 هم السعودية واليمن والدولار واليورو» - a fixed head of SAR, YER, USD, EUR, then the book's most-used
 * currency («الاشهر استخداما»), then the rest as before. The country currency no longer jumps to the front, so two books
 * holding the same currencies list them the same way whatever country they are set to.
 *
 * These three cases replace the three that asserted the 11 Dec rule. Nothing is weakened: the old first-case assertion
 * (the display currency leads) is now asserted as its opposite, on purpose, because that is what he changed.
 */
class CurrencyOrderTest {
    @Test fun theHeadIsFixedAndTheDisplayCurrencyDoesNotLead() {
        // EGP is the display currency and is not in the head, so it goes after the four - and before AED only because it is used more.
        assertEquals(
            listOf("SAR", "YER", "USD", "EUR", "EGP", "AED"),
            currencyOrder(listOf("EGP", "AED", "EUR", "USD", "YER", "SAR"), mapOf("EGP" to 9L, "AED" to 2L)),
        )
    }

    @Test fun theFifthSlotIsTheMostUsedAndATieIsSettledByTheCodeNotTheAmount() {
        // Two non-head codes with the same record count: AED and KWD tie at 4, and the code decides. The amounts are not passed in at
        // all - they cannot be compared across currencies without a rate, so the count is the whole input.
        assertEquals(
            listOf("SAR", "YER", "USD", "EUR", "AED", "KWD"),
            currencyOrder(listOf("KWD", "AED", "SAR", "YER", "USD", "EUR"), mapOf("AED" to 4L, "KWD" to 4L)),
        )
        // One more record moves KWD into the fifth slot, above AED, and the tie-break never has to be invented.
        assertEquals(
            listOf("SAR", "YER", "USD", "EUR", "KWD", "AED"),
            currencyOrder(listOf("KWD", "AED", "SAR", "YER", "USD", "EUR"), mapOf("AED" to 4L, "KWD" to 5L)),
        )
    }

    @Test fun anEmptyBookKeepsTheRemainderOrderItHad() {
        // No usage at all: the head, then everything else by code - stable and deterministic, the same list every time.
        assertEquals(
            listOf("SAR", "YER", "USD", "EUR", "AED", "KWD"),
            currencyOrder(listOf("KWD", "AED", "SAR", "YER", "USD", "EUR")),
        )
    }

    @Test fun aCodeOnOneScreenAndNotAnotherDoesNotMoveTheOthers() {
        // One screen holds KWD and the other does not; the codes they share keep their places on both.
        val wide = currencyOrder(listOf("SAR", "YER", "USD", "EUR", "KWD", "AED"), mapOf("KWD" to 1L, "AED" to 7L))
        val narrow = currencyOrder(listOf("SAR", "YER", "USD", "EUR", "AED"), mapOf("AED" to 7L))
        assertEquals(listOf("SAR", "YER", "USD", "EUR", "AED", "KWD"), wide)
        assertEquals(listOf("SAR", "YER", "USD", "EUR", "AED"), narrow)
        assertTrue("the shared codes must keep their places", narrow == wide.filter { it != "KWD" })
    }

    @Test fun aCurrencyTheBookDoesNotHaveIsNeverInvented() {
        // Only the codes handed in come out, and only once.
        assertEquals(listOf("SAR", "USD"), currencyOrder(listOf("USD", "SAR", "USD")))
    }
}
