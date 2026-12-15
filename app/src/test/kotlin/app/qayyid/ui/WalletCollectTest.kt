package app.qayyid.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wallet card's two rules, each of which was a real way the card went wrong: it appeared on a supplier profile with the
 * payable currencies, and it offered no way to spend the balance at all.
 */
class WalletCollectTest {
    @Test fun theCardBelongsToACustomer() {
        assertFalse("a supplier has no customer wallet", walletVisible(isCustomer = false, receivableCurrencies = listOf("YER")))
        assertTrue("a customer with a receivable account has one", walletVisible(isCustomer = true, receivableCurrencies = listOf("YER")))
    }

    @Test fun aCustomerWithNoReceivableAccountHasNoCard() {
        assertFalse("nothing on the receivable side means nothing to hold", walletVisible(isCustomer = true, receivableCurrencies = emptyList()))
    }

    @Test fun collectingNeedsCreditToPlace() {
        assertFalse("an empty wallet places nothing", walletCollectEnabled(walletTotal = 0L, openMinor = 5_000L))
    }

    @Test fun collectingNeedsSomethingToPlaceItOn() {
        assertFalse("a settled customer owes nothing to place it on", walletCollectEnabled(walletTotal = 5_000L, openMinor = 0L))
    }

    @Test fun creditAndAnOpenDebtTogetherAllowTheCollect() {
        assertTrue(walletCollectEnabled(walletTotal = 5_000L, openMinor = 12_000L))
        // More credit than debt is still a collect: the repository places up to the open amount and leaves the rest held.
        assertTrue(walletCollectEnabled(walletTotal = 20_000L, openMinor = 12_000L))
    }
}
