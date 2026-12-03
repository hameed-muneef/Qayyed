package app.qayyid

import app.qayyid.domain.ShopName
import org.junit.Assert.assertEquals
import org.junit.Test

/** The refusal line for a too-long party name is the developer's wording, with the real limit in it. */
class PartyNameTooLongTextTest {
    @Test fun theLineIsTheDevelopersWordingWithTheLimitInIt() {
        assertEquals("الاسم يتجاوز الحد المسموح (120 حرفًا)، ولم يُحفظ.", S.errPartyNameTooLong(ShopName.PARTY_MAX))
    }
}
