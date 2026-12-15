package app.qayyid.ui

/**
 * The two rules the wallet card needs, kept out of the composable so they can be tested on a plain JVM.
 *
 * The wallet is the customer side's money: [app.qayyid.data.Snapshot.wallet] reads the receivable side, a deposit is written as a
 * receivable payment, and collecting puts the balance on what he owes. So the card belongs on a customer, and its currencies are
 * the ones he holds on that side - not the side the profile happens to be showing. On a supplier profile the card used to appear
 * with the payable currencies and a deposit button that wrote into an account the party might not have at all.
 */
internal fun walletVisible(isCustomer: Boolean, receivableCurrencies: List<String>): Boolean =
    isCustomer && receivableCurrencies.isNotEmpty()

/**
 * Collecting needs both halves: credit to place, and something to place it on. The repository refuses with NothingInWallet when
 * either is missing, so the button is disabled rather than sending a write that comes back as an error.
 */
internal fun walletCollectEnabled(walletTotal: Long, openMinor: Long): Boolean =
    walletTotal > 0L && openMinor > 0L
