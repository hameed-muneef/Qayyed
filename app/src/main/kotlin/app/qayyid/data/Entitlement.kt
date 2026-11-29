package app.qayyid.data

import app.qayyid.domain.LicenseState
import app.qayyid.domain.LicenseStatus

/**
 * What the plan allows. Driven by the offline licence check (LicenseManager). Free = the country currency only (plus currencies
 * the books already use) and at most [FREE_CUSTOMER_LIMIT] customers; extra currencies and Pro features need Pro (owner, Telegram 33058559; D-11).
 * Reading, payments on existing customers, backup, restore and CSV are never blocked by the plan.
 */
object Entitlement {
    const val FREE_CUSTOMER_LIMIT = 30
    @Volatile var state: LicenseState = LicenseState.FREE
    /** Used by instrumented tests only, to see the Pro screens without a real signed licence. */
    @Volatile var forcedPro: Boolean = false
    var pro: Boolean
        get() = forcedPro || state.pro
        set(v) { forcedPro = v }
    fun canAddCustomer(currentCustomers: Int) = pro || currentCustomers < FREE_CUSTOMER_LIMIT
    val status: LicenseStatus get() = state.status
}
