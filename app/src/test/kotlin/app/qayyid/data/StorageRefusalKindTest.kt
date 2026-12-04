package app.qayyid.data

import android.database.sqlite.SQLiteException
import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A database refusal is a refusal in the log, not an unknown failure, and it still shows the merchant the line he already
 * knows. Robolectric because the exception is an Android class: this is the one place the mapping can be built and read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageRefusalKindTest {
    @Test fun aDatabaseRefusalIsARefusalAndKeepsTheGenericLine() {
        val t = SQLiteException("RAISE(ABORT, 'refused')")
        assertEquals(WriteFailureKind.REFUSED, WriteFailure.kindOf(t))
        assertEquals("the merchant's line does not change", S.errGeneric, WriteFailure.textOf(t))
        val line = WriteFailure.logLine(t, 1_000L)
        assertTrue("the log says which kind it was", line.startsWith("REFUSED 1000 SQLiteException: "))
        assertTrue("and keeps what the database said", line.contains("refused"))
    }
}
