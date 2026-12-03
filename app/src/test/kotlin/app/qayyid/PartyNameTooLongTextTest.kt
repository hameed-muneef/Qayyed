package app.qayyid

import app.qayyid.domain.ShopName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The refusal line for a too-long party name is the developer's wording; the limit in it comes from the constant. */
class PartyNameTooLongTextTest {
    @Test fun theLineIsTheDevelopersWordingWithTheLimitFromTheConstant() {
        val line = S.errPartyNameTooLong(ShopName.PARTY_MAX)
        assertEquals("تعذّر الحفظ، فالاسم يتجاوز الحد المسموح (${ShopName.PARTY_MAX} حرفًا). البيانات كما هي.", line)
        // Western digits, and the number is the one the repository enforces (it is not written a second time in the string)
        assertTrue(line.contains("(120 حرفًا)"))
        assertEquals(120, ShopName.PARTY_MAX)
    }
}
