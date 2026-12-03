package app.qayyid.ui

import app.qayyid.S
import app.qayyid.backup.Qyb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The missing-rates warning follows whether the file carries rates, not whether it is the newest format. */
class RestoreRatesWarningTest {
    @Test fun onlyAFileBelowTheRatesVersionWarnsAboutRates() {
        assertEquals(S.restoreNoRates, restoreRatesWarning(3))
        assertNull(restoreRatesWarning(Qyb.RATES_FROM_VERSION))
        assertNull(restoreRatesWarning(Qyb.FORMAT_VERSION))
    }
}
