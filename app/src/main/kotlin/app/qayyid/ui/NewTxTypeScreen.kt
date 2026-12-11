package app.qayyid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.qayyid.S
import app.qayyid.data.CashKind
import app.qayyid.domain.Side

/**
 * New transaction, the type first.
 *
 * The owner asked for this order on 11 Dec 2026: the type used to be a chip inside the amount screen, after the person was
 * picked, so a merchant had to choose the person before he could say what he was recording. Four choices, then the form
 * that fits the choice:
 *  - a debt for the shop opens the person picker with the customer side already chosen,
 *  - a debt on the shop opens it with the supplier side already chosen,
 *  - an income or an expense opens the cashbook entry form, which is where the category is asked.
 * The type is still changeable after the form opens: the amount screen keeps its debt/payment chips, and this screen adds
 * the choice in front rather than taking a control away. The four words are the owner's own.
 */
@Composable
fun NewTxTypeScreen(
    cashbookEnabled: Boolean,
    onDebt: (Side) -> Unit,
    onCash: (CashKind) -> Unit,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.newTx.removePrefix("＋ "), onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Two up, two down, and all four in the app's own button colour. The owner asked for this on 11 Dec 2026: the
            // four choices were stacked one per row and each carried a direction tint, and he wants a square of four in the
            // colour the rest of the app already uses. No per-type tinting, no new palette entry: BigButton's default is the
            // app's own button colour, the same corner radius and the same type treatment as every other primary action.
            // The order stays his: the two debts first, then the two cashbook kinds.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(S.newTxDebtForMe, "ntx_debt_for_me", Modifier.weight(1f)) { onDebt(Side.RECEIVABLE) }
                BigButton(S.newTxDebtOnMe, "ntx_debt_on_me", Modifier.weight(1f)) { onDebt(Side.PAYABLE) }
            }
            // The cashbook has to be on for a book to have an income or an expense to record.
            if (cashbookEnabled) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(S.cashIncomeWord, "ntx_income", Modifier.weight(1f)) { onCash(CashKind.INCOME) }
                    BigButton(S.cashExpenseWord, "ntx_expense", Modifier.weight(1f)) { onCash(CashKind.EXPENSE) }
                }
            }
        }
    }
}
