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

    @Test fun theOrderIsTheOneHeAskedForForEveryBookCurrencyTheAuditNamed() {
        // The four books named in the review, spelled out: the book's own currency first, then the dollar, the euro and the riyal, then the
        // Gulf, then the rest of the Arab currencies, then the rest of the world - with the book's currency removed from wherever it would
        // otherwise appear, so a book kept in dollars or riyals does not read its own currency twice.
        val gulf = listOf("AED", "QAR", "KWD", "BHD", "OMR")
        val arab = listOf("YER", "EGP", "JOD", "IQD", "LYD", "TND", "DZD", "MAD", "SDG", "SYP", "LBP", "MRU", "SOS", "DJF", "KMF")
        val rest = listOf("GBP", "TRY", "RUB", "CNY", "JPY", "CHF", "SEK", "NOK", "DKK", "ISK")
        for (book in listOf("USD", "SAR", "KWD", "EGP", "YER")) {
            val expected = listOf(book) + (listOf("USD", "EUR", "SAR") + gulf + arab + rest).filter { it != book }
            val offered = Currencies.offeredFor(book)
            assertEquals("the order for a book kept in " + book, expected, offered.take(expected.size))
            assertEquals("the book's currency repeats for " + book, 1, offered.count { it == book })
        }
    }

    @Test fun theOrderIsTheOneHeAskedForTheDollarTheEuroTheRiyalThenTheGulf() {
        // His order, 17 Dec 2026: the country's currency first, then the dollar, the euro and the Saudi riyal, then the Gulf, then the
        // rest of the Arab currencies, then everything else.
        val offered = Currencies.offeredFor("YER")
        assertEquals("the book's own currency is not first", "YER", offered.first())
        assertEquals("the order after the book's currency is not the one he asked for",
            listOf("USD", "EUR", "SAR", "AED", "QAR", "KWD", "BHD", "OMR"), offered.drop(1).take(8))
        // And the Gulf block is not the last thing in the list: the rest of the world follows the Arab currencies.
        assertTrue("the rest of the world is missing after the Arab currencies", offered.indexOf("GBP") > offered.indexOf("KMF"))
    }

    @Test fun theBookCurrencyIsFirstEvenWhenItIsOneHeNamedAfterIt() {
        // A shop trading in dollars: the dollar leads, and the order he asked for carries on without it repeating.
        val offered = Currencies.offeredFor("USD")
        assertEquals("the dollar did not lead a book kept in dollars", "USD", offered.first())
        assertEquals(listOf("EUR", "SAR", "AED", "QAR", "KWD", "BHD", "OMR"), offered.drop(1).take(7))
        assertEquals("the book's currency repeats in the list", 1, offered.count { it == "USD" })
    }

    @Test fun aCurrencyOutsideTheOfferedListStillLeadsTheList() {
        // A book restored from another phone can hold a code the picker does not offer; it must still be first and still be there.
        val offered = Currencies.offeredFor("ISK")
        assertEquals("ISK is not first", "ISK", offered.first())
        assertEquals("ISK repeats in the list", 1, offered.count { it == "ISK" })
    }
}
