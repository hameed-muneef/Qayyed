package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MinorTest {
    @Test fun parsesUpToTwoDecimals() {
        assertEquals(Minor(1250), Minor.parse("12.5"))
        assertEquals(Minor(5), Minor.parse("0.05"))
        assertEquals(Minor(1200), Minor.parse("12"))
        assertNull(Minor.parse("12.345"))
        assertNull(Minor.parse("-1"))
        assertNull(Minor.parse("abc"))
    }

    @Test fun hidesZeroDecimals() {
        assertEquals("12", Minor(1200).display())
        assertEquals("12.5", Minor(1250).display())
        assertEquals("0.05", Minor(5).display())
        assertEquals("12.34", Minor(1234).display())
    }

    @Test fun arithmeticIsExact() {
        assertEquals(Minor(30), Minor(10) + Minor(20))
        assertEquals(Minor(-10), Minor(10) - Minor(20))
    }
}
