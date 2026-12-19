package app.qayyid.export

import app.qayyid.domain.EntryType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A cancellation row says which entry it cancels, by type and date. The word in that sentence is the entry type - «دفعة» - not the
 * column header, which became «ما تم دفعه» on 19 Dec 2026. The two changed together once and nobody noticed because nothing pinned the
 * sentence; this pins it. The literals are a snapshot of the owner's wording: if he rewords either, the expectation changes with it.
 */
class CancellationSentenceTest {
    @Test fun aCancellationNamesTheActAndNotTheColumn() {
        assertEquals("إلغاء قيد: دفعة 2026-03-09", Unsigned.reversalLabel(EntryType.PAYMENT, "2026-03-09"))
        assertEquals("إلغاء قيد: دين 2026-03-09", Unsigned.reversalLabel(EntryType.DEBT, "2026-03-09"))
        assertEquals("إلغاء قيد", Unsigned.reversalLabel(null, "2026-03-09"))
    }
}
