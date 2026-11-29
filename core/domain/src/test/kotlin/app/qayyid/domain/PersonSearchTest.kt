package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonSearchTest {
    @Test fun partialNameMatches() { assertTrue(PersonSearch.matches("سالم أحمد", null, "سا")) }
    @Test fun alefFormsAreEqual() { assertTrue(PersonSearch.matches("أحمد", null, "احمد")); assertTrue(PersonSearch.matches("احمد", null, "أحمد")) }
    @Test fun yaAndTaMarbutaAreEqual() { assertTrue(PersonSearch.matches("مريم علي", null, "على")); assertTrue(PersonSearch.matches("فاطمة", null, "فاطمه")) }
    @Test fun diacriticsIgnored() { assertTrue(PersonSearch.matches("مُحَمَّد", null, "محمد")) }
    @Test fun partOfPhoneMatches() { assertTrue(PersonSearch.matches("علي", "771234567", "7712")); assertTrue(PersonSearch.matches("علي", "771234567", "4567")) }
    @Test fun arabicIndicDigitsMatchPhone() { assertTrue(PersonSearch.matches("علي", "771234567", "٧٧١٢")) }
    @Test fun noMatch() { assertFalse(PersonSearch.matches("علي", "771234567", "خالد")); assertFalse(PersonSearch.matches("علي", "771234567", "999")) }
    @Test fun nameQueryDoesNotMatchPhoneDigitsOfNothing() { assertFalse(PersonSearch.matches("علي", null, "7712")) }
    @Test fun normalizeDigits() { assertEquals("0123", PersonSearch.normalize("٠١٢٣")) }
}
