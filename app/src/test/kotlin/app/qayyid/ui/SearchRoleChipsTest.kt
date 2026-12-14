package app.qayyid.ui

import app.qayyid.P
import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The search screen's role chips speak the book's own words.
 *
 * In the personal ledger the two sides are named by the debt - «عليهم دين» and «لهم دين» - everywhere else on the screen and in its party tabs.
 * The chips were the last place that still said «العملاء» and «الموردون», so a personal user was offered a filter naming customers and
 * suppliers in a book that has neither.
 */
class SearchRoleChipsTest {
    @Test fun theWorkLedgerKeepsCustomersAndSuppliers() {
        val chips = searchRoleChips(personal = false)
        assertEquals(listOf("all", "customers", "suppliers"), chips.map { it.first })
        assertEquals(S.customers, chips[1].third)
        assertEquals(S.suppliers, chips[2].third)
    }

    @Test fun thePersonalLedgerNamesTheTwoSidesByTheDebt() {
        val chips = searchRoleChips(personal = true)
        assertEquals(P.debtors, chips[1].third)
        assertEquals(P.creditors, chips[2].third)
        assertEquals("the same control, so the same tag", listOf("all", "customers", "suppliers"), chips.map { it.first })
    }

    @Test fun theChipsFilterTheSameSidesInBothBooks() {
        // Only the word changes with the mode: the sides the chips keep are the same two, and All still means no role filter.
        val work = searchRoleChips(personal = false)
        val personal = searchRoleChips(personal = true)
        assertEquals(work.map { it.second }, personal.map { it.second })
        assertEquals(null, work[0].second)
        assertEquals(app.qayyid.domain.Side.RECEIVABLE, work[1].second)
        assertEquals(app.qayyid.domain.Side.PAYABLE, work[2].second)
    }
}
