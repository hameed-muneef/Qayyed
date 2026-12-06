package app.qayyid.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Each mode has its own automatic backups in the same folder, so the name has to say which mode a file belongs to
 * and rotation must never count or delete the other mode's files.
 */
class AutoBackupModeTest {
    private fun e(id: String, name: String, t: Long = 0L) = AutoBackup.Entry(id, name, t)

    @Test fun businessKeepsTheOldNameAndPersonalCarriesTheModeAfterTheDate() {
        assertEquals("qayyid-auto-2026-12-03.qyb", AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS))
        assertEquals("qayyid-auto-2026-12-03-personal.qyb", AutoBackup.fileName("2026-12-03", BackupMode.PERSONAL))
        assertEquals("qayyid-auto-2026-12-03.part", AutoBackup.partName("2026-12-03", BackupMode.BUSINESS))
        assertEquals("qayyid-auto-2026-12-03-personal.part", AutoBackup.partName("2026-12-03", BackupMode.PERSONAL))
    }

    @Test fun theModeIsReadBackFromTheName() {
        assertEquals(BackupMode.BUSINESS, AutoBackup.modeOf("qayyid-auto-2026-12-03.qyb"))
        assertEquals(BackupMode.PERSONAL, AutoBackup.modeOf("qayyid-auto-2026-12-03-personal.qyb"))
        // the storage framework's duplicate suffix still names a file of ours, of the same mode
        assertEquals(BackupMode.PERSONAL, AutoBackup.modeOf("qayyid-auto-2026-12-03-personal (1).qyb"))
        assertEquals(BackupMode.BUSINESS, AutoBackup.modeOf("qayyid-auto-2026-12-03 (1).qyb"))
        assertNull(AutoBackup.modeOf("qayyid-auto-2026-12-03-work.qyb"))
        assertNull(AutoBackup.modeOf("qayyid-manual.qyb"))
        assertTrue(AutoBackup.isOurs(AutoBackup.fileName("2026-12-03", BackupMode.PERSONAL)))
    }

    @Test fun rotationNeverCountsOrDeletesTheOtherModesFiles() {
        val business = (1..9).map { e("b$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS)) }
        val personal = (1..3).map { e("p$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.PERSONAL)) }
        val all = business + personal
        // nine business files, keep seven: only the two oldest business files go; the three personal ones are untouched
        assertEquals(setOf("b1", "b2"), AutoBackup.toDelete(all, BackupMode.BUSINESS).toSet())
        // three personal files are below the keep, so nothing of theirs goes, and no business file is ever chosen
        assertEquals(emptyList(), AutoBackup.toDelete(all, BackupMode.PERSONAL))
        assertEquals(3, AutoBackup.newestFirst(all, BackupMode.PERSONAL).size)
        assertEquals("p3", AutoBackup.newestFirst(all, BackupMode.PERSONAL).first().id)
        assertEquals("b9", AutoBackup.newestFirst(all, BackupMode.BUSINESS).first().id)
    }

    @Test fun theFileJustWrittenIsProtectedInItsOwnModeOnly() {
        val files = (1..9).map { e("d$it", AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS)) } +
            e("today", AutoBackup.fileName("2026-11-01", BackupMode.PERSONAL))
        // nine business files: the two oldest are beyond the keep and go; the personal file is not a business file at all
        assertEquals(setOf("d1", "d2"), AutoBackup.toDelete(files, BackupMode.BUSINESS).toSet())
        assertEquals(emptyList(), AutoBackup.toDelete(files, BackupMode.PERSONAL, justWritten = "qayyid-auto-2026-11-01-personal.qyb"))
    }
}
