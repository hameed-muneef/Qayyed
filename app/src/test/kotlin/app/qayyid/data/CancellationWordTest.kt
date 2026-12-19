package app.qayyid.data

import app.qayyid.export.Unsigned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text file says "إلغاء" for a cancellation row, never "دفعة" for a cancelled debt. */
class CancellationWordTest {
    @Test fun aCancelledDebtIsNotCalledAPayment() {
        val text = StatementExport.moveText(-7_000L, "ر.ي", cancel = true)
        assertTrue(text, text.startsWith(Unsigned.CANCEL_COLUMN + " "))
        assertEquals(Unsigned.CANCEL_COLUMN + " 70 ر.ي", text)
    }

    @Test fun anOrdinaryPaymentStillReadsAsAPayment() {
        // A movement line is a sentence, so it names the act; the column header is the different word (19 Dec 2026).
        assertEquals(Unsigned.PAYMENT_WORD + " 70 ر.ي", StatementExport.moveText(-7_000L, "ر.ي"))
        assertEquals(Unsigned.DEBT_COLUMN + " 70 ر.ي", StatementExport.moveText(7_000L, "ر.ي"))
    }
}
