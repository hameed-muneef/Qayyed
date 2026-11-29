package app.qayyid.backup

import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BoundedReadTest {
    @Test fun smallFileIsReadWhole() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        assertContentEquals(data, BoundedRead.readUpTo(ByteArrayInputStream(data), 1_000_000))
    }

    @Test fun emptyFileGivesAnEmptyArray() {
        assertEquals(0, BoundedRead.readUpTo(ByteArrayInputStream(ByteArray(0)), 10)!!.size)
    }

    @Test fun exactlyTheLimitIsAccepted() {
        assertEquals(1000, BoundedRead.readUpTo(ByteArrayInputStream(ByteArray(1000)), 1000)!!.size)
    }

    @Test fun oneByteOverTheLimitIsRefused() {
        assertNull(BoundedRead.readUpTo(ByteArrayInputStream(ByteArray(1001)), 1000))
    }
}
