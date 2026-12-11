package app.qayyid.data

import app.qayyid.export.StatementCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The two shapes an amount is written in, and the rule that picks between them: a machine shape (CSV cells, Excel
 * cells) that is plain and ungrouped, and a readable shape (text file, PDF, reminders) that groups
 * thousands, carries the currency's short form and drops ".00" on a whole amount. The rule is written once, at
 * StatementCsv.amount. These tests hold the two forms to the same number, so neither can drift into saying something
 * else about the same money.
 */
class StatementNumberShapesTest {
    private val rial = "ر.ي"

    /** Read a written figure back to minor units, whichever of the two shapes wrote it. */
    private fun minorOf(written: String, currencyShort: String): Long {
        val t = written.removeSuffix(currencyShort).trim().replace(",", "")
        val neg = t.startsWith("-")
        val parts = t.removePrefix("-").split(".")
        val whole = parts[0].toLong()
        val frac = if (parts.size > 1) parts[1].padEnd(2, '0').take(2).toLong() else 0L
        val v = whole * 100 + frac
        return if (neg) -v else v
    }

    private val amounts = listOf(0L, 50L, 100L, 1_250L, 12_345L, 3_000_000L, 999_999_999L, -12_345L)

    @Test fun theMachineShapeIsPlainAndCarriesNoZeroFraction() {
        for (x in amounts) {
            val s = StatementCsv.amount(x, "YER")
            assertTrue("$x -> $s: no grouping", !s.contains(","))
            assertFalse("$x -> $s: no currency", s.contains(rial))
            // The owner's rule: the fraction appears only when it is real, and then with both digits.
            if (x % 100L == 0L) assertFalse("$x -> $s: a whole amount carries no decimal point", s.contains("."))
            else assertTrue("$x -> $s: a real fraction keeps two digits", Regex("""-?\d+\.\d{2}""").matches(s))
            assertEquals("$x must read back as itself", x, minorOf(s, ""))
        }
        assertEquals("30000", StatementCsv.amount(3_000_000L, "YER"))
        assertEquals("123.45", StatementCsv.amount(12_345L, "YER"))
        assertEquals("0.50", StatementCsv.amount(50L, "YER"))
    }

    @Test fun theReadableShapeGroupsAndDropsTheWholeAmountsZeroes() {
        assertEquals("30,000 ر.ي", StatementExport.plain(3_000_000L, rial))
        assertEquals("12.50 ر.ي", StatementExport.plain(1_250L, rial))
        assertEquals("0 ر.ي", StatementExport.plain(0L, rial))
        for (x in amounts) {
            val s = StatementExport.plain(x, rial)
            assertFalse("$x -> $s: no .00 on a whole amount", s.contains(".00"))
            assertTrue("$x -> $s: no sign anywhere", !s.contains("-"))
            assertEquals("$x must read back as its magnitude", abs(x), minorOf(s, rial))
            if (abs(x) >= 100_000L) assertTrue("$x -> $s: thousands are grouped", s.contains(","))
        }
    }

    @Test fun theTwoShapesNeverDisagreeAboutTheSameMoney() {
        for (x in amounts) {
            assertEquals("$x: the two shapes must carry one number",
                abs(minorOf(StatementCsv.amount(x, "YER"), "")), minorOf(StatementExport.plain(x, rial), rial))
        }
    }
}
