package app.qayyid.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * A restore refusal keeps its code and its cause. The code is a stable slug of the reason - the same refusal reads the same on every run - and
 * carries no digits, so a row count or a currency's decimals cannot travel in it. The cause is what lets a storage failure stay a storage
 * failure instead of being rewritten as malformed input.
 */
class RestoreCodeTest {
    @Test
    fun theCodeIsAStableSlugOfTheReason() {
        assertEquals("row_count_differs_for_ledger_entry", RestoreCodes.of("row count differs for ledger_entry"))
        assertEquals(RestoreCodes.of("balance differs from the manifest"), RestoreCodes.of("balance differs from the manifest"))
    }

    @Test
    fun theCodeCarriesNoDigitsAndNoPunctuation() {
        val code = RestoreCodes.of("a currency declares 3 decimals; expected 2")
        assertFalse("no digits", code.any { it.isDigit() })
        assertTrue("letters and underscores only", code.all { it.isLetter() || it == '_' })
    }

    @Test
    fun twoDifferentRefusalsDoNotShareACode() {
        assertNotEquals(RestoreCodes.of("audit chain is broken"), RestoreCodes.of("audit head differs from the manifest"))
    }

    @Test
    fun aRefusalKeepsItsCauseAndItsCode() {
        val cause = IOException("ENOSPC")
        val e = RestoreFailedException("manifest is malformed", cause)
        assertEquals(cause, e.cause)
        assertEquals("manifest_is_malformed", e.code)
        assertEquals("manifest is malformed", e.reason)
    }

    @Test
    fun aRefusalWithNoCauseStillHasACode() {
        val e = RestoreFailedException("audit chain is broken")
        assertEquals(null, e.cause)
        assertEquals("audit_chain_is_broken", e.code)
    }
}
