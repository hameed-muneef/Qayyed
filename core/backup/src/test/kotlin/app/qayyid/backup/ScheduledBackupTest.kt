package app.qayyid.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The scheduled backup writes a passwordless file: it must open with the recovery key alone, refuse any password,
 * and still carry the kdf header so a build old enough to read the kdf first keeps restoring it by key. Rotation
 * must never delete a file that is not ours.
 */
class ScheduledBackupTest {
    private val meta = mapOf("created_at" to 1L, "app_version" to "0.0.1", "db_schema_version" to 1)
    private val rk = RecoveryKey.generate()

    private fun makeScheduled(data: ByteArray, key: ByteArray = rk): ByteArray {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, null, key, meta, iterations = 1000).use { it.write(data) }
        return bo.toByteArray()
    }

    /** One real record line plus the manifest line, the shape BackupService writes and BackupCheck insists on. */
    private fun ledgerPlaintext(entries: Int): ByteArray {
        val sb = StringBuilder()
        for (i in 0 until entries) sb.append("{\"t\":\"ledger_entry\",\"r\":{\"id\":\"e$i\"}}\n")
        sb.append("{\"t\":\"manifest\",\"r\":{\"counts\":{\"ledger_entry\":$entries}}}\n")
        return sb.toString().toByteArray()
    }

    @Test fun passwordlessOpensWithRecoveryKey() {
        val data = "ledger rows\nmore rows\n".toByteArray()
        val file = makeScheduled(data)
        val back = Qyb.decrypt(ByteArrayInputStream(file), Secret.Recovery(RecoveryKey.format(rk))).readBytes()
        assertContentEquals(data, back)
    }

    @Test fun passwordlessCarriesKdfButOnlyTheRecoveryWrap() {
        val header = Qyb.readHeader(ByteArrayInputStream(makeScheduled("x".toByteArray())))
        assertNotNull(header["kdf"]) // an old build reads the kdf before choosing a wrap: keep restoring by key possible
        @Suppress("UNCHECKED_CAST") val wraps = header["wraps"] as List<Map<String, Any?>>
        assertEquals(listOf("recovery"), wraps.map { it["type"] })
    }

    @Test fun passwordlessRefusesAnyPassword() {
        val file = makeScheduled("x".toByteArray())
        // No password wrap exists, so a password gets "missing key wrap", never a silent open.
        assertFailsWith<CorruptBackupException> {
            Qyb.decrypt(ByteArrayInputStream(file), Secret.Password("whatever".toCharArray()))
        }
    }

    @Test fun passwordlessRefusesTheWrongKey() {
        val file = makeScheduled("x".toByteArray())
        val other = RecoveryKey.generate()
        assertFailsWith<WrongSecretException> {
            Qyb.decrypt(ByteArrayInputStream(file), Secret.Recovery(RecoveryKey.format(other)))
        }
    }

    @Test fun checkVerifiesWithoutAPassword() {
        val file = makeScheduled(ledgerPlaintext(2))
        assertTrue(BackupCheck.verify(file, null, rk, mapOf("ledger_entry" to 2L)))
    }

    @Test fun checkFailsOnWrongCountsWithoutAPassword() {
        val file = makeScheduled(ledgerPlaintext(2))
        assertFalse(BackupCheck.verify(file, null, rk, mapOf("ledger_entry" to 5L)))
    }

    @Test fun oldPasswordedFilesStillVerifyBothWays() {
        val bo = ByteArrayOutputStream()
        Qyb.encrypt(bo, "pw".toCharArray(), rk, meta, iterations = 1000).use { it.write(ledgerPlaintext(2)) }
        assertTrue(BackupCheck.verify(bo.toByteArray(), "pw".toCharArray(), rk, mapOf("ledger_entry" to 2L)))
    }

    @Test fun autoBackupNames() {
        assertEquals("qayyid-auto-2026-12-03.qyb", AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS))
        assertTrue(AutoBackup.isOurs("qayyid-auto-2026-12-03.qyb"))
        assertTrue(AutoBackup.isOurs("qayyid-auto-2026-12-03 (1).qyb")) // the storage framework renamed a duplicate
        assertFalse(AutoBackup.isOurs("qayyid-2026-12-03.qyb")) // a manual backup
        assertFalse(AutoBackup.isOurs("qayyid-auto-not-a-date.qyb"))
        assertFalse(AutoBackup.isOurs("my-own-file.qyb"))
        assertFalse(AutoBackup.isOurs("qayyid-auto-2026-12-03.txt"))
    }

    /**
     * A run writes under the temporary name and only a file that read back clean gets the final one. The rule the fix
     * rests on is here, in the naming: a killed run's part file is not ours, so no count and no rotation sees it, and it
     * can never take a good backup's place.
     */
    @Test fun aRunWritesUnderAPartNameAndOnlyAFinishedFileCounts() {
        val final = AutoBackup.fileName("2026-12-03", BackupMode.BUSINESS)
        val part = AutoBackup.partName("2026-12-03", BackupMode.BUSINESS)
        assertEquals("qayyid-auto-2026-12-03.part", part)
        assertEquals(part, AutoBackup.partOf(final)) // the writer and the renamer cannot disagree
        assertFalse(AutoBackup.isOurs(part)) // an unfinished file never counts as one of our backups
        assertTrue(AutoBackup.isOurs(final))
        fun e(id: Int, name: String, t: Long) = AutoBackup.Entry(id, name, t)
        // a folder where a killed run left its part file, plus eight finished ones: rotation keeps the newest seven of
        // OURS and never returns the part file, whatever its timestamp says
        val files = listOf(e(99, part, 9_999)) + (1..8).map { e(it, AutoBackup.fileName("2026-11-%02d".format(it), BackupMode.BUSINESS), it.toLong()) }
        val gone = AutoBackup.toDelete(files, BackupMode.BUSINESS)
        assertFalse(gone.contains(99))
        assertEquals(1, gone.size) // the oldest finished file, and only it
        assertEquals(1, gone.first())
    }

    @Test fun rotationKeepsTheNewestAndNeverTouchesForeignFiles() {
        fun e(id: Int, name: String, t: Long) = AutoBackup.Entry(id, name, t)
        val files = listOf(
            e(1, "qayyid-auto-2026-11-25.qyb", 100),
            e(2, "qayyid-auto-2026-11-26.qyb", 200),
            e(3, "qayyid-auto-2026-11-27.qyb", 300),
            e(4, "qayyid-auto-2026-11-28.qyb", 400),
            e(5, "qayyid-auto-2026-11-29.qyb", 500),
            e(6, "qayyid-auto-2026-11-30.qyb", 600),
            e(7, "qayyid-auto-2026-12-01.qyb", 700),
            e(8, "qayyid-auto-2026-12-02.qyb", 800),
            e(9, "qayyid-manual.qyb", 1), // older than everything but not ours: stays
        )
        val del = AutoBackup.toDelete(files, BackupMode.BUSINESS)
        assertEquals(listOf(1), del) // 8 of ours - 7 kept = the single oldest of ours (id 9 is not ours)
        assertEquals(8, files.map { it.id }.count { it !in del }) // the 7 newest of ours + the foreign file
    }

    @Test fun rotationDoesNothingAtTheKeepBoundary() {
        val files = (1..AutoBackup.KEEP).map { AutoBackup.Entry(it, "qayyid-auto-2026-11-2$it.qyb", it * 100L) }
        assertEquals(emptyList(), AutoBackup.toDelete(files, BackupMode.BUSINESS))
    }

    @Test fun sharedFailureMarkerIsSetOnceAndKeepsTheFirstTime() {
        val first = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = true, sharedFailedAt = 0L, now = 1000L)
        assertEquals(AutoBackup.Destination.APP, first.destination)
        assertEquals(1000L, first.sharedFailedAt)
        // Still failing the next night: the marker keeps the FIRST failure's time, it does not drift forward.
        val next = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = true, sharedFailedAt = first.sharedFailedAt, now = 2000L)
        assertEquals(1000L, next.sharedFailedAt)
    }

    @Test fun fallbackCopyNeverClearsTheMarker() {
        // The peer's condition: the merchant must keep seeing that the shared copy is not happening.
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = true, sharedFailedAt = 1000L, now = 2000L)
        assertEquals(AutoBackup.Destination.APP, out.destination)
        assertEquals(1000L, out.sharedFailedAt)
    }

    @Test fun successfulSharedWriteClearsTheMarker() {
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = true, appWrote = false, sharedFailedAt = 1000L, now = 3000L)
        assertEquals(AutoBackup.Destination.TREE, out.destination)
        assertEquals(0L, out.sharedFailedAt)
    }

    @Test fun appStorageWithNoFolderPickedLeavesNoMarker() {
        // No picked folder: app storage is the sanctioned destination, not a failure.
        val out = AutoBackup.afterRun(treeConfigured = false, treeWrote = false, appWrote = true, sharedFailedAt = 0L, now = 1000L)
        assertEquals(AutoBackup.Destination.APP, out.destination)
        assertEquals(0L, out.sharedFailedAt)
    }

    @Test fun totalFailureWithAPickedFolderMarksIt() {
        val out = AutoBackup.afterRun(treeConfigured = true, treeWrote = false, appWrote = false, sharedFailedAt = 0L, now = 1000L)
        assertEquals(AutoBackup.Destination.NONE, out.destination)
        assertEquals(1000L, out.sharedFailedAt)
    }

    @Test fun keyCheckVerdicts() {
        // The reinstall trap: the verdict decides whether enabling keeps an old key or may generate a new one.
        assertEquals(AutoBackup.KeyCheck.NO_FILES, AutoBackup.keyCheck(tried = 0, opened = 0, wrongKey = 0)) // fresh folder: generate
        assertEquals(AutoBackup.KeyCheck.VERIFIED, AutoBackup.keyCheck(tried = 3, opened = 1, wrongKey = 0)) // one file opened: keep that key
        assertEquals(AutoBackup.KeyCheck.MISMATCH, AutoBackup.keyCheck(tried = 3, opened = 0, wrongKey = 3)) // readable files refused it: wrong key
    }

    @Test fun keyCheckAllCorruptIsUnreadableNotWrongKey() {
        // Every tried file corrupt: nothing judged the key, so the merchant hears "files unreadable", not "key wrong".
        assertEquals(AutoBackup.KeyCheck.UNREADABLE, AutoBackup.keyCheck(tried = 3, opened = 0, wrongKey = 0))
    }

    @Test fun keyCheckMixedCorruptAndWrongKeyIsMismatch() {
        // One corrupt, two readable refusals: a good file DID judge the key, and it failed.
        assertEquals(AutoBackup.KeyCheck.MISMATCH, AutoBackup.keyCheck(tried = 3, opened = 0, wrongKey = 2))
    }

    @Test fun keyCheckCorruptSkippedWhenOneReadsFine() {
        // Two corrupt + one opens: the corrupt ones count nowhere and the verdict is the open.
        assertEquals(AutoBackup.KeyCheck.VERIFIED, AutoBackup.keyCheck(tried = 3, opened = 1, wrongKey = 0))
        // Two corrupt + one readable refusal: MISMATCH, never UNREADABLE.
        assertEquals(AutoBackup.KeyCheck.MISMATCH, AutoBackup.keyCheck(tried = 3, opened = 0, wrongKey = 1))
    }

    @Test fun nullPasswordAndNullRecoveryHeaderReads() {
        // The header of a scheduled file is readable before any secret is given (the restore screen shows it).
        val header = Qyb.readHeader(ByteArrayInputStream(makeScheduled("x".toByteArray())))
        assertEquals(1L, header["created_at"])
        assertNull(header["password"])
    }

    /**
     * The screen's "backups stopped" line keys on this rule, so the threshold is pinned here rather than in the screen:
     * two days is a phone that was off, three is a chain that is not running, and a shop that never ran must not be
     * told anything.
     */
    @Test fun overdueDaysPinsTheThresholdAndANeverRunIsNotAStoppedChain() {
        val zone = java.time.ZoneOffset.UTC // toInstant only accepts a ZoneOffset; a ZoneOffset is a ZoneId, so overdueDays still takes it
        fun at(day: Int) = java.time.LocalDate.of(2026, 12, day).atTime(12, 0).toInstant(zone).toEpochMilli()
        val ok = java.time.LocalDate.of(2026, 12, 3).atTime(3, 0).toInstant(zone).toEpochMilli()
        assertEquals(0L, AutoBackup.overdueDays(ok, at(3), zone))
        assertEquals(1L, AutoBackup.overdueDays(ok, at(4), zone))
        assertEquals(2L, AutoBackup.overdueDays(ok, at(5), zone))
        assertEquals(3L, AutoBackup.overdueDays(ok, at(6), zone))
        assertFalse(AutoBackup.backupsStopped(ok, at(5), zone)) // two days: a phone that was off
        assertTrue(AutoBackup.backupsStopped(ok, at(6), zone)) // three: the chain is not running
        assertEquals(-1L, AutoBackup.overdueDays(0L, at(6), zone))
        assertFalse(AutoBackup.backupsStopped(0L, at(6), zone)) // never ran: the feature may be off, nothing to say
    }
}
