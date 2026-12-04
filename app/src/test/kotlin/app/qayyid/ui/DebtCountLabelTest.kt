package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "who owes" sentences use Arabic number agreement: one, two, three to ten, eleven and more. */
class DebtCountLabelTest {
    @Test fun suppliers() {
        assertEquals("مورد واحد له دين", S.suppliersWithDebtCount(1))
        assertEquals("موردان لهما دين", S.suppliersWithDebtCount(2))
        assertEquals("\u20663\u2069 موردين لهم دين", S.suppliersWithDebtCount(3))
        assertEquals("\u206611\u2069 موردًا لهم دين", S.suppliersWithDebtCount(11))
    }

    @Test fun customers() {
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
