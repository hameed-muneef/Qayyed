package app.qayyid.data

import app.qayyid.database.BusinessEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Two rules Fateh's second screen batch named (13 Dec 2026): the display currency is always one the book has, and a restore adopts
 * the restored book's box only on a phone that has no box of its own.
 */
class DisplayBaseAndBoxIdentityTest {

    private fun book(country: String, currencies: List<String>, fxBase: String = "") = Snapshot(
        BusinessEntity(name = "متجر", country = country, createdAt = 0L, fxBase = fxBase),
        currencies, emptyList(), emptyList(),
    )

    @Test
    fun changingTheCountryDoesNotPointTheDisplayAtACurrencyTheBookLacks() {
        // The book holds YER only; the country is now SA, whose currency is SAR.
        assertEquals("YER", book("SA", listOf("YER")).displayBase)
    }

    @Test
    fun theCountryCurrencyIsStillTheDisplayWhenTheBookHasIt() {
        assertEquals("SAR", book("SA", listOf("YER", "SAR")).displayBase)
    }

    @Test
    fun aStoredBaseTheBookNoLongerHasFallsBackToACurrencyItDoes() {
        assertEquals("YER", book("YE", listOf("YER"), fxBase = "USD").displayBase)
    }

    @Test
    fun aRestoreAdoptsTheBoxOnAPhoneThatHasNone() {
        assertEquals("BOXCODE2" to "صندوق", boxIdentityToAdopt(null, listOf("BOXCODE2" to "صندوق")))
    }

    @Test
    fun aPhoneAlreadyInABoxKeepsItsOwn() {
        assertNull(boxIdentityToAdopt("MYBOX234", listOf("OTHERBOX" to "صندوق آخر")))
    }

    @Test
    fun anAmbiguousRestoredBookIsNotAdopted() {
        assertNull(boxIdentityToAdopt(null, listOf("A" to "one", "B" to "two")))
    }
}
