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
        val files = (1..10).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it)), it * 1000L) } +
            listOf(e("invoice", "invoice-2026-11-01.pdf", 1L), e("manual", "qayyid-manual.qyb", 2L))
        val del = AutoBackup.toDelete(files)
        assertEquals(3, del.size)
        assertEquals(setOf("d1", "d2", "d3"), del.toSet())
    }

    @Test fun foreignFilesAreNeverDeletedEvenWhenOlderAndMoreNumerous() {
        val foreign = (1..20).map { e("f$it", "qayyid-auto-$it.qyb", it.toLong()) } +
            (1..5).map { e("g$it", "photo-$it.jpg", it.toLong()) } +
            listOf(e("x", "qayyid-auto-2026-13-45.qyb", 1L)) // date shape, impossible date: not ours
        assertEquals(emptyList(), AutoBackup.toDelete(foreign))
    }

    @Test fun nothingToDoWhenEmptyOrAtOrBelowTheKeep() {
        assertEquals(emptyList(), AutoBackup.toDelete(emptyList<AutoBackup.Entry<String>>()))
        val exactly = (1..AutoBackup.KEEP).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it)), it.toLong()) }
        assertEquals(emptyList(), AutoBackup.toDelete(exactly))
    }

    @Test fun keepCanBeRaisedAndLowered() {
        val files = (1..5).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it)), it.toLong()) }
        assertEquals(emptyList(), AutoBackup.toDelete(files, keep = 10))
        assertEquals(setOf("d1", "d2", "d3", "d4"), AutoBackup.toDelete(files, keep = 1).toSet())
    }

    @Test fun aFileNamedLikeOursButNotDatedIsNotOurs() {
        assertTrue(AutoBackup.isOurs(AutoBackup.fileName("2026-12-03")))
        assertTrue(AutoBackup.isOurs("qayyid-auto-2026-12-03 (1).qyb")) // duplicate suffix from the storage framework
        listOf("qayyid-auto-.qyb", "qayyid-auto-2026-12-03.qyb.bak", "QAYYID-AUTO-2026-12-03.qyb", "qayyid-auto-03-12-2026.qyb")
            .forEach { assertEquals(false, AutoBackup.isOurs(it), it) }
    }

    @Test fun aSameDayDuplicateCountsAsOursAndSurvivesTheKeep() {
        // A same-day rerun (the catch-up path) can leave a second document with a " (1)" suffix. It is ours, so
        // rotation owns it too; with only two of ours and KEEP=7 nothing is deleted.
        val files = listOf(
            e("old", AutoBackup.fileName("2026-11-20"), 10L),
            e("today", AutoBackup.fileName("2026-12-03"), 20L),
            e("dup", "qayyid-auto-2026-12-03 (1).qyb", 30L),
        )
        assertEquals(emptyList(), AutoBackup.toDelete(files))
    }
}
