package app.qayyid.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The cashbook files print an amount with no thousands separator: a whole amount with no decimal part, an amount with a
 * real fraction with exactly two digits, zero as "0", a negative with one leading minus. Those strings are the file's
 * contract with anything that parses it, so they are pinned here exactly, and the formatter that used to count the digits
 * itself is kept in this file as the reference the new one has to agree with.
 */
class CashbookExportAmountShapeTest {
    /** The formatter as it stood before it was routed through the one amount rule. */
    private fun before(minor: Long): String {
        val neg = minor < 0L
        val a = kotlin.math.abs(minor)
        val whole = a / 100L
        val rem = (a % 100L).toInt()
        val num = if (rem == 0) whole.toString() else "$whole.${rem.toString().padStart(2, '0')}"
        return if (neg) "-$num" else num
    }

    @Test fun thePinnedStrings() {
        assertEquals("12000", CashbookExport.plainDecimal(1_200_000L, "YER"))
        assertEquals("12000.50", CashbookExport.plainDecimal(1_200_050L, "YER"))
        assertEquals("0", CashbookExport.plainDecimal(0L, "YER"))
        assertEquals("-12000.50", CashbookExport.plainDecimal(-1_200_050L, "YER"))
        assertEquals("-12000", CashbookExport.plainDecimal(-1_200_000L, "YER"))
        assertEquals("0.05", CashbookExport.plainDecimal(5L, "YER"))
        assertEquals("-0.05", CashbookExport.plainDecimal(-5L, "YER"))
    }

    @Test fun theOneRuleAgreesWithTheFormatterItReplaced() {
        var minor = -2_000_000L
        while (minor <= 2_000_000L) {
            assertEquals("at $minor", before(minor), CashbookExport.plainDecimal(minor, "YER"))
            minor += 7L
        }
    }

    @Test fun theOneValueTheOldFormatterCouldNotPrint() {
        // abs(Long.MIN_VALUE) overflows, so the hand-written formatter printed a wrong figure for it. The shared rule
        // divides before negating and gets it right. No cashbook amount reaches this value, so no file changes.
        assertEquals("-92233720368547758.08", CashbookExport.plainDecimal(Long.MIN_VALUE, "YER"))
    }
}
