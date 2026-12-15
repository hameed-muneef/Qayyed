package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The edit log is read by the merchant, not by the code that wrote it: every action it records has a label he can read, an
 * amount is shown as money rather than as a count of cents, and a stored rate is shown as a decimal rather than as the scaled
 * integer. An action with no label stays visible as its own id, which is how a new one gets noticed.
 */
class EditLogTextTest {
    /** Every action the repository writes today. A new one has to be added here and given a label. */
    private val actions = listOf(
        "party.edit", "party.delete", "party.create", "party.reactivate", "party.role",
        "entry.create", "entry.note.edit", "entry.date.edit",
        "allocation.create", "allocation.void", "wallet.collect",
        // The actions the app really writes: a manual movement is added or cancelled, and a day is closed or its close corrected.
        // "cashbook.delete" was in this list and nothing has written it since the cashbook learned to cancel.
        "cashbook.add", "cashbook.cancel", "cashbook.close", "cashbook.close.correct",
        "fx.rate", "fx.rate.remove", "fx.base", "fx.import",
        "currency.enable", "currency.disable", "currency.default",
        "business.create", "business.name.change", "business.country.change",
        "box.import", "backup.restore",
    )

    @Test fun everyRecordedActionHasAReadableLabel() {
        for (a in actions) {
            val label = actionLabel(a, personal = false)
            assertFalse("$a is still shown as its own id", label == a)
            assertTrue("$a has no words", label.isNotBlank())
        }
    }

    @Test fun anActionNobodyLabelledStaysVisibleAsItsOwnId() {
        assertEquals("something.new", actionLabel("something.new", personal = false))
    }

    @Test fun thePersonalBookKeepsItsOwnWordsForAPerson() {
        assertEquals(app.qayyid.P.personEdit, actionLabel("party.edit", personal = true))
        assertEquals(S.customerEdit, actionLabel("party.edit", personal = false))
    }

    @Test fun anAmountIsShownAsMoneyNotAsCents() {
        // Flagged as changed assertions: the edit log now prints a figure with its currency when the record names one, because
        // this is the screen where a change to an amount is checked and a bare figure says nothing about which money moved.
        // A record that names no currency still prints the figure alone, with no trailing space and no empty label.
        assertEquals(formatMinor(120_000L, "YER"), field("""{"amount":"120000"}"""))
        assertEquals(formatMoney(1_250L, "YER"), field("""{"placed":"1250","currency":"YER"}"""))
        assertEquals(formatMinor(90_000L, "YER"), field("""{"available":"90000"}"""))
        // The currency is the record's own, not the book's: a 3-decimal entry keeps its third digit here.
        assertEquals(formatMoney(1_234L, "KWD"), field("""{"amount":"1234","currency":"KWD"}"""))
    }

    @Test fun aStoredRateIsShownAsADecimal() {
        assertEquals("1250", field("""{"scaled_rate":"1250000000"}"""))
        assertEquals("1.5", field("""{"scaled_rate":"1500000"}"""))
        assertEquals("0.000001", field("""{"scaled_rate":"1"}"""))
    }

    @Test fun aNameIsShownAsTheNameItself() {
        assertEquals("سالم", field("""{"name":"سالم","country":"YE"}"""))
    }
}
