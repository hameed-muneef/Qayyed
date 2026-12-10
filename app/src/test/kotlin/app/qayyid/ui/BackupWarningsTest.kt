package app.qayyid.ui

import app.qayyid.S
import app.qayyid.data.ScheduledBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * What Home says about the backups: nothing while the feature is off or everything is fine, the existing failure sentence after a
 * failed run, and the existing stale sentence once the chain is past its threshold. No new wording, and no line invented here.
 */
class BackupWarningsTest {
    private val zone: ZoneId = ZoneId.systemDefault()
    private fun at(day: Int): Long = LocalDate.of(2026, 12, day).atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun nothingIsSaidWhileTheFeatureIsOff() {
        assertEquals(emptyList<String>(), backupWarningLines(on = false, lastStatus = ScheduledBackup.STATUS_FAILED, lastOkAt = at(1), now = at(10)))
    }

    @Test fun aHealthyChainSaysNothing() {
        assertEquals(emptyList<String>(), backupWarningLines(on = true, lastStatus = "ok", lastOkAt = at(9), now = at(10)))
    }

    @Test fun aFailedRunAndAStoppedChainAreBothSaid() {
        val both = backupWarningLines(on = true, lastStatus = ScheduledBackup.STATUS_FAILED, lastOkAt = at(1), now = at(10))
        assertEquals("the failure first, then the stale line", 2, both.size)
        assertEquals(S.backupFailed, both[0])
        assertTrue("the stale line carries the number of days", both[1].contains("9"))
        val failedOnly = backupWarningLines(on = true, lastStatus = ScheduledBackup.STATUS_FAILED, lastOkAt = at(9), now = at(10))
        assertEquals(listOf(S.backupFailed), failedOnly)
        val staleOnly = backupWarningLines(on = true, lastStatus = "ok", lastOkAt = at(1), now = at(10))
        assertEquals(1, staleOnly.size)
        assertTrue(staleOnly[0].startsWith(S.autoBackupStale(9).substringBefore(" ")))
    }

    /** A feature that never ran says nothing about a stopped chain: there is nothing to have stopped. */
    @Test fun aChainThatNeverRanIsNotAStoppedChain() {
        assertEquals(emptyList<String>(), backupWarningLines(on = true, lastStatus = null, lastOkAt = 0L, now = at(10)))
    }
}
