package app.qayyid

import app.qayyid.data.CashKind
import app.qayyid.domain.Side

/**
 * The screen stack as text, so it survives the app being killed in the background. A phone that kills the process
 * brought the merchant back to the home screen with an empty stack; the stack is now saved and read back.
 *
 * This is a pure value: it reads and writes text and touches nothing else. Whether a saved screen still makes sense is a
 * separate question ([RouteResolution]), answered by the caller after the book has loaded, because a party or an entry
 * can be gone by the time the app comes back.
 *
 * One screen per line, fields separated by "|", and a field's own "|", "%", CR or LF are escaped, so an id or a note can
 * hold anything. A line this build does not know (a newer build's screen) is dropped rather than crashing the app.
 */
object RouteCodec {
    fun encode(stack: List<Route>): String = stack.joinToString("\n") { line(it) }

    fun decode(text: String): List<Route> =
        text.split('\n').mapNotNull { parse(it) }

    private fun line(r: Route): String = when (r) {
        Route.Welcome -> "Welcome"
        Route.ModeChoice -> "ModeChoice"
        Route.Profile -> "Profile"
        Route.Main -> "Main"
        Route.Backup -> "Backup"
        Route.Security -> "Security"
        Route.About -> "About"
        Route.Archived -> "Archived"
        Route.Settings -> "Settings"
        Route.NewTxType -> "NewTxType"
        is Route.NewTx -> "NewTx|" + (r.side?.name ?: "")
        Route.Rates -> "Rates"
        Route.EditLog -> "EditLog"
        Route.Budgets -> "Budgets"
        Route.SharedBox -> "SharedBox"
        Route.Currencies -> "Currencies"
        Route.Cashbook -> "Cashbook"
        Route.Search -> "Search"
        is Route.Restore -> "Restore|" + (if (r.hasData) "1" else "0")
        // The name typed in the picker and whether this form continues into the debt entry both travel with the route: a
        // recreation that dropped them landed the person form empty and then on the profile instead of the entry (N2).
        is Route.AddParty -> "AddParty|" + r.side.name + "|" + esc(r.prefillPhone.orEmpty()) + "|" + esc(r.prefillName.orEmpty()) + "|" + (if (r.thenEntry) "1" else "0")
        is Route.Party -> "Party|" + esc(r.id) + "|" + r.side.name
        is Route.AddEntry -> "AddEntry|" + (if (r.debt) "1" else "0") + "|" + esc(r.partyId.orEmpty()) + "|" + r.side.name
        is Route.Details -> "Details|" + esc(r.entryId)
        is Route.Allocate -> "Allocate|" + esc(r.paymentId)
        is Route.License -> "License|" + esc(r.note.orEmpty())
        is Route.AddCash -> if (r.initialCategory == null && r.initialCurrency == null) {
            "AddCash|" + r.kind.name
        } else {
            "AddCash|" + r.kind.name + "|" + esc(r.initialCategory.orEmpty()) + "|" + esc(r.initialCurrency.orEmpty())
        }
    }

