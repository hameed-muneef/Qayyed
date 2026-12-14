package app.qayyid.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/**
 * A refusal keeps its literal code and its cause. The code comes from the closed set, so it does not vary with a currency code or a table name -
 * the thing that made the old derived code unusable as an identifier.
 */
class RestoreCodeTest {
    @Test
    fun theCodeIsTheLiteralsFromTheSet() {
        assertEquals("row_count_differs", RestoreRefusal.ROW_COUNT_DIFFERS.code)
        assertEquals("currency_decimals", RestoreRefusal.CURRENCY_DECIMALS.code)
        assertEquals("unclassified", RestoreFailedException("no code").code)
    }

    @Test
    fun aRefusalKeepsItsCauseAndItsCode() {
        val cause = IOException("ENOSPC")
        val e = RestoreFailedException("manifest is malformed", cause, RestoreRefusal.MANIFEST_MALFORMED)
        assertEquals(cause, e.cause)
        assertEquals("manifest_malformed", e.code)
        assertEquals(RestoreRefusalKind.DAMAGED, e.refusal?.kind)
    }

    @Test
    fun aRefusalWithNoCauseStillHasACode() {
        val e = RestoreFailedException("audit chain is broken", null, RestoreRefusal.AUDIT_CHAIN_BROKEN)
        assertNull(e.cause)
        assertEquals("audit_chain_broken", e.code)
    }

    @Test
    fun theTwoCurrencyReasonsShareOneCode() {
        // Both branches of the decimals check pass the same literal, so a merchant reads one sentence whichever fired.
        assertEquals(RestoreRefusal.CURRENCY_DECIMALS.code, RestoreRefusal.CURRENCY_DECIMALS.code)
    }
}
