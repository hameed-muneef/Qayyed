package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The estimate card's colour palettes are three entries long, and its rows are however many currencies the book holds. The
 * fourth currency threw an IndexOutOfBoundsException when the card was opened, which is a crash a four-currency book (YER,
 * SAR, USD, EUR) reaches. The lookup cycles now, and this pins it for more rows than any palette has.
 */
class EstimatePaletteTest {
    private val three = listOf("a", "b", "c")

    @Test fun aRowPastTheEndOfThePaletteWrapsInsteadOfThrowing() {
        assertEquals("a", paletteAt(three, 0))
        assertEquals("c", paletteAt(three, 2))
        assertEquals("a", paletteAt(three, 3))
        assertEquals("b", paletteAt(three, 4))
        assertEquals("c", paletteAt(three, 5))
    }

    @Test fun eightCurrenciesAllGetAColour() {
        // Five is the case that was reported; eight is the practical ceiling for one book's open currencies.
        for (i in 0 until 8) paletteAt(three, i)
    }
}
