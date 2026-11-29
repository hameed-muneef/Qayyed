package app.qayyid.data

import app.qayyid.domain.LicenseState
import app.qayyid.domain.LicenseStatus

/**
 * What the plan allows. Driven by the offline licence check (LicenseManager). Free = the country currency only (plus currencies
 * the books already use) and at most [FREE_CUSTOMER_LIMIT] customers; extra currencies and Pro features need Pro (owner, Telegram 33058559; D-11).
 * Reading, payments on existing customers, restore and CSV are never blocked by the plan. Creating a backup becomes a paid feature in the Billing release (D-42 proposed); until then nothing gates it.
 */
object Entitlement {
    const val FREE_CUSTOMER_LIMIT = 30
    @Volatile var state: LicenseState = LicenseState.FREE
    val pro: Boolean get() = state.pro
    fun canAddCustomer(currentCustomers: Int) = pro || currentCustomers < FREE_CUSTOMER_LIMIT
    val status: LicenseStatus get() = state.status
}
