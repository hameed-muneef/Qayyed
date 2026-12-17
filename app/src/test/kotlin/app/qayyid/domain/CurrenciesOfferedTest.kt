package app.qayyid.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one ordered list every currency picker offers (owner, 17 Dec 2026): the book's own currency first, then the ones this build offers
 * in their order, then every other code the table knows - and never a duplicate, never a missing code.
 */
class CurrenciesOfferedTest {

    @Test fun theBookCurrencyComesFirstThenTheOfferedOnesThenTheRest() {
        val offered = Currencies.offeredFor("SAR")
        assertEquals("the book's own currency is not first", "SAR", offered.first())
        // The offered list follows, in its own order, without the book's currency repeating.
        assertEquals("the offered list after the book's currency is not Currencies.pickable",
            Currencies.pickable.filter { it != "SAR" }, offered.drop(1).take(Currencies.pickable.size - 1))
        // Then the rest of the table, so a currency outside the offered list is still reachable.
        assertTrue("the table's other codes are not all offered", offered.toSet().containsAll(Currencies.codes))
        assertEquals("the list carries a duplicate", offered.size, offered.distinct().size)
    }

    @Test fun aBookWithNoCurrencyStillGetsTheWholeList() {
        val offered = Currencies.offeredFor(null)
        assertEquals("an empty book currency changed the list", Currencies.pickable, offered.take(Currencies.pickable.size))
        assertTrue("the table's codes are missing without a book currency", offered.toSet().containsAll(Currencies.codes))
    }

    @Test fun aCurrencyOutsideTheOfferedListStillLeadsTheList() {
        // A book restored from another phone can hold a code the picker does not offer; it must still be first and still be there.
        val offered = Currencies.offeredFor("ISK")
        assertEquals("ISK is not first", "ISK", offered.first())
        assertEquals("ISK repeats in the list", 1, offered.count { it == "ISK" })
    }
}
