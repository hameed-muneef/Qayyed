package app.qayyid.data

import app.qayyid.database.LedgerEntryEntity
import app.qayyid.database.PartyEntity
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The last-payment column of the summary reports: the ISO date of the newest payment the merchant actually still has
 * on that account, or nothing when the customer never paid. It is the date a person would look for, so a payment that
 * was reversed does not count, another currency does not count, and the other side does not count.
 */
class LastPaymentDateTest {
    private fun party(id: String) = PartyEntity(id, id, null, true, true, null, 1L)

    private fun entry(
        id: String, type: String, partyId: String, date: String,
        currency: String = "YER", side: Side = Side.RECEIVABLE, reverses: String? = null,
    ) = LedgerEntryEntity(id, "R-$id", type, partyId, side.name, currency, 10_000,
        if (type == "PAYMENT") -10_000 else 10_000, date, null, null, 1L, reverses, null, "t")

    private val parties = listOf(party("salem"), party("nasser"), party("huda"))

    private val entries = listOf(
        // سالم: paid twice, the newer payment is 2026-11-28.
        entry("s1", "DEBT", "salem", "2026-10-01"),
        entry("s2", "PAYMENT", "salem", "2026-11-20"),
        entry("s3", "PAYMENT", "salem", "2026-11-28"),
        // ناصر: never paid, only a debt.
        entry("n1", "DEBT", "nasser", "2026-09-15"),
        // هدى: one real payment, and one that was reversed afterwards.
        entry("h1", "DEBT", "huda", "2026-10-10"),
        entry("h2", "PAYMENT", "huda", "2026-10-20"),
        entry("h3", "PAYMENT", "huda", "2026-11-30"),
        entry("h4", "REVERSAL", "huda", "2026-12-01", reverses = "h3"),
        // Noise that must never be read as a payment on the receivable side in YER.
        entry("h5", "PAYMENT", "huda", "2026-11-29", currency = "USD"),
        entry("h6", "PAYMENT", "huda", "2026-11-29", side = Side.PAYABLE),
    )

    private val snap = Snapshot(null, listOf("YER", "USD"), parties, entries)

    @Test fun theNewestPaymentOnThatAccountIsTheDate() {
        assertEquals("2026-11-28", snap.lastPaymentDate("salem", Side.RECEIVABLE, "YER"))
    }

    @Test fun aCustomerWhoNeverPaidHasNoDate() {
        assertNull(snap.lastPaymentDate("nasser", Side.RECEIVABLE, "YER"))
    }

    @Test fun aReversedPaymentIsNotAPayment() {
        // هدى's 2026-11-30 payment was reversed the next day: the newest live payment is 2026-10-20.
        assertEquals("2026-10-20", snap.lastPaymentDate("huda", Side.RECEIVABLE, "YER"))
    }

    @Test fun anotherCurrencyIsAnotherAccount() {
        // The USD payment on 2026-11-29 does not appear in the YER column, and stands on its own.
        assertEquals("2026-11-29", snap.lastPaymentDate("huda", Side.RECEIVABLE, "USD"))
        assertEquals("2026-10-20", snap.lastPaymentDate("huda", Side.RECEIVABLE, "YER"))
    }

    @Test fun theOtherSideIsAnotherAccount() {
        // The payable payment of 2026-11-29 belongs to the payable account, not to the receivable one.
        assertEquals("2026-11-29", snap.lastPaymentDate("huda", Side.PAYABLE, "YER"))
        assertEquals("2026-10-20", snap.lastPaymentDate("huda", Side.RECEIVABLE, "YER"))
    }

    @Test fun anUnknownAccountHasNoDate() {
        assertNull(snap.lastPaymentDate("nobody", Side.RECEIVABLE, "YER"))
    }
}
