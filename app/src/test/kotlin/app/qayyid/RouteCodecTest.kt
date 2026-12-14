package app.qayyid

import app.qayyid.data.CashKind
import app.qayyid.domain.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen stack as text, and which saved screens still make sense after the book loads. A phone that kills the app in
 * the background must not bring the merchant back to an empty stack, and must never land him on a screen whose party or
 * entry is gone.
 */
class RouteCodecTest {
    private val every = listOf(
        Route.Welcome, Route.ModeChoice, Route.Profile, Route.Main, Route.Restore(true), Route.Backup, Route.Security, Route.About,
        Route.Settings, Route.NewTxType, Route.NewTx(Side.PAYABLE), Route.Rates, Route.EditLog, Route.SharedBox, Route.Currencies,
        Route.AddParty(Side.PAYABLE, "+967712345678"), Route.Party("p1", Side.RECEIVABLE),
        Route.AddEntry(true, "p1", Side.RECEIVABLE),
        Route.Details("e1"), Route.Allocate("e2"), Route.License("حد العملاء"), Route.Cashbook,
        Route.AddCash(CashKind.EXPENSE),
        // The search destination, which the personal book reaches from «المزيد» because its bar has no search tab.
        Route.Search,
    )

    @Test fun everyOneOfTheTwentyFourScreensSurvivesTheRoundTrip() {
        // 14 data objects and 9 data classes: the whole sealed interface, each variant once. NewTx carries the side the
        // new-transaction chooser settled, so it is listed with one set rather than with none.
        assertEquals(23, every.size)
        assertEquals(every, RouteCodec.decode(RouteCodec.encode(every)))
    }

    @Test fun anIdOrANoteWithSeparatorsInItIsKeptWhole() {
        val odd = listOf(Route.Party("a|b%c\nd", Side.RECEIVABLE), Route.License("x|y%0Az"), Route.Details(""))
        val back = RouteCodec.decode(RouteCodec.encode(odd))
        assertEquals(Route.Party("a|b%c\nd", Side.RECEIVABLE), back[0])
        assertEquals(Route.License("x|y%0Az"), back[1])
        // An empty id cannot resolve to anything, so it is not restored at all.
        assertEquals(2, back.size)
    }

    @Test fun aScreenANewerBuildKnowsIsDroppedNotCrashed() {
        val text = "Main\nSomethingFromTheFuture|1|2\nSettings"
        assertEquals(listOf(Route.Main, Route.Settings), RouteCodec.decode(text))
    }

    @Test fun nothingSavedMeansNoScreens() {
        assertTrue(RouteCodec.decode("").isEmpty())
    }

    @Test fun aSavedScreenWhosePartyOrEntryIsGoneDropsOutAndTheNearestOneIsKept() {
        val saved = listOf(Route.Main, Route.Party("gone", Side.RECEIVABLE), Route.Details("e1"), Route.Allocate("gone"))
        val kept = RouteResolution.keep(saved, partyExists = { false }, entryExists = { it == "e1" })
        assertEquals(listOf(Route.Main, Route.Details("e1")), kept)
        assertEquals("the merchant lands on the last screen that resolves", Route.Details("e1"), kept.last())
    }

    @Test fun aFormForAnArchivedPartyIsNotRestoredButHisProfileIs() {
        // A party that is archived is off every list. A saved route must not land the merchant on a new-entry form for him, where
        // he could record against somebody he removed; his profile still opens, because it records nothing.
        val saved = listOf(Route.AddEntry(true, "p1", Side.RECEIVABLE), Route.Party("p1", Side.RECEIVABLE))
        assertEquals("only the profile comes back",
            listOf(Route.Party("p1", Side.RECEIVABLE)),
            RouteResolution.keep(saved, partyExists = { true }, entryExists = { false }, partyOpen = { false }))
        assertEquals("an open party keeps both", saved,
            RouteResolution.keep(saved, partyExists = { true }, entryExists = { false }, partyOpen = { true }))
        assertFalse(RouteResolution.resolves(Route.AddEntry(true, "p1", Side.RECEIVABLE), { true }, { false }, { false }))
    }

    @Test fun everyScreenThatCarriesNoIdAlwaysResolves() {
        val noId = every.filter { it !is Route.Party && it !is Route.Details && it !is Route.Allocate && it !is Route.AddEntry }
        assertEquals("19 of the 23 variants carry no id of their own", 19, noId.size)
        for (r in noId) assertTrue("$r must always resolve", RouteResolution.resolves(r, { false }, { false }))
    }

    @Test fun theFourScreensThatCanCarryAnIdAreCheckedAgainstTheBook() {
        assertFalse(RouteResolution.resolves(Route.Party("p1", Side.RECEIVABLE), { false }, { true }))
        assertTrue(RouteResolution.resolves(Route.Party("p1", Side.RECEIVABLE), { true }, { false }))
        assertFalse(RouteResolution.resolves(Route.Details("e1"), { true }, { false }))
        assertTrue(RouteResolution.resolves(Route.Details("e1"), { false }, { true }))
        assertFalse(RouteResolution.resolves(Route.Allocate("e1"), { true }, { false }))
        // AddEntry is the fourth: checked only once a party has been chosen, since with no party it names nothing.
        assertTrue(RouteResolution.resolves(Route.AddEntry(true, null, Side.RECEIVABLE), { false }, { false }))
        assertTrue(RouteResolution.resolves(Route.AddEntry(false, null, Side.PAYABLE), { false }, { false }))
        assertFalse(RouteResolution.resolves(Route.AddEntry(true, "p1", Side.RECEIVABLE), { false }, { true }))
    }
}
