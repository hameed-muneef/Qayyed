package app.qayyid.backup

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiskFullTest {
    @Test fun noSpaceIoExceptionIsDiskFull() = assertTrue(DiskFull.isDiskFull(IOException("write failed: ENOSPC (No space left on device)")))
    @Test fun wrappedCauseIsFound() = assertTrue(DiskFull.isDiskFull(RuntimeException("x", IllegalStateException("y", IOException("No space left on device")))))
    @Test fun sqliteFullMessageIsDiskFull() = assertTrue(DiskFull.isDiskFull(Exception("database or disk is full (code 13)")))
    @Test fun otherErrorsAreNot() {
        assertFalse(DiskFull.isDiskFull(IOException("Permission denied")))
        assertFalse(DiskFull.isDiskFull(null))
    }
}
