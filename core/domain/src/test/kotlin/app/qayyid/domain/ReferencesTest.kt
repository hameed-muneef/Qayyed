package app.qayyid.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V8: the order two references are read in.
 *
 * The app writes D-000001, P-000002, R-000003: one letter, a dash, six zero-padded digits. A row from another phone
 * carries that phone's own reference, and a hand-edited file can carry anything, so the rule has to say what it does
 * with a prefix and with a tail that is not a number.
 */
class ReferencesTest {

    private fun before(a: String, b: String) {
        assertTrue("$a must sort before $b", References.compare(a, b) < 0)
        assertTrue("$b must sort after $a", References.compare(b, a) > 0)
    }

    @Test fun plainNumbersCompareAsNumbers() {
        before("9", "10")
    }

    @Test fun generatedReferencesCompareByTheirDigits() {
        before("D-000009", "D-000010")
    }

    @Test fun aSevenDigitTailStillSortsAfterASixDigitOne() {
        before("D-999999", "D-1000000")
    }

    @Test fun differentPrefixesAreOrderedByPrefixAndNeverByTheSharedNumber() {
        before("D-000005", "P-000005")
        before("P-000010", "R-000001")
    }

    @Test fun aTailThatIsNotANumberFallsBackToText() {
        before("X-1", "X-abc")
    }

    @Test fun onePlainAndOnePrefixedReferenceCompareAsText() {
        before("10", "D-000001")
    }

    @Test fun theSameReferenceIsEqual() {
        assertEquals(0, References.compare("D-000007", "D-000007"))
    }

    @Test fun theOrderDoesNotDependOnTheOrderTheRowsArriveIn() {
        val refs = listOf("P-000010", "D-000002", "D-000010", "9", "10", "D-000009", "R-000001")
        val once = refs.sortedWith(References.order)
        val again = refs.shuffled(Random(7)).sortedWith(References.order)
        assertEquals(once, again)
    }
}
