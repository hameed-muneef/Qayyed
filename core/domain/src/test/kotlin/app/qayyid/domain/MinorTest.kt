package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MinorTest {
    @Test fun parsesUpToTwoDecimals() {
        assertEquals(Minor(1250), Minor.parse("12.5", Currencies.DEFAULT_EXPONENT))
        assertEquals(Minor(5), Minor.parse("0.05", Currencies.DEFAULT_EXPONENT))
        assertEquals(Minor(1200), Minor.parse("12", Currencies.DEFAULT_EXPONENT))
        assertNull(Minor.parse("12.345", Currencies.DEFAULT_EXPONENT))
        assertNull(Minor.parse("-1", Currencies.DEFAULT_EXPONENT))
        assertNull(Minor.parse("abc", Currencies.DEFAULT_EXPONENT))
    }

    @Test fun hidesZeroDecimals() {
        assertEquals("12", Minor(1200).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("12.50", Minor(1250).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("0.05", Minor(5).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("12.34", Minor(1234).display(Currencies.DEFAULT_EXPONENT))
    }

    @Test fun arithmeticIsExact() {
        assertEquals(Minor(30), Minor(10) + Minor(20))
        assertEquals(Minor(-10), Minor(10) - Minor(20))
    }
    @Test fun displayKeepsTheMinusSignBelowOneUnit() {
        assertEquals("-0.05", Minor(-5).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("-0.50", Minor(-50).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("-1.50", Minor(-150).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("-12", Minor(-1200).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("0.05", Minor(5).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("0", Minor(0).display(Currencies.DEFAULT_EXPONENT))
        assertEquals("0", Minor(-0L).display(Currencies.DEFAULT_EXPONENT), "a zero amount prints 0, never -0")
        assertEquals("-92233720368547758.08", Minor(Long.MIN_VALUE).display(Currencies.DEFAULT_EXPONENT))
    }
}
