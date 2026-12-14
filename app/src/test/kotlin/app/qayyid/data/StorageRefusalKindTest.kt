package app.qayyid.data

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A refusal and a phone that cannot store are two different failures in the log, and they now read differently on screen:
 * the refusal keeps the generic line, the phone's failure says what to do instead of asking for a retry.
 * Robolectric because these are Android classes: this is the one place the mapping can be built and read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageRefusalKindTest {
    /** What Android throws for a trigger's RAISE(ABORT) or a unique index: the book refused the value. */
    private val refused = SQLiteConstraintException("RAISE(ABORT, 'refused')")
    private val full = SQLiteFullException("database or disk is full")
    private val corrupt = SQLiteDatabaseCorruptException("database disk image is malformed")
    /** Any other SQLite failure: the phone, not the value. */
    private val other = SQLiteException("disk I/O error")

    @Test fun aConstraintIsTheOnlyDatabaseRefusal() {
        assertEquals(WriteFailureKind.REFUSED, WriteFailure.kindOf(refused))
        assertEquals(WriteFailureKind.STORAGE, WriteFailure.kindOf(full))
        assertEquals(WriteFailureKind.STORAGE, WriteFailure.kindOf(corrupt))
        assertEquals("a SQLite failure that is not a constraint is not a refusal", WriteFailureKind.STORAGE, WriteFailure.kindOf(other))
    }

    @Test fun aFullDiskAndACorruptFileAreToldApartInTheLog() {
        val fullLine = WriteFailure.logLine(full, 1_000L)
        val corruptLine = WriteFailure.logLine(corrupt, 1_000L)
        // Kind, class and stable code, never the exception's own words: the buffer is unencrypted and a message can carry a value.
        assertTrue(fullLine, fullLine.startsWith("STORAGE 1000 SQLiteFullException db_storage"))
        assertTrue(corruptLine, corruptLine.startsWith("STORAGE 1000 SQLiteDatabaseCorruptException db_storage"))
        assertNotEquals("one line must not stand for both", fullLine, corruptLine)
    }

    @Test fun theMerchantsLineFollowsTheKindOfFailure() {
        assertEquals("a refusal with no line of its own keeps the generic one", S.errGeneric, WriteFailure.textOf(refused))
        for (t in listOf(full, corrupt, other)) {
            assertEquals("the phone, not the value: " + t::class.java.simpleName, S.errStorageSave, WriteFailure.textOf(t))
        }
        for (t in listOf(refused, full, corrupt, other)) {
            assertFalse("the exception's own words never reach the screen", WriteFailure.textOf(t).contains("RAISE"))
        }
    }

    @Test fun theRefusalKeepsWhatTheDatabaseSaid() {
        val line = WriteFailure.logLine(refused, 1_000L)
        // The code says which failure it was; the trigger's own words stay out of the buffer, which is the promise that matters.
        assertTrue(line, line.startsWith("REFUSED 1000 SQLiteConstraintException db_constraint"))
    }
}
