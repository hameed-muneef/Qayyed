package app.qayyid.database

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A mode switch is refused while a restore of either book is staged or in flight. The check is a file shape, so it is decided here
 * rather than in the screen: a staging copy or a swap marker means the restore is still going.
 */
class ModeSwitchRefusalTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun anEmptyDirectoryHasNoRestoreStaged() {
        assertFalse(DbSlot.BUSINESS.restoreStagedOrInFlight(tmp.root))
        assertFalse(DbSlot.PERSONAL.restoreStagedOrInFlight(tmp.root))
    }

    @Test fun aStagingCopyIsAStagedRestoreOfThatModeOnly() {
        tmp.newFile(DbSlot.PERSONAL.staging)
        assertTrue(DbSlot.PERSONAL.restoreStagedOrInFlight(tmp.root))
        assertFalse(DbSlot.BUSINESS.restoreStagedOrInFlight(tmp.root))
    }

    @Test fun aSwapMarkerIsARestoreInFlightOfThatModeOnly() {
        tmp.newFile(DbSlot.BUSINESS.marker)
        assertTrue(DbSlot.BUSINESS.restoreStagedOrInFlight(tmp.root))
        assertFalse(DbSlot.PERSONAL.restoreStagedOrInFlight(tmp.root))
    }

    @Test fun aStagedKeyAloneIsNotARestore() {
        // The kept state: a staged key left by an earlier restore, no staging copy and no marker. It must not block a switch.
        val keys = tmp.newFolder("keys")
        DbSlot.BUSINESS.companion(keys).staged.writeText("k")
        assertFalse(DbSlot.BUSINESS.restoreStagedOrInFlight(tmp.root))
    }
}
