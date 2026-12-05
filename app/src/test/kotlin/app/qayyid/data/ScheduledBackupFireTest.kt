package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The order one nightly fire works in. A run the system kills must cost one night, never the alarm chain: the chain
 * stopped for good before this rule, because the next alarm was only armed after the run returned, and a killed run
 * never returns. The two cases here are the two ways the order can be lost.
 */
class ScheduledBackupFireTest {

    @Test fun theNextNightIsArmedBeforeTheRunStarts() {
        val order = ArrayList<String>()
        ScheduledBackup.fire(armNext = { order += "arm" }, run = { order += "run" })
        assertEquals(listOf("arm", "run"), order)
    }

    @Test fun anArmThatFailsStillLetsTheRunHappen() {
        val order = ArrayList<String>()
        ScheduledBackup.fire(armNext = { order += "arm"; throw IllegalStateException("no alarm") }, run = { order += "run" })
        assertEquals(listOf("arm", "run"), order)
    }
}
