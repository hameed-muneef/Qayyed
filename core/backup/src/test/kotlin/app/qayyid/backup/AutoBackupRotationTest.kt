package app.qayyid.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Rotation must be safe against a folder the merchant also uses: it deletes only files it can prove it wrote
 * (our prefix, a plain yyyy-mm-dd date, our extension) and only the ones beyond the newest KEEP.
 */
class AutoBackupRotationTest {
    private fun e(id: String, name: String, t: Long) = AutoBackup.Entry(id, name, t)

    @Test fun deletesOnlyTheOldestOfOurs() {
        val files = (1..10).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), it * 1000L) } +
            listOf(e("invoice", "invoice-2026-11-01.pdf", 1L), e("manual", "qayyid-manual.qyb", 2L))
        val del = AutoBackup.toDelete(files, BackupMode.BUSINESS)
        assertEquals(3, del.size)
        assertEquals(setOf("d1", "d2", "d3"), del.toSet())
    }

    @Test fun foreignFilesAreNeverDeletedEvenWhenOlderAndMoreNumerous() {
        val foreign = (1..20).map { e("f$it", "qayyid-auto-$it.qyb", it.toLong()) } +
            (1..5).map { e("g$it", "photo-$it.jpg", it.toLong()) } +
            listOf(e("x", "qayyid-auto-2026-13-45.qyb", 1L)) // date shape, impossible date: not ours
        assertEquals(emptyList(), AutoBackup.toDelete(foreign, BackupMode.BUSINESS))
    }

    @Test fun nothingToDoWhenEmptyOrAtOrBelowTheKeep() {
        assertEquals(emptyList(), AutoBackup.toDelete(emptyList<AutoBackup.Entry<String>>(), BackupMode.BUSINESS))
        val exactly = (1..AutoBackup.KEEP).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), it.toLong()) }
        assertEquals(emptyList(), AutoBackup.toDelete(exactly, BackupMode.BUSINESS))
    }

    @Test fun keepCanBeRaisedAndLowered() {
        val files = (1..5).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), it.toLong()) }
        assertEquals(emptyList(), AutoBackup.toDelete(files, BackupMode.BUSINESS, keep = 10))
        assertEquals(setOf("d1", "d2", "d3", "d4"), AutoBackup.toDelete(files, BackupMode.BUSINESS, keep = 1).toSet())
    }

    @Test fun aFileNamedLikeOursButNotDatedIsNotOurs() {
        assertTrue(AutoBackup.isOurs(AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS)))
        assertTrue(AutoBackup.isOurs("qayyid-auto-2026-12-03 (1).qyb")) // duplicate suffix from the storage framework
        listOf("qayyid-auto-.qyb", "qayyid-auto-2026-12-03.qyb.bak", "QAYYID-AUTO-2026-12-03.qyb", "qayyid-auto-03-12-2026.qyb")
            .forEach { assertEquals(false, AutoBackup.isOurs(it), it) }
    }

    @Test fun aSameDayDuplicateCountsAsOursAndSurvivesTheKeep() {
        // A same-day rerun (the catch-up path) can leave a second document with a " (1)" suffix. It is ours, so
        // rotation owns it too; with only two of ours and KEEP=7 nothing is deleted.
        val files = listOf(
            e("old", AutoBackup.fileName("2026-11-20", BackupMode.BUSINESS), 10L),
            e("today", AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS), 20L),
            e("dup", "qayyid-auto-2026-12-03 (1).qyb", 30L),
        )
        assertEquals(emptyList(), AutoBackup.toDelete(files, BackupMode.BUSINESS))
    }

    @Test fun aProviderThatReturnsNoLastModifiedStillKeepsTheNewestByTheDateInTheName() {
        // Every file reads as 0, in cursor order (name ascending): the newest, just written, must survive.
        val files = (1..9).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), 0L) }
        val del = AutoBackup.toDelete(files, BackupMode.BUSINESS)
        assertEquals(setOf("d1", "d2"), del.toSet())
        assertTrue("d9" !in del)
    }

    @Test fun aClockSetBackwardsDoesNotChangeTheOrderAndTheFileJustWrittenIsNeverDeleted() {
        // Eight older-dated files with later modified times, and today's file dated before all of them.
        val old = (10..16).map { e("o$it", AutoBackup.fileName("2026-12-$it", BackupMode.BUSINESS), 1_000L + it) }
        val today = e("today", AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS), 9_999_999L)
        val del = AutoBackup.toDelete(old + today, BackupMode.BUSINESS, justWritten = today.name)
        assertEquals(emptyList(), del) // 8 files, keep 7: the one beyond the keep is the one just written, so it stays
        val without = AutoBackup.toDelete(old + today, BackupMode.BUSINESS)
        assertEquals(listOf("today"), without) // the order follows the names, not the modified times
    }

    @Test fun theFileThatActuallyGotWrittenIsProtectedNotTheNameThatWasAskedFor() {
        // A provider renamed onto a taken name as "... (1).qyb"; ordered by date it would be the oldest beyond the keep.
        val files = (3..9).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), 0L) } +
            e("dup", "qayyid-auto-2026-11-01 (1).qyb", 0L)
        assertEquals(listOf("dup"), AutoBackup.toDelete(files, BackupMode.BUSINESS, justWritten = "qayyid-auto-2026-11-01.qyb"))
        assertEquals(emptyList(), AutoBackup.toDelete(files, BackupMode.BUSINESS, justWritten = "qayyid-auto-2026-11-01 (1).qyb"))
    }
}
