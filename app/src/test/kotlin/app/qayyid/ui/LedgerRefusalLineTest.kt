package app.qayyid.ui

import app.qayyid.S
import app.qayyid.domain.LedgerError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The book's refusal and the phone's failure are different sentences, because they ask for different things.
 *
 * A trigger or a unique index refusing the entry means the value was refused and will be refused again until it changes; a full disk or a
 * corrupt file means the same save fails the same way until there is space. One line for both sent the merchant to free space over a value the
 * book had already rejected.
 */
class LedgerRefusalLineTest {
    @Test fun theBooksRefusalDoesNotReadAsThePhonesFailure() {
        val refused = S.errLine(LedgerError.RefusedByBook)
        val storage = S.errLine(LedgerError.Storage)
        assertEquals(S.errRefusedByBook, refused)
        assertEquals(S.errStorageSave, storage)
        assertNotEquals("two different facts, two different lines", refused, storage)
    }

    @Test fun theBooksRefusalDoesNotAskForSpaceOrARestart() {
        // The storage line tells him to free space and reopen the app. That is wrong advice for an entry the book refused.
        val refused = S.errLine(LedgerError.RefusedByBook)
        assertTrue("it says the book refused the entry", refused.contains("رفض الدفتر"))
        assertTrue("and it asks him to review the data", refused.contains("راجع البيانات"))
    }
}
