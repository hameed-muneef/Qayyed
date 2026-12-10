package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What a created box file's life looks like: kept for a re-share, cleared by age, and capped so the cache stays small.
 */
class BoxFileKeepTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test fun aFileFromYesterdayIsKeptForAReShare() {
        assertEquals(emptyList(), BoxFileKeep.stale(listOf("a.qayyidbox" to now - day), now))
    }

    @Test fun aFileOlderThanTheRetentionIsDeleted() {
        assertEquals(listOf("a.qayyidbox"), BoxFileKeep.stale(listOf("a.qayyidbox" to now - 8 * day), now))
    }

    @Test fun aFileRightOnTheRetentionEdgeIsKept() {
        assertEquals(emptyList(), BoxFileKeep.stale(listOf("a" to now - BoxFileKeep.KEEP_DAYS * day), now))
    }

    @Test fun theNewestAreKeptWhenTheFolderHoldsMoreThanTheCap() {
        // f1 is the newest, f15 the oldest: the three oldest go.
        val files = (1..15).map { "f$it" to now - it * 60_000L }
        assertEquals(listOf("f15", "f14", "f13"), BoxFileKeep.stale(files, now))
    }

    @Test fun aFileDatedInTheFutureIsKeptRatherThanDeleted() {
        assertEquals(emptyList(), BoxFileKeep.stale(listOf("a" to now + day), now))
    }

    @Test fun anEmptyFolderDeletesNothing() {
        assertEquals(emptyList(), BoxFileKeep.stale(emptyList(), now))
    }
}
