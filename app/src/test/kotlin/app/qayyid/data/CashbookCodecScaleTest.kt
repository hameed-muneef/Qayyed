package app.qayyid.data

import app.qayyid.domain.amountText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The cashbook's own file format, at the one place a wrong scale would be silent: the record inside a backup. A book whose
 * amounts are hundredths keeps writing format 1, so a phone that has not updated still reads it. A book that holds a
 * three-decimal currency says so in the file, and a build that disagrees refuses the file whole instead of reading a
 * Kuwaiti fils as a hundredth.
 */
class CashbookCodecScaleTest {
    private fun entry(id: String, currency: String, amountMinor: Long) =
        CashEntry(id, CashKind.INCOME, "مبيعات", currency, amountMinor, "2026-01-02")

    private fun roundTrip(s: CashbookSnapshot): CashbookSnapshot =
        CashbookCodec.fromMap(CashbookCodec.parse(CashbookCodec.json(s)), mode = Mode.BUSINESS)

    private fun snapshot(vararg entries: CashEntry) = CashbookSnapshot(entries.toList(), mode = Mode.BUSINESS)

    @Test fun aHundredthsOnlyBookKeepsWritingFormatOne() {
        val map = CashbookCodec.toMap(snapshot(entry("c1", "YER", 500L)))
        assertEquals(1L, map["format"])
        // The scale map is written even then, but only as the truth about two-decimal currencies, so a reader can check
        // every currency it meets rather than only the unusual ones.
        assertEquals(mapOf("YER" to 2L), map["exponents"])
        assertEquals(500L, roundTrip(snapshot(entry("c1", "YER", 500L))).entries.single().amountMinor)
    }

    @Test fun aThreeDecimalAmountSurvivesTheRecordWithoutLosingTheThirdDigit() {
        val s = snapshot(entry("c1", "KWD", 1234L))
        val map = CashbookCodec.toMap(s)
        assertEquals(CashbookCodec.SCALE_FORMAT, map["format"])
        assertEquals(mapOf("KWD" to 3L), map["exponents"])
        val back = roundTrip(s)
        assertEquals(1234L, back.entries.single().amountMinor)
        assertEquals("1.234", amountText(back.entries.single().amountMinor, back.entries.single().currency))
    }

    @Test fun aFileThatDeclaresAnotherScaleIsRefusedRatherThanRescaled() {
        val map = CashbookCodec.toMap(snapshot(entry("c1", "KWD", 1234L))).toMutableMap()
        map["exponents"] = mapOf("KWD" to 2L)
        try {
            CashbookCodec.fromMap(map, mode = Mode.BUSINESS)
            fail("a dinar at two decimals must not be read")
        } catch (e: CashbookCodec.FormatException) {
            assertTrue("the refusal names the currency: ${e.message}", e.message!!.contains("KWD"))
        }
    }

    @Test fun aFormatTwoFileWithNoScaleMapIsRefused() {
        val map = CashbookCodec.toMap(snapshot(entry("c1", "KWD", 1234L))).toMutableMap()
        map.remove("exponents")
        try {
            CashbookCodec.fromMap(map, mode = Mode.BUSINESS)
            fail("a scale-declaring format must declare its scales")
        } catch (_: CashbookCodec.FormatException) { }
    }

    @Test fun aFormatTwoFileIsRefusedByABuildThatStopsAtFormatOne() {
        // What an older build does with a new file: the format check it already had refuses it whole. This is the same
        // code path, shown here with a format number above this build's ceiling.
        val map = CashbookCodec.toMap(snapshot(entry("c1", "KWD", 1234L))).toMutableMap()
        map["format"] = CashbookCodec.FORMAT + 1
        try {
            CashbookCodec.fromMap(map, mode = Mode.BUSINESS)
            fail("a newer format must be refused")
        } catch (e: CashbookCodec.FormatException) {
            assertTrue("the refusal says the file is newer: ${e.message}", e.message!!.contains("newer"))
        }
    }
}
