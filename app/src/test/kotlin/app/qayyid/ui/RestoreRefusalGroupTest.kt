package app.qayyid.ui

import app.qayyid.S
import app.qayyid.database.RestoreFailedException
import app.qayyid.database.RestoreRefusal
import app.qayyid.database.RestoreRefusalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reader's refusals, told apart by the closed set it declares rather than by matching on text.
 *
 * Three kinds get three sentences - damaged, inconsistent, internal - and every literal code in the set belongs to exactly one of them, which is
 * what makes the count defensible: it is the enum's size, not a count of prose.
 */
class RestoreRefusalGroupTest {
    private fun message(r: RestoreRefusal) = restoreFailureMessage(RestoreFailedException("reason for the log", null, r))

    @Test
    fun aDamagedFileSaysTheCopyIsCorrupt() {
        assertEquals(S.errRestoreDamaged, message(RestoreRefusal.MANIFEST_MISSING))
        assertEquals(S.errRestoreDamaged, message(RestoreRefusal.CONTENT_DIGEST_DIFFERS))
        assertEquals(S.errRestoreDamaged, message(RestoreRefusal.ROW_COUNT_DIFFERS))
    }

    @Test
    fun aFileThatReadsButDoesNotHoldTogetherSaysSo() {
        assertEquals(S.errRestoreInconsistent, message(RestoreRefusal.BALANCES_MISMATCH))
        assertEquals(S.errRestoreInconsistent, message(RestoreRefusal.AUDIT_CHAIN_BROKEN))
        assertEquals(S.errRestoreInconsistent, message(RestoreRefusal.DUE_DATE_BEFORE_ENTRY))
    }

    @Test
    fun anInternalRefusalKeepsTheGenericLine() {
        assertEquals(S.errRestoreInternal, message(RestoreRefusal.STAGING_NOT_EMPTY))
        assertEquals(S.errRestoreInternal, message(RestoreRefusal.RATES_WITHOUT_BASE))
        assertEquals(S.errRestoreInternal, message(RestoreRefusal.RESTORE_FAILED))
    }

    @Test
    fun aRefusalWithNoCodeFallsBackToTheGenericLine() {
        assertEquals(S.errRestoreInternal, restoreFailureMessage(RestoreFailedException("no code")))
    }

    @Test
    fun everyCodeIsUniqueAndCarriesNoData() {
        val codes = RestoreRefusal.entries.map { it.code }
        assertEquals("no two refusals share a code", codes.size, codes.toSet().size)
        assertTrue("letters and underscores only", codes.all { c -> c.all { it.isLetter() || it == '_' } })
        assertEquals("the set is the count", RestoreRefusal.entries.size, codes.size)
    }

    @Test
    fun aStorageFailureDoesNotBorrowTheLowSpaceSentence() {
        // A revoked permission or a cloud file that will not open is storage, but it is not "no space": that sentence is reserved for a confirmed
        // full disk, and the storage branch says only what is known - the phone could not read or write the copy.
        assertEquals(S.errRestoreStorage, restoreFailureMessage(java.io.IOException("cannot open")))
        assertTrue("not the space advice", S.errRestoreStorage != S.errRestoreNoSpace)
        assertTrue("and not the internal wording either", S.errRestoreStorage != S.errRestoreInternal)
    }

    @Test
    fun onlyAConfirmedFullDiskSaysThereIsNoSpace() {
        assertEquals(S.errRestoreNoSpace, restoreFailureMessage(app.qayyid.database.DiskFullException(java.io.IOException("ENOSPC"))))
    }

    @Test
    fun theKindsAddUpToTheWholeSet() {
        val byKind = RestoreRefusal.entries.groupingBy { it.kind }.eachCount()
        assertEquals(RestoreRefusal.entries.size, byKind.values.sum())
        assertEquals("three kinds, no fourth", 3, RestoreRefusalKind.entries.size)
    }
}
