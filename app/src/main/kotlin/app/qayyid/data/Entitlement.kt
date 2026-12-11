package app.qayyid.data

import app.qayyid.domain.LicenseState
import app.qayyid.domain.LicenseStatus

/**
 * The licence state this phone is in, driven by the offline check (LicenseManager).
 *
 * It gates nothing. The owner lifted the D-11 split on 11 Dec 2026: every feature is free until the 300-entry counter is
 * built, so no screen and no write path asks whether the plan is Pro. The state itself still matters, because the licence
 * screen shows it and activation has to keep working for the 300 model. [FREE_CUSTOMER_LIMIT] and [canAddCustomer] are
 * the old free-tier cap, kept dormant for that model: nothing calls them.
 */
object Entitlement {
    const val FREE_CUSTOMER_LIMIT = 30
    @Volatile var state: LicenseState = LicenseState.FREE
    val pro: Boolean get() = state.pro

    /** Dormant: the cap is not enforced (Store.addParty takes every customer). Kept for the 300 model. */
    fun canAddCustomer(currentCustomers: Int) = pro || currentCustomers < FREE_CUSTOMER_LIMIT
    val status: LicenseStatus get() = state.status
}
