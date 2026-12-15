package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one message to every debtor. Each case is a way it could say something false about money: a customer missing, a currency
 * dropped, two currencies added into a figure that means nothing, or a heading with nobody under it.
 */
class BulkReminderTextTest {
    @Test fun anEmptyListGivesAnEmptyMessageThatIsNeverSent() {
        assertEquals("", bulkReminderText(emptyList()))
    }

    @Test fun everyCustomerGetsOneLineUnderTheHeading() {
        val text = bulkReminderText(
            listOf(
                BulkReminderLine("علي", listOf("YER" to 500_000L)),
                BulkReminderLine("سالم", listOf("YER" to 1_200_000L)),
            ),
        )
        val lines = text.split("\n")
        assertEquals(S.bulkReminderTitle, lines[0])
        assertEquals(3, lines.size)
        assertTrue(lines[1].startsWith("علي: "))
        assertTrue(lines[2].startsWith("سالم: "))
    }

    @Test fun aCustomerInTwoCurrenciesKeepsBothAndTheyAreNeverAdded() {
        val text = bulkReminderText(listOf(BulkReminderLine("علي", listOf("YER" to 500_000L, "USD" to 1_000L))))
        // Two figures, each with its own currency, joined by the app's own «و»: not one sum.
        assertTrue(text.contains(formatMinor(500_000L, "YER").filter { it != '\u2066' && it != '\u2069' }))
        assertTrue(text.contains(formatMinor(1_000L, "USD").filter { it != '\u2066' && it != '\u2069' }))
        assertTrue(text.contains(S.currencyShort("YER")))
        assertTrue(text.contains(S.currencyShort("USD")))
        assertTrue("the two currencies are joined, not added", text.contains(" و "))
    }

    @Test fun theHeadingIsTheAppsOwnAndNotEmpty() {
        assertTrue(S.bulkReminderTitle.isNotBlank())
        assertTrue(S.bulkReminderAction.isNotBlank())
        assertTrue(S.bulkReminderShare.isNotBlank())
    }
}
