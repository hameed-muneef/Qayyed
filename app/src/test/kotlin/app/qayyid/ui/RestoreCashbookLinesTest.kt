package app.qayyid.ui

import app.qayyid.S
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreCashbookLinesTest {
    @Test fun theConfirmScreenSaysWhetherTheBackupCarriesACashbook() {
        assertEquals("تحتوي هذه النسخة على الصندوق، وسيُستبدل الصندوق الحالي.", restoreCashbookLine(true))
        assertEquals("لا تحتوي هذه النسخة على الصندوق، وسيُترك الصندوق الحالي كما هو.", restoreCashbookLine(false))
    }

    @Test fun theDoneStateNeverReadsAsAPlainSuccessWhenTheCashbookWasNotApplied() {
        assertEquals(listOf(S.restoredDone), restoreDoneLines(true))
        assertEquals(listOf("تمت الاستعادة، لكن الصندوق لم يُطبَّق.", "ملف الصندوق محفوظ ولم يُحذف.", S.cashRestoreFailed), restoreDoneLines(false))
    }

    @Test fun everyCurrencyRefusalHasALine() {
        assertEquals(null, currencyRefusalText(null))
        assertEquals(S.currencyInUseRefusal, currencyRefusalText(app.qayyid.domain.LedgerError.CurrencyInUse(2)))
        assertEquals(S.errGeneric, currencyRefusalText(app.qayyid.domain.LedgerError.Storage))
        assertEquals(S.errGeneric, currencyRefusalText(app.qayyid.domain.LedgerError.CurrencyIsDefault))
    }
}
