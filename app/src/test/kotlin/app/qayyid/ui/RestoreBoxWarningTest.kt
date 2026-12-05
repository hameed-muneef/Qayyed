package app.qayyid.ui

import app.qayyid.S
import app.qayyid.backup.Qyb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The box warning shows only when the file predates the box and this phone has one. The wording is a placeholder. */
class RestoreBoxWarningTest {
    @Test fun anOlderFileOverABoxWarns() {
        assertEquals(S.restoreNoBox, restoreBoxWarning(4, true))
        assertEquals(S.restoreNoBox, restoreBoxWarning(1, true))
    }

    @Test fun noBoxOnThisPhoneOrAFileThatCarriesOneDoesNotWarn() {
        assertNull(restoreBoxWarning(4, false))
        assertNull(restoreBoxWarning(Qyb.BOX_FROM_VERSION, true))
        assertNull(restoreBoxWarning(Qyb.FORMAT_VERSION, true))
    }
}
