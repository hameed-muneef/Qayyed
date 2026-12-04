package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "who owes" sentences use Arabic number agreement: one, two, three to ten, eleven and more. */
class DebtCountLabelTest {
    @Test fun suppliers() {
        assertEquals("لا يوجد موردون لهم دين", S.suppliersWithDebtCount(0))
        assertEquals("مورد واحد له دين", S.suppliersWithDebtCount(1))
        assertEquals("موردان لهما دين", S.suppliersWithDebtCount(2))
        assertEquals("\u20663\u2069 موردين لهم دين", S.suppliersWithDebtCount(3))
        assertEquals("\u206611\u2069 موردًا لهم دين", S.suppliersWithDebtCount(11))
    }

    @Test fun customers() {
        assertEquals("لا يوجد عملاء عليهم دين", S.customersWithDebtCount(0))
        assertEquals("عميل واحد عليه دين", S.customersWithDebtCount(1))
        assertEquals("عميلان عليهما دين", S.customersWithDebtCount(2))
        assertEquals("\u20663\u2069 عملاء عليهم دين", S.customersWithDebtCount(3))
        assertEquals("\u206611\u2069 عميلًا عليهم دين", S.customersWithDebtCount(11))
    }
}

class EntryFormUnsavedTest {
    @Test fun typedContentPromptsAndAnEmptyFormDoesNot() {
        org.junit.Assert.assertTrue(entryFormHasUnsavedContent("150", ""))
        org.junit.Assert.assertTrue(entryFormHasUnsavedContent("", "ملاحظة"))
        org.junit.Assert.assertFalse(entryFormHasUnsavedContent("", ""))
        org.junit.Assert.assertFalse(entryFormHasUnsavedContent("  ", "  "))
        assertEquals("لم يتم الحفظ", S.unsavedTitle)
        assertEquals("لديك تغييرات غير محفوظة. هل تريد الخروج بدون حفظ؟", S.unsavedBody)
        assertEquals("خروج بدون حفظ", S.leaveUnsaved)
        assertEquals("متابعة التحرير", S.keepEditing)
    }
}

class EntryBackActionTest {
    @Test fun busyDoesNothingWhateverTheFormHolds() {
        assertEquals(EntryBack.NOTHING, entryBackAction(hasUnsaved = true, busy = true))
        assertEquals(EntryBack.NOTHING, entryBackAction(hasUnsaved = false, busy = true))
    }

    @Test fun idleAsksWhenChangedAndClosesWhenNot() {
        assertEquals(EntryBack.ASK_LEAVE, entryBackAction(hasUnsaved = true, busy = false))
        assertEquals(EntryBack.CLOSE, entryBackAction(hasUnsaved = false, busy = false))
    }

    @Test fun aChangedPartyCurrencyOrDateAloneIsDirty() {
        val base = { p: String?, c: String, d: String -> entryFormIsDirty("", "", p, "a", c, "YER", d, "2026-12-04") }
        org.junit.Assert.assertFalse(base("a", "YER", "2026-12-04"))
        org.junit.Assert.assertTrue(base("b", "YER", "2026-12-04"))
        org.junit.Assert.assertTrue(base(null, "YER", "2026-12-04"))
        org.junit.Assert.assertTrue(base("a", "SAR", "2026-12-04"))
        org.junit.Assert.assertTrue(base("a", "YER", "2026-12-03"))
    }
}
