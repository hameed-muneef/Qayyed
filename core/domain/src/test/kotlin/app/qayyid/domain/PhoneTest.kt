package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PhoneTest {
    @Test fun localNumberGetsTheShopCountryCode() {
        assertEquals("967771234567", Phone.international("771234567", "YE"))
        assertEquals("201001234567", Phone.international("01001234567", "EG"))
        assertEquals("966501234567", Phone.international("0501234567", "SA"))
    }
    @Test fun internationalFormsKeepTheirCode() {
        assertEquals("967771234567", Phone.international("+967 771 234 567", "EG"))
        assertEquals("967771234567", Phone.international("00967771234567", "EG"))
    }
    @Test fun arabicIndicDigitsWork() { assertEquals("967771234567", Phone.international("٧٧١٢٣٤٥٦٧", "YE")) }
    @Test fun junkIsRefused() {
        assertNull(Phone.international("", "YE")); assertNull(Phone.international("abc", "YE"))
        assertNull(Phone.international("12", "YE")); assertNull(Phone.international("771234567", null))
        assertNull(Phone.international("+1234567890123456789", "YE"))
    }
    @Test fun dialableKeepsPlusAndDigitsOnly() {
        assertEquals("+967771234567", Phone.dialable("+967 771-234-567")); assertEquals("771234567", Phone.dialable("771234567")); assertNull(Phone.dialable("12"))
    }
}
