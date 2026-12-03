package app.qayyid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

/**
 * Times as the merchant reads them. The app decides the format, not the phone: a phone set to English or to a 24-hour
 * clock must still read "3:05 م", so every case here is a literal, not whatever the test machine's locale would produce.
 */
class Clock12Test {

    @Test fun aMorningTimeReadsWithTheMorningSuffix() {
        assertEquals("9:00 ص", Clock12.format(LocalTime.of(9, 0)))
        assertEquals("3:05 ص", Clock12.format(LocalTime.of(3, 5)))
    }

    @Test fun anEveningTimeReadsWithTheEveningSuffix() {
        assertEquals("3:05 م", Clock12.format(LocalTime.of(15, 5)))
        assertEquals("11:59 م", Clock12.format(LocalTime.of(23, 59)))
    }

    @Test fun noonAndMidnightAreTwelveNotZero() {
        assertEquals("12:00 م", Clock12.format(LocalTime.of(12, 0)))
        assertEquals("12:00 ص", Clock12.format(LocalTime.MIDNIGHT))
        assertEquals("12:30 ص", Clock12.format(LocalTime.of(0, 30)))
    }

    @Test fun aStoredTwentyFourHourTimeReadsAsTwelveHour() {
        assertEquals("9:00 ص", Clock12.formatStored("09:00"))
        assertEquals("2:30 م", Clock12.formatStored("14:30"))
        assertEquals("12:00 م", Clock12.formatStored("12:00"))
    }

    @Test fun unreadableStoredTextIsShownAsItIsRatherThanGuessed() {
        assertEquals("not a time", Clock12.formatStored("not a time"))
    }

    @Test fun whatTheAppShowsIsReadBackToTheSameTime() {
        for (hour in 0..23) for (minute in intArrayOf(0, 5, 30, 59)) {
            val t = LocalTime.of(hour, minute)
            assertEquals("round trip failed for $t", t, Clock12.parse(Clock12.format(t)))
        }
    }

    @Test fun aTypedTimeWithoutASuffixIsReadTheWayItAlwaysWas() {
        assertEquals(LocalTime.of(14, 30), Clock12.parse("14:30"))
        assertEquals(LocalTime.of(9, 0), Clock12.parse("9:00"))
        assertEquals(LocalTime.of(0, 15), Clock12.parse("00:15"))
    }

    @Test fun aTypedTimeWithASuffixIsReadAsTwelveHour() {
        assertEquals(LocalTime.of(15, 5), Clock12.parse("3:05 م"))
        assertEquals(LocalTime.of(3, 5), Clock12.parse("3:05 ص"))
        assertEquals(LocalTime.of(15, 5), Clock12.parse("3:05م"))
        assertEquals(LocalTime.of(0, 0), Clock12.parse("12:00 ص"))
        assertEquals(LocalTime.of(12, 0), Clock12.parse("12:00 م"))
        assertEquals(LocalTime.of(15, 5), Clock12.parse("3:05 pm"))
    }

    @Test fun textThatIsNotATimeIsRefusedInsteadOfGuessed() {
        assertNull(Clock12.parse(""))
        assertNull(Clock12.parse("25:00"))
        assertNull(Clock12.parse("12:60"))
        assertNull(Clock12.parse("3:5:2"))
        assertNull(Clock12.parse("13:00 م"))   // an afternoon hour cannot also carry the evening suffix
        assertNull(Clock12.parse("abc"))
    }

    @Test fun aMomentReadsAsDateThenTimeWithNoTwentyFourHourHour() {
        // 2026-12-03T15:05:00Z
        val ms = 1_796_310_300_000L
        assertEquals("2026-12-03 3:05 م", dateTimeText(ms, java.time.ZoneOffset.UTC))
        assertEquals("2026-12-03 12:05 م", dateTimeText(ms, java.time.ZoneOffset.ofHours(-3)))
        assertEquals("2026-12-03 8:05 م", dateTimeText(ms, java.time.ZoneOffset.ofHours(5)))
    }
}
