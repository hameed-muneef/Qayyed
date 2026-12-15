package app.qayyid.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.S
import app.qayyid.data.CsvText
import app.qayyid.data.Snapshot
import app.qayyid.domain.CsvImport
import app.qayyid.domain.CsvImportMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The import preview: pick a CSV, see exactly what the app read out of it, and nothing else.
 *
 * THIS SCREEN WRITES NOTHING. There is no store call in it and no confirm button, on purpose: the book never edits or deletes an
 * entry, so a wrong import is undone by reversing entries ONE BY ONE - there is no undo. That is why the write, when it comes, has
 * to sit behind a preview the merchant has actually read, in one transaction, on his own press.
 *
 * The file is decoded before it is read ([CsvText]), and the encoding it was read in is named on screen when it is not UTF-8: a
 * merchant whose Arabic names came out wrong, or whose file was refused, needs to know it was the file's code page and not his
 * typing. A file that is neither UTF-8 nor the Windows Arabic code page is refused with that line, never read as noise.
 *
 * What it shows, per row, is the three answers [CsvImportMatch] can give: this row joins that customer (named), this row would
 * create a new customer, or this row could be more than one customer and he has to say which. A row the reader refused is shown
 * with its Excel line number and the reason, never dropped: a file that silently loses three rows is worse than one that refuses
 * them out loud.
 */
@Composable
fun CsvImportPreviewScreen(snap: Snapshot, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var parsed by remember { mutableStateOf<CsvImport.File?>(null) }
    var matches by remember { mutableStateOf<List<CsvImportMatch.Match>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    // Which code page the file was read in, when it was not UTF-8: said on screen, because the merchant has to be able to tell a
    // file problem from his own typing.
    var encoding by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        message = null
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { CsvText.decode(it.readBytes()) }
                }.getOrNull()
            }
            if (decoded == null) {
                busy = false
                encoding = null
                message = S.csvImportFailed
                return@launch
            }
            val text = decoded.first
            encoding = decoded.second
            val f = CsvImport.parse(text)
            // Every party, archived ones included: a row for a deleted customer must come back as a question rather than as a new
            // person who looks exactly like the one the merchant put away.
            val book = snap.parties.map { CsvImportMatch.Party(it.id, it.name, it.phone, it.archivedAt != null) }
            parsed = f
            matches = CsvImportMatch.match(f.rows, book)
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().testTag("csv_import_screen")) {
        TopBar(S.csvImportTitle, onBack)
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(S.csvImportPickHint, fontSize = 13.sp)
            BigButton(S.csvImportPick, "csv_import_pick", Modifier.fillMaxWidth(), enabled = !busy) {
                picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel"))
            }
            message?.let { Text(it, fontSize = 13.sp, modifier = Modifier.testTag("csv_import_message")) }
            encoding?.takeIf { it != "UTF-8" }?.let {
                Text(S.csvImportEncoding(it), fontSize = 12.sp, modifier = Modifier.testTag("csv_import_encoding"))
            }
            val f = parsed
            if (f != null) {
                val good = matches.count { it.row.ok }
                val bad = matches.count { !it.row.ok }
                val ask = matches.count { it.kind == CsvImportMatch.Kind.AMBIGUOUS }
                Text(S.csvImportCounts(good, bad, ask), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("csv_import_counts"))
                if (!f.headerUsed && matches.isNotEmpty()) Text(S.csvImportNoHeader, fontSize = 12.sp)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("csv_import_rows"), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(matches, key = { it.row.line }) { m ->
                Column(Modifier.fillMaxWidth().testTag("csv_import_row_" + m.row.line), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!m.row.ok) {
                        Text(S.csvImportBadLine(m.row.line, problemWord(m.row.problem)), fontSize = 13.sp)
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(m.row.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(formatMoneyEquivalent(m.row.amountMinor ?: 0L, m.row.currency), fontSize = 14.sp)
                        }
                        Text(S.csvImportLine(m.row.line, m.row.date.orEmpty()), fontSize = 11.5.sp)
                        Text(
                            when (m.kind) {
                                CsvImportMatch.Kind.EXISTING -> S.csvImportJoins(snap.party(m.partyId ?: "")?.name ?: m.row.name)
                                CsvImportMatch.Kind.NEW -> S.csvImportNew
                                CsvImportMatch.Kind.AMBIGUOUS -> S.csvImportAsk(
                                    m.candidates.joinToString("، ") { if (it.archived) S.csvImportArchived(it.name) else it.name },
                                )
                            },
                            fontSize = 12.sp,
                            fontWeight = if (m.kind == CsvImportMatch.Kind.AMBIGUOUS) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.testTag("csv_import_match_" + m.row.line),
                        )
                    }
                }
            }
        }
    }
}

/** The refusal in the merchant's words. An unknown currency is its own line: it is the one refusal a reader could mistake for a typo. */
internal fun problemWord(p: CsvImport.Problem?): String = when (p) {
    CsvImport.Problem.NO_NAME -> S.csvImportNoName
    CsvImport.Problem.NO_AMOUNT, CsvImport.Problem.BAD_AMOUNT -> S.errAmount
    CsvImport.Problem.BAD_DATE -> S.dateInvalid
    CsvImport.Problem.UNKNOWN_CURRENCY -> S.csvImportBadCurrency
    CsvImport.Problem.UNKNOWN_SIDE -> S.csvImportBadSide
    CsvImport.Problem.UNKNOWN_TYPE -> S.csvImportBadType
    CsvImport.Problem.NO_COLUMNS -> S.csvImportBadColumns
    null -> ""
}
