package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Test

/** The collapsed card's currency count uses Arabic number agreement, and the digits are isolated like every other count. */
class CurrenciesCountTest {
    @Test fun oneTwoFewAndMany() {
        assertEquals("عملة واحدة", S.currenciesCount(1))
        assertEquals("عملتان", S.currenciesCount(2))
        assertEquals("\u20663\u2069 عملات", S.currenciesCount(3))
        assertEquals("\u206610\u2069 عملات", S.currenciesCount(10))
        assertEquals("\u206611\u2069 عملة", S.currenciesCount(11))
        assertEquals("\u206650\u2069 عملة", S.currenciesCount(50))
    }
}