    private fun parse(l: String): Route? {
        if (l.isEmpty()) return null
        val f = l.split('|').map { unesc(it) }
        return when (f[0]) {
            "Welcome" -> Route.Welcome
            "ModeChoice" -> Route.ModeChoice
            "Profile" -> Route.Profile
            "Main" -> Route.Main
            "Backup" -> Route.Backup
            "Security" -> Route.Security
            "About" -> Route.About
            "Archived" -> Route.Archived
            "Settings" -> Route.Settings
            "NewTxType" -> Route.NewTxType
            "NewTx" -> Route.NewTx(side(f.getOrNull(1)))
            "Rates" -> Route.Rates
            "EditLog" -> Route.EditLog
            "Budgets" -> Route.Budgets
            "SharedBox" -> Route.SharedBox
            "Currencies" -> Route.Currencies
            "Cashbook" -> Route.Cashbook
            "Search" -> Route.Search
            "Restore" -> Route.Restore(f.getOrNull(1) == "1")
            "AddParty" -> side(f.getOrNull(1))?.let {
                Route.AddParty(it, f.getOrNull(2)?.ifEmpty { null }, f.getOrNull(3)?.ifEmpty { null }, f.getOrNull(4) == "1")
            }
            "Party" -> side(f.getOrNull(2))?.let { Route.Party(f.getOrNull(1).orEmpty(), it) }
            "AddEntry" -> side(f.getOrNull(3))?.let { Route.AddEntry(f.getOrNull(1) == "1", f.getOrNull(2)?.ifEmpty { null }, it) }
            "Details" -> f.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { Route.Details(it) }
            "Allocate" -> f.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { Route.Allocate(it) }
            "License" -> Route.License(f.getOrNull(1)?.ifEmpty { null })
            "AddCash" -> CashKind.entries.firstOrNull { it.name == f.getOrNull(1) }?.let {
                Route.AddCash(it, f.getOrNull(2)?.ifEmpty { null }, f.getOrNull(3)?.ifEmpty { null })
            }
            else -> null // a screen a newer build knows: dropped, not a crash
        }
    }

    private fun side(name: String?): Side? = Side.entries.firstOrNull { it.name == name }

    private fun esc(s: String): String =
        s.replace("%", "%25").replace("|", "%7C").replace("\n", "%0A").replace("\r", "%0D")

    private fun unesc(s: String): String =
        s.replace("%0D", "\r").replace("%0A", "\n").replace("%7C", "|").replace("%25", "%")
}

/**
 * Which screens of a saved stack still make sense once the book is loaded. A saved screen naming a party or an entry
 * that is gone drops out, and the stack is then the screens that still resolve, so the merchant lands on the nearest one
 * that does: never an empty screen, never one whose id points at nothing.
 *
 * Pure, and it must stay pure: it is given two lookups by the caller, who has the book. The lookups are answered after
 * the book loads, which is why this cannot run while the app is starting: in the moment before the book is open there is
 * nothing to resolve against, and the app shows its own opening state, not a restored screen.
 */
object RouteResolution {
    fun keep(stack: List<Route>, partyExists: (String) -> Boolean, entryExists: (String) -> Boolean,
             partyOpen: (String) -> Boolean = partyExists): List<Route> =
        stack.filter { resolves(it, partyExists, entryExists, partyOpen) }

    /**
     * One line per screen: which of them can name something that has gone, and which cannot. Route has 23 variants, 14
     * data objects and 9 data classes. The 19 that carry no id of their own always resolve (14 objects plus Restore,
     * AddParty, License, AddCash and NewTx); the 4 that can carry one are checked against the book (Party, Details,
     * Allocate, and AddEntry, which is checked only once a party has been chosen).
     */
    fun resolves(r: Route, partyExists: (String) -> Boolean, entryExists: (String) -> Boolean,
                 partyOpen: (String) -> Boolean = partyExists): Boolean = when (r) {
        Route.Archived -> true
        is Route.Party -> partyExists(r.id)
        is Route.Details -> entryExists(r.entryId)
        is Route.Allocate -> entryExists(r.paymentId)
        // A form is not restored for a party that is no longer open: a saved route must never land the merchant on a new-entry
        // screen for somebody he has archived, where he could record against a party that is off every list. His profile still
        // opens, because that is where his history is and it records nothing.
        is Route.AddEntry -> r.partyId == null || partyOpen(r.partyId)
        // Everything else carries no id of its own, so there is nothing that can have gone.
        Route.Welcome, Route.ModeChoice, Route.Profile, Route.Main, Route.Backup, Route.Security, Route.About, Route.Settings,
        Route.NewTxType, Route.Rates, Route.EditLog, Route.Budgets, Route.SharedBox, Route.Currencies, Route.Cashbook, Route.Search,
        is Route.Restore, is Route.AddParty, is Route.License, is Route.AddCash, is Route.NewTx -> true
    }
}
