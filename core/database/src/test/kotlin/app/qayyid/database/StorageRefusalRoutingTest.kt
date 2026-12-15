package app.qayyid.database

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The routing itself: one book's refusal never reaches another book's log, and a refusal that arrives before its book is listening is
 * delivered when it registers rather than dropped.
 *
 * The two books share one process, so a single callback used to file a background reminder's refusal under whichever book opened last.
 * These cases hold the tag apart, and hold the pre-registration window shut - the window a startup task or a reminder alarm can really
 * land in, where a silent failure is the one thing these buffers exist to prevent.
 */
class StorageRefusalRoutingTest {
    @After fun tearDown() {
        StorageRefusals.forget("business")
        StorageRefusals.forget("personal")
        StorageRefusals.forget("")
    }

    @Test fun oneBooksRefusalNeverReachesTheOtherBooksLog() {
        val business = mutableListOf<Throwable>()
        val personal = mutableListOf<Throwable>()
        StorageRefusals.listen("business") { business += it }
        StorageRefusals.listen("personal") { personal += it }

        val refusal = IllegalStateException("business refused")
        StorageRefusals.report("business", refusal)

        assertEquals("the book that refused has the line", listOf(refusal), business)
        assertTrue("the other book's log is untouched", personal.isEmpty())
    }

    @Test fun aRefusalThatArrivesBeforeTheBookListensIsDeliveredWhenItDoes() {
        val early = IllegalStateException("refused before any screen existed")
        StorageRefusals.report("business", early) // no listener yet: startup work, a reminder alarm

        val business = mutableListOf<Throwable>()
        StorageRefusals.listen("business") { business += it }

        assertEquals("the held line reached the book it belonged to", listOf(early), business)
    }

    @Test fun theHeldLinesStayUnderTheirOwnTagAndDoNotLeakOnAnotherBooksRegistration() {
        StorageRefusals.report("personal", IllegalStateException("personal refused early"))

        val business = mutableListOf<Throwable>()
        StorageRefusals.listen("business") { business += it }
        assertTrue("another book registering does not drain the personal queue", business.isEmpty())

        val personal = mutableListOf<Throwable>()
        StorageRefusals.listen("personal") { personal += it }
        assertEquals("its own book gets it", 1, personal.size)
    }

    @Test fun forgettingABookDropsWhatWasWaitingForIt() {
        StorageRefusals.report("business", IllegalStateException("refused"))
        StorageRefusals.forget("business")
        val business = mutableListOf<Throwable>()
        StorageRefusals.listen("business") { business += it }
        assertTrue("nothing is delivered after the book forgot", business.isEmpty())
    }

    @Test fun aListenerThatThrowsDoesNotSwallowTheRefusalOrEscape() {
        StorageRefusals.listen("business") { throw IllegalStateException("the log itself failed") }
        StorageRefusals.report("business", IllegalStateException("refused")) // must not throw out of here
        val personal = mutableListOf<Throwable>()
        StorageRefusals.listen("personal") { personal += it }
        assertTrue(personal.isEmpty())
    }
}
