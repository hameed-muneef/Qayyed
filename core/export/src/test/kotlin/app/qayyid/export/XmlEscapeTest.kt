package app.qayyid.export

import kotlin.test.Test
import kotlin.test.assertEquals

class XmlEscapeTest {
    @Test fun dropsIllegalXmlCharactersAndLoneSurrogates() {
        assertEquals("ab", XlsxStatement.esc("a\u0000\u0008b"))
        assertEquals("ab", XlsxStatement.esc("a\uD800b"))          // lone high surrogate
        assertEquals("ab", XlsxStatement.esc("a\uDC00b"))          // lone low surrogate
        assertEquals("ab", XlsxStatement.esc("a\uFFFEb\uFFFF"))
        assertEquals("a\uD83D\uDE00b", XlsxStatement.esc("a\uD83D\uDE00b")) // a valid pair is kept
        assertEquals("a\tb\nc", XlsxStatement.esc("a\tb\nc"))
        assertEquals("&amp;&lt;&gt;&quot;", XlsxStatement.esc("&<>\""))
    }
}
