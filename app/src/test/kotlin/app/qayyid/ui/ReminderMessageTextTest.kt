package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Test

/** The collection list and the profile build the reminder with one function, so they cannot say different amounts. */
class ReminderMessageTextTest {
    @Test fun oneCurrencyIsTheSameSentenceFromBothEntryPoints() {
        assertEquals(reminderMessageTextFor("علي", listOf("YER" to 50_000L)), reminderMessageText("علي", 50_000L, "YER"))
    }

    @Test fun twoCurrenciesAreJoinedAndEachFigureIsItsOwnOpenDebt() {
        val text = reminderMessageTextFor("علي", listOf("YER" to 50_000L, "USD" to 1_000L))
        assertEquals(S.customerReminderText("علي", "500 " + S.currencyShort("YER") + " و 10 " + S.currencyShort("USD"), ""), text)
    }
}
