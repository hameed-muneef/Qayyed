package app.qayyid.ui

import app.qayyid.domain.CollectionFilter.encode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.NavigationBar
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qayyid.R
import app.qayyid.S
import app.qayyid.P
import app.qayyid.data.Mode
import app.qayyid.data.Snapshot
import app.qayyid.database.LedgerEntryEntity
import app.qayyid.domain.LedgerError
import app.qayyid.domain.Result
import app.qayyid.domain.Side

// ---------- first run ----------

/**
 * Whether a collection row's age is unknown rather than zero.
 *
 * The row draws the age badge only when every open debt on it carries a date that can be read. One unreadable date makes the whole age unknown:
 * an age computed from the readable rows alone would be too young, and an age computed from an invented date would be a claim about the row that
 * nothing supports. The sentence says which field to correct instead.
 */
internal fun collectionAgeIsUnknown(openDebts: List<app.qayyid.domain.CollectionFilter.Row.OpenDebt>): Boolean =
    openDebts.any { !app.qayyid.domain.IsoDate.isValid(it.date) }

/**
 * What a collection row draws where its age goes, as one value instead of two independent branches: the age, the sentence that the date
 * cannot be read, or nothing. One value is what makes "never both, never neither" a property of the code rather than a promise about it.
 */
internal sealed interface CollectionAgeSlot {
    /** A date that cannot be read: the sentence goes where the badge would be. */
    object Unknown : CollectionAgeSlot
    /** The row's age, ready to draw. */
    data class Days(val text: String) : CollectionAgeSlot
    /** Nothing to say: no age, and no date that cannot be read. */
    object None : CollectionAgeSlot
}

internal fun collectionAgeSlot(openDebts: List<app.qayyid.domain.CollectionFilter.Row.OpenDebt>, oldestDays: Long): CollectionAgeSlot =
    if (collectionAgeIsUnknown(openDebts)) CollectionAgeSlot.Unknown
    else ageBadgeText(oldestDays)?.let { CollectionAgeSlot.Days(it) } ?: CollectionAgeSlot.None

/**
 * True when the book on screen is the personal one. Read from the app rather than passed down: these screens only ever render the
 * active book, and a flag threaded through five signatures is five chances to pass the wrong one.
 */
@Composable
fun isPersonalBook(): Boolean {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // remember(ctx): mode() reads prefs and stats two files, and a screen that asks this would otherwise do that on every
    // recomposition. A switch clears the stack and composes these screens again, so a cached answer cannot outlive its book.
    return remember(ctx) { (ctx.applicationContext as app.qayyid.QayyidApp).mode() == Mode.PERSONAL }
}

@Composable
fun WelcomeScreen(onStart: () -> Unit, onRestore: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // The text part scrolls (large phone fonts, small screens); the Start and restore buttons stay on screen.
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.logo_icon), contentDescription = null, modifier = Modifier.size(112.dp))
                Text(S.appName, color = t.text, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text(S.tagline, color = t.textSecondary, fontSize = 16.sp)
                Spacer(Modifier.height(32.dp))
                listOf(S.welcome1, S.welcome2, S.welcome3).forEach {
                    Text("✓  $it", color = t.text, fontSize = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
                }
            }
        }
        BigButton(S.start, "start", onClick = onStart)
        TextButton(onClick = onRestore, modifier = Modifier.testTag("welcome_restore")) { Text(S.restoreFromBackup, color = t.navy, fontSize = 16.sp) }
    }
}

/**
 * First run, after Welcome: which book this phone starts with. The owner's decision (2026-12-07): the app asks personal or business on
 * the first open and makes that book. It is a choice of which book is made FIRST and nothing more: both books exist as one tap on the
 * chip afterwards, so a wrong pick here costs a tap, not a reinstall.
 */
@Composable
fun ModeChoiceScreen(onPick: (Mode) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(S.modeChoiceTitle, color = t.text, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(S.modeChoiceNote, color = t.textSecondary, fontSize = 16.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        BigButton(S.modePersonal, "mode_choice_personal", onClick = { onPick(Mode.PERSONAL) })
        Spacer(Modifier.height(10.dp))
        BigButton(S.modeBusiness, "mode_choice_business", onClick = { onPick(Mode.BUSINESS) })
        TextButton(onClick = onBack, modifier = Modifier.testTag("mode_choice_back")) { Text(S.back, color = t.navy, fontSize = 16.sp) }
    }
}

@Composable
fun ProfileScreen(onDone: (name: String, country: String, currency: String, onFail: () -> Unit) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    var name by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("YE") }
    var showError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(if (isPersonalBook()) P.bookName else S.shopName, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(60); showError = false }, label = { Text(if (isPersonalBook()) P.bookName else S.shopName) },
                isError = showError, supportingText = { if (showError) Text(if (name.isBlank()) S.required else S.shopNameBad) },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("shop_name"),
            )
            Text(S.country, fontWeight = FontWeight.SemiBold, color = t.text)
            S.countries.forEach { (code, label, cur) ->
                val sel = code == country
                Row(
                    Modifier.fillMaxWidth().background(if (sel) t.tealTint else t.surface, RoundedCornerShape(14.dp))
                        .border(1.dp, if (sel) t.teal else t.border, RoundedCornerShape(14.dp))
                        .clickable { country = code }.padding(16.dp).testTag("country_$code"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, color = t.text, fontSize = 18.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    Text(S.currencyName(cur), color = t.textSecondary, fontSize = 14.sp)
                }
            }
            Text(S.currencyNote, color = t.textSecondary, fontSize = 14.sp)
        }
        Box(Modifier.padding(16.dp)) {
            BigButton(S.next, "continue", enabled = !busy) {
                val ok = app.qayyid.domain.ShopName.clean(name)
                if (ok == null) showError = true
                else {
                    busy = true
                    onDone(ok, country, S.countries.first { it.first == country }.third) { busy = false }
                }
            }
        }
    }
}

// ---------- tabs ----------

/**
 * One tab of the bottom bar. The bar's tag is the tab's POSITION in the book's own list ("tab_" + index), and both books have the same
 * five tabs in the same order (tab_0 Home through tab_4 More), so a tag means the same thing in either book.
 */
enum class MainTab(val glyph: String) {
    HOME("home"),
    /** The owner's fourth tab (12 Dec 2026): one place for both directions of the debts, in place of «التحصيل». */
    DEBTS("bell"),
    CUSTOMERS("users"),
    /** The business book's search destination (settled structure, 13 Dec 2026): one place that finds a party by name or
     *  phone and shows what is open, with the role filter inside it instead of a tab per role. */
    SEARCH("search"),
    /** «الميزانيات»: the owner's call (16 Dec, evening) - it takes the slot search held in the bottom bar. Search did not lose its
     *  way in: it keeps its own row in the More grid, and its screen is unchanged. */
    BUDGETS("budgets"),
    SUPPLIERS("truck"),
    /** The personal book's third tab (owner's words, 12 Dec 2026): the cashbook, reachable from the bar instead of from «المزيد». */
    CASHBOOK("cashbook"),
    /** The personal book's fourth tab (owner's words, 12 Dec 2026): one people list, with no customer and no supplier in it. */
    PEOPLE("users"),
    MORE("more"),
}

/**
 * The glyph a tab shows in this book. In the personal book the two party tabs are a pair: the same person, with the arrow leaving him on
 * «لهم دين» (money going to them) and arriving at him on «عليهم دين» (money coming to him). The business book keeps the glyphs it always
 * had, the truck for suppliers included, and so does every other tab.
 */
fun MainTab.glyphFor(mode: Mode): String = when {
    this == MainTab.CASHBOOK -> "cashbook"
    // «بحث» carries the app's own magnifier in both books.
    this == MainTab.SEARCH -> "search"
    this == MainTab.BUDGETS -> "budgets"
    mode != Mode.PERSONAL -> glyph
    this == MainTab.SUPPLIERS -> "personArrow"
    this == MainTab.CUSTOMERS -> "personArrowIn"
    else -> glyph
}

/** The tab's own label in this book. The personal book names the two party tabs for the debt: «عليهم دين» and «لهم دين». Everything
 *  else is the same word in both books. */
fun MainTab.label(mode: Mode): String = when (this) {
    MainTab.HOME -> S.home
    MainTab.CUSTOMERS -> if (mode == Mode.PERSONAL) P.debtors else S.customers
    MainTab.SEARCH -> S.searchTab
    MainTab.BUDGETS -> S.budgetsTitle
    MainTab.SUPPLIERS -> if (mode == Mode.PERSONAL) P.creditors else S.suppliers
    // The owner's own labels for the personal bar (12 Dec 2026): «الديون» and «الصندوق». The business bar keeps «ديون» as it was.
    MainTab.DEBTS -> if (mode == Mode.PERSONAL) P.debtsTab else S.debts
    MainTab.CASHBOOK -> if (mode == Mode.PERSONAL) P.cashbookTab else S.cashbookTitle
    MainTab.PEOPLE -> P.people
    MainTab.MORE -> S.more
}

/** Both books share five destinations when Cashbook is enabled in that book. «الميزانيات» takes the fourth slot in both books: the
 *  shop's budgets are the shop's own, counted from the shop's own cashbook, so a shop has a budget to open too. «بحث» loses that slot
 *  in the personal book and in the shop alike, and stays reachable from the More grid, which already has its row. */
fun tabsFor(mode: Mode, cashbookEnabled: Boolean = true): List<MainTab> =
    // «الميزانيات» has the fourth slot in both books: the shop's budgets are the shop's own, counted from the shop's own cashbook. «بحث»
    // loses the slot in the shop the way it did in the personal book, and stays reachable from the More grid, which already has its row.
    listOf(MainTab.HOME, MainTab.DEBTS, MainTab.CASHBOOK, MainTab.BUDGETS, MainTab.MORE)
        .filter { it != MainTab.CASHBOOK || cashbookEnabled }

@Composable
fun MainScaffold(
    tab: Int, onTab: (Int) -> Unit, snap: Snapshot, onNewDebt: () -> Unit, onNewPayment: () -> Unit,
    onAddParty: (Side) -> Unit, onParty: (String, Side) -> Unit, onEntry: (String) -> Unit, onMore: (String) -> Unit,
    /** Brings an archived party back to the lists, from the archived view of a party list. */
    onRestoreParty: (String) -> Unit = {},
    /** Opens the archived-parties screen, the one visible route back for a party no list shows. */
    onArchived: () -> Unit = {},
    onNewTx: () -> Unit = {},
    /** The same action started from a known direction, for the screens that are already showing one. */
    onNewTxSide: (Side) -> Unit = {},
    cashbookEnabled: Boolean = true,
    /** Whose book this screen renders. Required: a composable that shows a book without being told whose it is is how the wrong
     *  category lists get offered. The default snapshot below is this book's empty state, never the business one. */
    cashMode: Mode,
    cashSnap: app.qayyid.data.CashbookSnapshot = app.qayyid.data.CashbookSnapshot.emptyFor(cashMode),
    onAddCash: (app.qayyid.data.CashKind) -> Unit = {},
    cashUnreadable: Boolean = false,
    cashUnreadableTitle: String = S.cashUnreadableTitle,
    backupBanner: (@Composable () -> Unit)? = null,
) {
    val t = LocalTokens.current
    // The reminder is on by default, so ask for the Android 13+ notification permission once, when the first person is added (not at first launch).
    val mctx = androidx.compose.ui.platform.LocalContext.current
    val notifAsk = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    val hasPeople = snap.partiesOf(Side.RECEIVABLE).isNotEmpty()
    androidx.compose.runtime.LaunchedEffect(hasPeople) {
        val q = mctx.applicationContext as app.qayyid.QayyidApp
        if (hasPeople && android.os.Build.VERSION.SDK_INT >= 33 && q.prefs.remindersOn && !q.prefs.sp.getBoolean("notif_asked", false) &&
            androidx.core.content.ContextCompat.checkSelfPermission(mctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            q.prefs.sp.edit().putBoolean("notif_asked", true).apply()
            notifAsk.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // The tabs this book has, and the one the index points at. A switch resets the index to Home (MainActivity does that when it opens
    // the other book), and the fallback here means a stale index can never open a tab the book does not have: a book whose suppliers
    // tab is gone cannot be left showing it.
    val tabs = tabsFor(cashMode, cashbookEnabled)
    val currentTab = tabs.getOrElse(tab) { MainTab.HOME }
    // A search field with focus means the keyboard is up and the person is hunting a row, not adding one. The floating
    // "new transaction" button would then sit on top of the list's total line, so it steps aside until the focus clears.
    var listSearchFocused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(t.bg, t.bgEnd)))) {
        Box(Modifier.weight(1f)) {
            when (currentTab) {
                MainTab.HOME -> HomeScreen(
                    snap, onNewDebt, onNewPayment, { onAddParty(Side.RECEIVABLE) }, onEntry,
                    onBackup = { onMore("backup") },
                    cashbookEnabled = cashbookEnabled,
                    cashMode = cashMode,
                    cashSnap = cashSnap,
                    onAddCash = onAddCash,
                    cashUnreadable = cashUnreadable,
                    cashUnreadableTitle = cashUnreadableTitle,
                    onOpenCashbook = { onMore("cashbook") },
                    onOpenBudgets = { onMore("budgets") },
                    banner = backupBanner,
                )
                MainTab.SEARCH -> SearchScreen(
                    snap, onParty, onAddParty, personal = cashMode == Mode.PERSONAL, onOpenEntry = onEntry,
                )
                MainTab.CUSTOMERS -> PartyListScreen(snap, Side.RECEIVABLE, onAddParty, onParty, personal = cashMode == Mode.PERSONAL,
                    onRestore = onRestoreParty, onSearchFocus = { listSearchFocused = it })
                // The personal book's payable side says «لهم دين», the same words as its tab. Without the flag this screen
                // kept the business words in a personal book: «الموردون» over it and «مورد جديد» on its empty state, which
                // the personal walkthrough photographed.
                MainTab.SUPPLIERS -> PartyListScreen(snap, Side.PAYABLE, onAddParty, onParty, personal = cashMode == Mode.PERSONAL,
                    onRestore = onRestoreParty, onSearchFocus = { listSearchFocused = it })
                // The row decides the side: a «دين عليك» row is the shop's own debt, and opening it on the receivable side
                // showed the merchant a profile whose actions were the other direction's. The «عملية جديدة» button is the tab's own,
                // and it opens the form on the side the visible view names.
                MainTab.DEBTS -> DebtsScreen(snap, onParty = { id, side -> onParty(id, side) }, onNewTx = onNewTxSide, onAddParty = onAddParty, onArchived = onArchived)
                // «الصندوق» opens the cashbook's own route (the tab's onClick does it); this scaffold never renders it.
                MainTab.CASHBOOK -> {}
                // The bar's «الميزانيات» opens its own route (the tab's onClick does it), so this scaffold never renders it - the same
                // arrangement «الصندوق» already has. The slot only exists in the personal book, where budgets do.
                MainTab.BUDGETS -> {}
                MainTab.PEOPLE -> PeopleScreen(snap, { onAddParty(Side.RECEIVABLE) }, onParty, onSearchFocus = { listSearchFocused = it })
                MainTab.MORE -> MoreScreen(onMore, cashbookEnabled, personal = cashMode == Mode.PERSONAL)
            }
        }
        // The button gets a strip of its own under the content instead of floating over it: floating, it sat on top of a card in the
        // middle of Home's list, and padding at the end of a list cannot move a card out from under a floating button. The content
        // area now ends above the strip, so nothing scrolls under the button. It still steps aside while a list's search field has
        // focus: the keyboard is up and the person is hunting a row, not adding one.
        if (!listSearchFocused && (currentTab == MainTab.HOME || currentTab == MainTab.CUSTOMERS || currentTab == MainTab.SUPPLIERS)) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                val dd = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dd.density, minOf(dd.fontScale, 1.15f))) {
                val fabShape = RoundedCornerShape(24.dp)
                androidx.compose.material3.Button(
                    onClick = onNewTx, shape = fabShape,
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = t.onNavy),
                    elevation = androidx.compose.material3.ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.height(44.dp).shadow(8.dp, fabShape, ambientColor = Color(0x381F6662), spotColor = Color(0x4A1F6662))
                        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(if (t.isDark) listOf(Color(0xFF7BC4BC), Color(0xFF5FA8A1)) else listOf(Color(0xFF1F6662), Color(0xFF2A7B76))), fabShape)
                        .testTag("new_tx"), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
                ) { Text(S.newTx, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold) }
                }
        }
        // The bottom bar keeps text at most 1.15x so five labels fit; the rest of the screen follows the phone's font size.
        val d = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1.15f))) {
        NavigationBar(containerColor = t.navBg, tonalElevation = 0.dp, modifier = Modifier.height(68.dp).drawBehind { drawLine(t.navBorder, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx()) }) {
            tabs.forEachIndexed { i, item ->
                val selected = currentTab == item
                NavigationBarItem(
                    // «الصندوق» opens the cashbook's route rather than a tab of its own: the bar says where it goes, and the
                    // screen is the one the book already has.
                    // «الصندوق» and «الميزانيات» open their own routes rather than a tab of their own: the bar says where it goes,
                    // and the screen is one the book already has.
                    selected = selected,
                    onClick = {
                        when (item) {
                            MainTab.CASHBOOK -> onMore("cashbook")
                            MainTab.BUDGETS -> onMore("budgets")
                            else -> onTab(i)
                        }
                    },
                    icon = { NavGlyph(item.glyphFor(cashMode), if (selected) t.navActive else t.navInactive, selected) },
                    label = { Text(item.label(cashMode), fontSize = 11.sp, maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                    colors = androidx.compose.material3.NavigationBarItemDefaults.colors(selectedTextColor = t.navActive, unselectedTextColor = t.navInactive, indicatorColor = t.navIndicator),
                    modifier = Modifier.testTag("tab_" + i),
                )
            }
        }
        }
    }
}

/**
 * The archived parties, both sides, with the balance each one still holds and the one action there is: bring it back to the lists.
 *
 * Archiving is refused while money is owed, so a party here with a balance is a state a later reversal or a restore produced. Until this
 * screen existed the only way back was the archived filter inside one party list, which a merchant has to remember, and there was no route
 * at all from «المزيد» (deep check, 22 Dec 2026). The balance is shown because a party on no list must not hold money silently.
 */
@Composable
fun ArchivedPartiesScreen(snap: Snapshot, onRestore: (String) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val personal = isPersonalBook()
    val rows = remember(snap) {
        Side.values().flatMap { side ->
            snap.archivedParties(side).map { p -> Triple(p, side, snap.balances(p.id, side).filter { it.second != 0L }) }
        }
    }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.archivedTitle, onBack)
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), androidx.compose.ui.Alignment.Center) {
                Text(S.archivedNone, color = t.textSecondary, modifier = Modifier.testTag("archived_none"))
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows.size) { i ->
                    val (p, side, bal) = rows[i]
                    Column(
                        Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
                            .padding(14.dp).testTag("archived_party_" + p.name),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(p.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (side == Side.RECEIVABLE) S.archivedSideCustomer else S.archivedSideSupplier, color = t.textSecondary, fontSize = 12.sp)
                        if (bal.isEmpty()) Text(S.archivedNoBalance, color = t.textSecondary, fontSize = 13.sp)
                        else for ((c, v) in bal) Text(
                            rowWithWord(balanceWords(side, v, personal), formatMinor(kotlin.math.abs(v), c) + " " + S.currencyShort(c)),
                            color = t.rust, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("archived_balance_" + p.name),
                        )
                        SoftButton(S.archivedRestore, "archived_restore_" + p.name, Modifier.fillMaxWidth()) { onRestore(p.id) }
                    }
                }
            }
        }
    }
}

@Composable
fun MoreScreen(onOpen: (String) -> Unit, cashbookEnabled: Boolean = true, personal: Boolean = false) {
    val t = LocalTokens.current
    val itemsList = buildList {
        if (cashbookEnabled) add(Triple("cashbook", S.cashbookTitle, "المدخولات والمصروفات"))
        // «الميزانيات» in both books: each book has its own file and counts its own spending, so the shop's row opens the shop's budgets.
        add(Triple("budgets", S.budgetsTitle, S.budgetsSub))
        add(Triple("search", S.searchTab, S.moreSearchSub))
        // The archived parties, where he looks for them: the party lists keep their own archived view, and this is the route that does not
        // depend on remembering which list it was in.
        add(Triple("archived", S.archivedTitle, S.archivedSub))
        add(Triple("backup", S.backupTitle, "حفظ واسترجاع البيانات"))
        add(Triple("rates", S.ratesTitle, "تحويل العملات"))
        add(Triple("license", S.licenseTitle, "تفاصيل الاشتراك"))
        // The edit log had a route and no way to reach it: the menu is where he looks for it (deep check, 22 Dec 2026).
        add(Triple("editlog", S.editLogTitle, S.moreEditLogSub))
        add(Triple("security", S.security, "حماية التطبيق"))
        add(Triple("settings", S.settings, "العملة والمظهر"))
        add(Triple("about", S.aboutTitle, "معلومات النسخة"))
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(S.more, null)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            squareTileGrid(
                itemsList.map { (id, label, sub) ->
                    SquareTileItem(key = "more_$id", expanded = false) { mod ->
                        SquareActionTile(
                            title = label,
                            subtitle = sub,
                            onClick = { onOpen(id) },
                            modifier = mod.testTag("menu_$id"),
                            iconBg = t.lavTint,
                        ) {
                            NavGlyph(id, t.navy, false)
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun SoonScreen(title: String) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title, null)
        EmptyState("${S.comingSoon}. ${S.notDone}.", null, "none") {}
    }
}

@Composable
fun HomeScreen(
    snap: Snapshot, onNewDebt: () -> Unit, onNewPayment: () -> Unit, onAddFirst: () -> Unit, onEntry: (String) -> Unit,
    /**
     * The day this screen calls today, passed in as a value.
     *
     * Production takes the default. A case that has to name a date that is not today composes the screen with its own - a value, not
     * shared state, so nothing leaks into another case, another thread or a stored row: the app's own clock is untouched, and the
     * cashbook write guards and the stored-date defaults keep reading the real one (audit, 19 Dec 2026).
     */
    today: java.time.LocalDate = app.qayyid.data.LocalClock.today(),
    onBackup: () -> Unit = {},
    cashbookEnabled: Boolean = true,
    cashMode: Mode,
    cashSnap: app.qayyid.data.CashbookSnapshot = app.qayyid.data.CashbookSnapshot.emptyFor(cashMode),
    onAddCash: (app.qayyid.data.CashKind) -> Unit = {},
    cashUnreadable: Boolean = false,
    cashUnreadableTitle: String = S.cashUnreadableTitle,
    onOpenCashbook: () -> Unit = {},
    /** Opens the budgets screen - the same route the bottom bar's «الميزانيات» opens. */
    onOpenBudgets: () -> Unit = {},
    /** A banner at the top of Home, above everything else it shows: the once-per-book backup prompt, as the owner asked, a card and
     *  not a dialog over the book. Null draws nothing. */
    banner: (@Composable () -> Unit)? = null,
) {
    val t = LocalTokens.current
    // The personal book says its own words: people instead of customers and suppliers, and a debt instead of a customer's debt. Every
    // one of those words lives in P, so changing one is one line and the business copy is untouched.
    val personal = cashMode == Mode.PERSONAL
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lastBackup = (ctx.applicationContext as? app.qayyid.QayyidApp)?.let { app.qayyid.data.BackupController(it, it.mode()).lastBackupAt } ?: 0L // read every time: a backup does not change the snapshot
    Column(Modifier.fillMaxSize()) {
        TopBar(
            title = S.appName,
            onBack = null,
            subtitle = snap.business?.name,
            trailing = snap.business?.name?.takeIf { it.isNotBlank() }?.let { shop ->
                { IconBadge(shop.take(1), t.barSurface, t.onBar, 36) }
            },
        )
        // A book with nothing in it opens on Home, with «أضف أول شخص» as a card at the top of the tiles rather than a whole screen in
        // front of him: «عند الدخول للتطبيق اول مرة مش اول شيء يظهر إضافة شخص، خليه يفتح على الرئيسية على طول» (owner, 19 Dec 2026). A
        // supplier-only or archived-only shop has data and was never empty here.
        val emptyBook = snap.isEmptyShop && cashSnap.entries.isEmpty()
        banner?.invoke()
        val monthStart = today.withDayOfMonth(1).toString()
        val prefs = (ctx.applicationContext as? app.qayyid.QayyidApp)?.prefs
        // The backups say nothing on Home until they go wrong, and then they say it here: the merchant who never opens
        // Settings still learns that his copies stopped. Both lines are the ones that section already uses.
        val backupWarnings = backupWarningLines(prefs)
        // The same place, one line: a file this book owns could not be read at launch. Read from the tagged startup read failure and
        // not from the ring's newest line, which also holds restores, exports, reminders and mode switches (audit, 20 Dec 2026).
        val startupReadLine = startupReadWarning(prefs)
        // The same place and the same treatment, one line, for a write the app refused: [Prefs.writeFailures] was written from
        // every refusal path and read by nothing, so a merchant saw it once at the moment and never again (main's instruction,
        // 22 Dec 2026). It says what it is - a write, not a read - because the two are different faults and the sentences must not
        // trade places.
        val writeRefusedLine = writeFailureWarning(prefs)
        val rawCurs = snap.activeCurrencies()
        val baseCur = baseCurrency(snap)
        val curs = currencyOrder(rawCurs, snap.currencyUsage)
        // With a very large phone font two cards side by side would clip the amounts: stack them instead.
        val stack = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        // The receivables card shows what customers still owe, not the net: a customer's unspent credit must not pull
        // down what another customer owes. The net stays what it always was, totals() of the side, and it is the figure
        // the net tile and every report read. The estimate card is fed what is owed as well: a deposit no debt uses is
        // money already in the till, and a projection that dropped by it would be predicting less money to collect
        // because some of it arrived early.
        val rec = snap.openDebtsTotals()
        val recNet = snap.totals(Side.RECEIVABLE)
        val pay = snap.totals(Side.PAYABLE)
        // The payables card reads open bills, the same rule the receivables card has always had: a supplier's credit (a
        // payment no bill used) must not pull down what another supplier is still owed. The net card keeps totals().
        val payOpen = snap.openDebtsTotals(Side.PAYABLE)
        var openNet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openRec by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openPay by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openMonth by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openCash by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openEst by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openAging by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        var openWeek by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        // The statistics block's period lives here, beside the cards' open flags, and not inside the lazy tile: the tile's
        // composition is disposed when the card scrolls out of the list, so a remember inside it came back as «شهر» and the
        // merchant's «سنة» was silently lost by scrolling (19 Dec 2026).
        var statsPeriod by androidx.compose.runtime.saveable.rememberSaveable {
            mutableStateOf(app.qayyid.data.HomeStatsPeriod.MONTH)
        }
        val c0 = curs.firstOrNull().orEmpty()
        val c0Short = if (c0.isNotEmpty()) S.currencyShort(c0) else ""
        // The currency the person chose for the one-currency view, or null when it is off. With it on, every headline figure below
        // is the per-currency amounts added up in this one currency, never the book's own currency alone.
        val oneBase = OneCurrencyView.base
        val custDebtCount = snap.customersWithBalance()
        val supDebtCount = snap.suppliersWithBalance()
        val coll = curs.map { c -> c to snap.flow("PAYMENT", Side.RECEIVABLE, c, monthStart, today.toString()) }
        val buy = curs.map { c -> c to snap.flow("DEBT", Side.PAYABLE, c, monthStart, today.toString()) }

        val homeTiles = buildList<SquareTileItem> {
            // «الميزانيات» first, because he asked to see it on Home without opening anything else. It carries the budget nearest its
            // limit (or the one already past it) with the same figure and the same words the budgets screen uses, so the tile and the
            // screen cannot describe the same budget differently. With no budget it says what the tile is for instead of sitting blank.
            add(SquareTileItem("home_budgets", false) { mod ->
                SquareActionTile(
                    title = S.budgetsTitle,
                    subtitle = S.budgetsSub,
                    onClick = onOpenBudgets,
                    modifier = mod.testTag("home_budgets"),
                    iconBg = t.lavTint,
                ) { NavGlyph("budgets", t.navy, false) }
            })
            if (curs.isNotEmpty()) {
                add(SquareTileItem("home_net", openNet) { mod ->
                    val net = curs.map { c -> c to (recNet.firstOrNull { it.first == c }?.second ?: 0L) - (pay.firstOrNull { it.first == c }?.second ?: 0L) }
                    // One-currency view: the net added up in the currency the person chose, and a currency with no rate named under
                    // the figure instead of counted as zero. The split beside it reads the same sums, so the two cannot disagree.
                    val netOne = oneBase?.let { totalInBase(net, it) }
                    // The bar splits unpaid invoices, and its two inputs are the same two numbers the receivables and payables
                    // cards beside it show: open receivables and open payables in the display currency, or both converted into the
                    // one-currency view's currency when that view is on. Not the netted balances and no offsetting, because an
                    // open-invoice total is never negative - which is what the earlier clamp and then the netting were surviving.
                    // The net line above is a different statement: receivables minus payables including credits, so a 500 bill and a
                    // 200 credit read +700 there and 100/0 here. Neither figure is derived from the other.
                    val rOne = oneBase?.let { totalInBase(rec, it).sumMinor }
                    val pOne = oneBase?.let { totalInBase(payOpen, it).sumMinor }
                    val r0 = (rOne ?: (rec.firstOrNull { it.first == c0 }?.second ?: 0L)).coerceAtLeast(0L)
                    val p0 = (pOne ?: (payOpen.firstOrNull { it.first == c0 }?.second ?: 0L)).coerceAtLeast(0L)
                    val net0 = netOne?.sumMinor ?: (net.firstOrNull()?.second ?: 0L)
                    // Every currency with a balance on its own line, display currency first. The list is already per
                    // currency (Store.totals never adds across currencies), so nothing is converted and no rate is needed.
                    // Four at most; the card holds every one of them when it is open.
                    val netAll = currencyOrder(net.filter { it.second != 0L }.map { it.first }, snap.currencyUsage)
                        .mapNotNull { c -> net.firstOrNull { it.first == c } }
                    // Four lines, or two when the phone's font is very large so the card keeps its shape without shrinking the
                    // type. The rest are in the card when it is open, and the marker says how many.
                    val netCap = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 2 else 4
                    val netShown = netAll.take(netCap)
                    val netLines = if (netOne != null) null else netShown.map { (c, v) ->
                        // Each line carries its own direction word, the same one the card's open rows use, so a negative line
                        // under a neutral heading cannot be read as money for the shop.
                        SummaryLine(
                            rowWithWord(netRowWord(v), formatMoney(app.qayyid.export.Unsigned.magnitude(v), c)),
                            if (v < 0L) Color(0xFFFCA5A5) else Color(0xFF6EE7B7),
                        )
                    }
                    val netMore = if (netOne != null) 0 else netAll.size - netShown.size
                    val pctMe = splitPercentOwedToMe(r0, p0)
                    // The label is gated on whether the bar is telling him something the row above cannot: more than one currency
                    // row, or a basis currency with no row of its own - the net-cancels-to-zero-with-open-invoices case, where the
                    // bar is the only thing saying anything about that currency. Bare only when the one visible row IS the basis
                    // currency, so the common one-currency book reads exactly as it does today.
                    val showBarLabel = netLines != null && (netLines.size > 1 || netShown.none { it.first == c0 })
                    val netGrad = if (t.isDark) {
                        listOf(Color(0xFF1C2F3B), Color(0xFF213C47), Color(0xFF1C3642))
                    } else {
                        listOf(Color(0xFF18303D), Color(0xFF1E434E), Color(0xFF1B3B4B))
                    }
                    val netMuted = t.text.copy(alpha = 0.82f)
                    CollapsibleCard(
                        // A neutral heading as soon as the card carries more than one currency: «الصافي» alone, because a card
                        // with one currency up and another down cannot be described by «الصافي لك» or «الصافي عليك». Each line
                        // then carries its own colour. One currency keeps the heading and the colour it always had.
                        title = when {
                            netLines != null && netLines.size > 1 -> S.netLabel
                            net0 > 0L -> S.netLabelMine
                            net0 < 0L -> S.netLabelOwed
                            else -> S.netLabel
                        },
                        // The bar describes one currency's split - the display currency - while the card under it can be showing
                        // several. It says which currency it is describing whenever more than one is on the card, and stays bare
                        // when there is only one, so its scope is never something the merchant has to guess. It does not claim to
                        // explain the net line: that line is receivables minus payables, the bar is the two sides of one currency.
                        //
                        // Nothing on either side means no split and no subtitle: a labelled 0/0 says less than nothing.
                        //
                        // It is deliberately kept when its own currency has no visible net row - a currency whose net cancels to
                        // zero but which still has open invoices. That is exactly the case where the bar tells him something the
                        // net line cannot, and hiding it would be the one thing he has asked us not to do all afternoon. The
                        // label is what makes it honest, not its absence.
                        subtitle = if (r0 + p0 > 0L)
                            "${S.splitOwedToMe} ${isolate("$pctMe%")} · ${S.splitIOwe} ${isolate("${100 - pctMe}%")}" +
                                (if (showBarLabel) " · " + S.currencyShort(c0) else "")
                        else null,
                        glyph = "◈",
                        glyphBg = Color(0x24FFFFFF),
                        glyphColor = Color.White,
                        // The number he looks at first carries its equivalent too, from the same helper as the rows, so the
                        // card and the rows can never drift. No currency in play means nothing to convert: plain number.
                        summaryText = if (netOne != null) formatMoney(app.qayyid.export.Unsigned.magnitude(net0), oneBase)
                        else if (netLines.isNullOrEmpty() && c0.isNotEmpty()) formatMinor(0L, c0) else null,
                        summaryLines = netLines,
                        summaryMore = if (netMore > 0) "+" + netMore else null,
                        // Two notes, and nothing when neither exists: joined with `+`, two nulls became the word «nullnull»
                        // under the figures (Hameed, 13 Dec 2026).
                        // One route for both causes, the same one the three cards below use: a currency left out of the total is named with
                        // the reason that is actually its own, and the two overflow causes are not reported as a missing rate.
                        summaryNote = notesText(estimateNotes(oneBase, null), cardExclusionNotes(netOne?.exclusions)),
                        summaryColor = if (net0 < 0L) Color(0xFFFCA5A5) else Color(0xFF6EE7B7),
                        heroGradient = netGrad,
                        heroSheet = true,
                        expanded = openNet,
                        onToggle = { openNet = !openNet },
                        topAligned = true,
modifier = mod.testTag("card_net"),
                        pageTag = "page_card_net",
                    ) {
                        net.forEachIndexed { i, (c, v) ->
                            val amtCol = onCardColor(if (v < 0) Color(0xFFFCA5A5) else if (i == 0) Color(0xFF6EE7B7) else Color(0xFFD1FAE5))
                            if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) {
                                Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                                    FitAmountText(formatMinor(app.qayyid.export.Unsigned.magnitude(v), c), amtCol, if (i == 0) 32f else 15f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                                    Text(netRowCaption(v, S.currencyShort(c)), color = netMuted, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                }
                            } else
                            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                                FitAmountText(formatMinor(app.qayyid.export.Unsigned.magnitude(v), c), amtCol, if (i == 0) 32f else 15f, FontWeight.ExtraBold, Modifier.weight(1f, fill = false))
                                Text(netRowCaption(v, S.currencyShort(c)), color = netMuted, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        if (r0 + p0 > 0) {
                            // The same helper the subtitle uses, so the two cannot drift.
                            val share = splitPercentOwedToMe(r0, p0) / 100f
                            Row(Modifier.fillMaxWidth().height(7.dp).background(onCardColor(Color(0xFFFCA5A5)).copy(alpha = 0.5f), RoundedCornerShape(99.dp)).testTag("split_bar")) {
                                Box(Modifier.weight(share.coerceIn(0.02f, 0.98f)).fillMaxHeight().background(onCardColor(Color(0xFF6EE7B7)), RoundedCornerShape(99.dp)))
                                Spacer(Modifier.weight((1f - share).coerceIn(0.02f, 0.98f)))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(S.splitOwedToMe + " " + isolate(pctMe.toString() + "%"), color = netMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text(S.splitIOwe + " " + isolate((100 - pctMe).toString() + "%"), color = netMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                })
            }
            add(SquareTileItem("home_rec", openRec) { mod ->
                // The headline currency's total when it has one; otherwise the first currency that has one, and the figure is
                // then labelled with THAT currency's code. The fallback used to hand the figure to formatMoneyEquivalent(c0),
                // so a shop whose display currency had nothing read a USD total under «ر.ي» — a figure under the wrong code.
                val recHead = rec.firstOrNull { it.first == c0 } ?: rec.firstOrNull()
                val recPrimary = recHead?.second ?: 0L
                val recCur = recHead?.first ?: c0
                // One-currency view: what every customer owes, added up in the chosen currency. It adds open debts, never the net, so
                // one customer's unspent credit cannot pull down what another still owes.
                val recOne = oneBase?.let { totalInBase(rec, it) }
                // One line per currency that has a balance, the display currency first: no conversion, no rate. Four at
                // most, and the card holds all of them when it is open.
                val recAll = currencyOrder(rec.filter { it.second != 0L }.map { it.first }, snap.currencyUsage)
                    .mapNotNull { c -> rec.firstOrNull { it.first == c } }
                val recCap = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 2 else 4
                val recShown = recAll.take(recCap)
                val recLines = if (recOne != null) null else recShown.map { (c, v) -> SummaryLine(formatMoney(app.qayyid.export.Unsigned.magnitude(v), c)) }
                val recMore = if (recOne != null) 0 else recAll.size - recShown.size
                val pineGrad = if (t.isDark) {
                    listOf(Color(0xFF163A3E), Color(0xFF1B4D4C), Color(0xFF1E4254))
                } else {
                    listOf(Color(0xFF144D46), Color(0xFF1B655C), Color(0xFF1E5266))
                }
                CollapsibleCard(
                    title = if (personal) P.receivableTitle else S.totalCustomerDebt,
                    subtitle = (if (personal) P.peopleOweMeCount(custDebtCount.toLong()) else S.customersWithDebtCount(custDebtCount.toLong())).keepLastWordsTogether(),
                    glyph = "↓",
                    glyphBg = Color(0x29FFFFFF),
                    glyphColor = Color.White,
                    sheetGlyphBg = t.tealTint,
                    sheetGlyphColor = t.teal,
                    summaryText = if (recOne != null) formatMoney(app.qayyid.export.Unsigned.magnitude(recOne.sumMinor), oneBase)
                    else if (recLines.isNullOrEmpty() && recCur.isNotEmpty()) formatMinor(0L, recCur) else null,
                    summaryLines = recLines,
                    summaryMore = if (recMore > 0) "+" + recMore else null,
                    summaryNote = estimateNotes(oneBase, null),
                    summaryExclusions = cardExclusionNotes(recOne?.exclusions),
                    summaryColor = Color(0xFF8CE6CE),
                    heroGradient = pineGrad,
                    borderColor = Color(0x428CE6CE),
                    expanded = openRec,
                    onToggle = { openRec = !openRec },
                    topAligned = true,
modifier = mod.testTag("card_receivable"),
                    pageTag = "page_card_receivable",
                ) {
                    val rows = if (rec.isNotEmpty()) rec else if (c0.isNotEmpty()) listOf(c0 to 0L) else emptyList()
                    rows.forEach { (c, v) ->
                        AmountWithCurrency(formatMinor(v, c), t.teal, 20f, S.currencyShort(c), t.textSecondary, 12f)
                    }
                    // What the shop is holding for its customers, on its own line and in the colour of money it owes
                    // back. Never added into the total above: a deposit is already a payment inside that total, so
                    // showing the balance next to it is what keeps the two apart instead of counting them twice.
                    val held = snap.walletTotals()
                    if (held.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(if (personal) P.walletHeldByPeople else S.walletHeldByShop, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("wallet_held_label"))
                        held.forEach { (c, v) ->
                            AmountWithCurrency(formatMinor(v, c), t.rust, 15f, S.currencyShort(c), t.textSecondary, 12f,
                                modifier = Modifier.testTag("wallet_held_" + c))
                        }
                    }
                }
            })
            add(SquareTileItem("home_pay", openPay) { mod ->
                // Same rule as the receivable card: the figure carries the code of the currency it is actually in.
                val payHead = payOpen.firstOrNull { it.first == c0 } ?: payOpen.firstOrNull()
                val payPrimary = payHead?.second ?: 0L
                val payCur = payHead?.first ?: c0
                // One-currency view: what every supplier is still owed, added up in the chosen currency, on the same open-bills rule.
                val payOne = oneBase?.let { totalInBase(payOpen, it) }
                // Same rule as the other two cards: one line per currency with a balance, display currency first.
                val payAll = currencyOrder(payOpen.filter { it.second != 0L }.map { it.first }, snap.currencyUsage)
                    .mapNotNull { c -> payOpen.firstOrNull { it.first == c } }
                val payCap = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 2 else 4
                val payShown = payAll.take(payCap)
                val payLines = if (payOne != null) null else payShown.map { (c, v) -> SummaryLine(formatMoney(app.qayyid.export.Unsigned.magnitude(v), c)) }
                val payMore = if (payOne != null) 0 else payAll.size - payShown.size
                val plumGrad = if (t.isDark) {
                    listOf(Color(0xFF462634), Color(0xFF552F3D), Color(0xFF3E2840))
                } else {
                    listOf(Color(0xFF5E2938), Color(0xFF753847), Color(0xFF5A344C))
                }
                CollapsibleCard(
                    title = if (personal) P.payableTitle else S.totalSupplierDebt,
                    subtitle = (if (personal) P.peopleIOweCount(supDebtCount.toLong()) else S.suppliersWithDebtCount(supDebtCount.toLong())).keepLastWordsTogether(),
                    glyph = "↑",
                    glyphBg = Color(0x29FFFFFF),
                    glyphColor = Color.White,
                    sheetGlyphBg = t.rustTint,
                    sheetGlyphColor = t.rust,
                    summaryText = if (payOne != null) formatMoney(app.qayyid.export.Unsigned.magnitude(payOne.sumMinor), oneBase)
                    else if (payLines.isNullOrEmpty() && payCur.isNotEmpty()) formatMinor(0L, payCur) else null,
                    summaryLines = payLines,
                    summaryMore = if (payMore > 0) "+" + payMore else null,
                    summaryNote = estimateNotes(oneBase, null),
                    summaryExclusions = cardExclusionNotes(payOne?.exclusions),
                    summaryColor = Color(0xFFF3B3AD),
                    heroGradient = plumGrad,
                    borderColor = Color(0x42F3B3AD),
                    expanded = openPay,
                    onToggle = { openPay = !openPay },
                    topAligned = true,
modifier = mod.testTag("card_payable"),
                    pageTag = "page_card_payable",
                ) {
                    val rows = if (payOpen.isNotEmpty()) payOpen else if (c0.isNotEmpty()) listOf(c0 to 0L) else emptyList()
                    rows.forEach { (c, v) ->
                        AmountWithCurrency(formatMinor(v, c), t.rust, 20f, S.currencyShort(c), t.textSecondary, 12f)
                    }
                    // The mirror of the customers' held line: money a supplier is holding for the shop is not a debt
                    // paid, so it stands on its own line and never comes off the figure above.
                    val heldBySuppliers = snap.walletTotals(Side.PAYABLE)
                    if (heldBySuppliers.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(if (personal) P.walletHeldByPeople else S.walletHeldBySuppliers, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("wallet_held_payable_label"))
                        heldBySuppliers.forEach { (c, v) ->
                            AmountWithCurrency(formatMinor(v, c), t.rust, 15f, S.currencyShort(c), t.textSecondary, 12f,
                                modifier = Modifier.testTag("wallet_held_payable_" + c))
                        }
                    }
                }
            })
            add(SquareTileItem("home_month", openMonth) { mod ->
                // The period the block shows, from the screen's own state above, and the range it covers. The card's face and its
                // subtitle must come from the same range: the subtitle followed the chips while the amount was built once from
                // monthStart, so «سنة» sat over a month's collections (19 Dec 2026).
                val statsRange = remember(statsPeriod, today) { app.qayyid.data.homeStatsRange(statsPeriod, today) }
                val collCard = if (personal && (statsRange.first != monthStart || statsRange.second != today.toString())) {
                    curs.map { c -> c to snap.flow("PAYMENT", Side.RECEIVABLE, c, statsRange.first, statsRange.second) }
                } else coll
                val collPrimary = collCard.firstOrNull { it.first == c0 }?.second ?: 0L
                // One-currency view: this month's collections added up in the chosen currency, same rule as the cards above.
                val collOne = oneBase?.let { totalInBase(collCard, it) }
                // Every currency that collected something this month, on its own line, display currency first - the same shape
                // as the net card above. One currency's collections used to be printed as the month's, so 200,000 collected in
                // USD read as 0 in YER with nothing on the face of the card saying another currency existed.
                val collAll = currencyOrder(collCard.filter { it.second != 0L }.map { it.first }, snap.currencyUsage)
                    .mapNotNull { c -> collCard.firstOrNull { it.first == c } }
                val collCap = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 2 else 4
                val collShown = collAll.take(collCap)
                val collLines = if (collOne != null) null else collShown.map { (c, v) ->
                    SummaryLine(
                        rowWithWord(netRowWord(v), formatMinor(app.qayyid.export.Unsigned.magnitude(v), c)),
                        if (v < 0L) Color(0xFFF3B3AD) else Color(0xFFA8CCFF),
                    )
                }
                val collMore = if (collOne != null) 0 else collAll.size - collShown.size
                val sapphireGrad = if (t.isDark) {
                    listOf(Color(0xFF1C3258), Color(0xFF254170), Color(0xFF22355C))
                } else {
                    listOf(Color(0xFF1B396B), Color(0xFF27518E), Color(0xFF2B457D))
                }
                CollapsibleCard(
                    // His title for the personal book's block, with the period under it; the shop keeps its own title and its own words.
                    title = if (personal) P.statisticsTitle else S.homeMonthTitle,
                    subtitle = if (personal) {
                        when (statsPeriod) {
                            app.qayyid.data.HomeStatsPeriod.WEEK -> P.periodThisWeek
                            app.qayyid.data.HomeStatsPeriod.MONTH -> S.periodThisMonth
                            app.qayyid.data.HomeStatsPeriod.YEAR -> P.periodThisYear
                        }
                    } else "${S.collectedMonth} · ${S.purchasesMonth}",
                    glyph = "✓",
                    glyphBg = Color(0x29FFFFFF),
                    glyphColor = Color.White,
                    sheetGlyphBg = t.blueTint,
                    sheetGlyphColor = t.blue,
                    summaryText = when {
                        collOne != null -> formatMoney(app.qayyid.export.Unsigned.magnitude(collOne.sumMinor), oneBase)
                        !collLines.isNullOrEmpty() -> null
                        c0.isNotEmpty() -> formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(collPrimary), c0)
                        else -> formatMinor(app.qayyid.export.Unsigned.magnitude(collPrimary), c0)
                    },
                    summaryLines = collLines,
                    summaryMore = if (collMore > 0) "+" + collMore else null,
                    summaryNote = estimateNotes(oneBase, null),
                    summaryExclusions = cardExclusionNotes(collOne?.exclusions),
                    summaryColor = Color(0xFFA8CCFF),
                    heroGradient = sapphireGrad,
                    borderColor = Color(0x42A8CCFF),
                    topAligned = true,
                    expanded = openMonth,
                    onToggle = { openMonth = !openMonth },
                    // The tile's key was never a tag, so the statistics block had no way onto the glass from a test - the case waited 30
                    // seconds for a tag that did not exist (run 50469225130). Named the way its neighbour home_budgets is named.
                    modifier = mod.testTag("home_month"),
                    sheetTagBase = "stats",
                ) {
                    if (personal) {
                        // The four figures, per currency, in his words and with no conversion: each currency summed in itself, the display
                        // currency's group first, and no currency chrome at all when the book holds one.
                        val statsCash = remember(snap, cashSnap) { app.qayyid.data.CashbookAggregator.unifiedItems(snap, cashSnap) }
                        // The debts are the ones RAISED inside the chosen period, not the open balances: his answer of 19 Dec 2026, so all
                        // four figures move with the selector.
                        val statsMine = remember(snap, statsRange) {
                            app.qayyid.data.debtsRaisedIn(snap, Side.RECEIVABLE, statsRange.first, statsRange.second)
                        }
                        val statsOnMe = remember(snap, statsRange) {
                            app.qayyid.data.debtsRaisedIn(snap, Side.PAYABLE, statsRange.first, statsRange.second)
                        }
                        // The display currency, not the one-currency view's base: oneBase is null whenever that view is off, which
                        // is the default, and a null display currency keeps no group at all - so the block drew its chips with
                        // nothing under them on a book with currencies and no entries. The book's own display currency is always
                        // a real currency, so a group always exists and no empty-state fallback is needed (or reachable).
                        val groups = remember(statsCash, statsMine, statsOnMe, statsRange, curs, oneBase) {
                            app.qayyid.data.homeStatsGroups(
                                statsCash, statsMine, statsOnMe, curs, oneBase ?: baseCur, statsRange.first, statsRange.second,
                            )
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (p in listOf(
                                    app.qayyid.data.HomeStatsPeriod.WEEK to P.statsWeek,
                                    app.qayyid.data.HomeStatsPeriod.MONTH to P.statsMonth,
                                    app.qayyid.data.HomeStatsPeriod.YEAR to P.statsYear,
                                )) {
                                    FilterChip(
                                        selected = statsPeriod == p.first,
                                        onClick = { statsPeriod = p.first },
                                        label = { Text(p.second, fontSize = 11.5.sp, maxLines = 1) },
                                        modifier = Modifier.testTag("stats_period_" + p.first.name.lowercase()),
                                    )
                                }
                            }
                            // A read that failed is not a book with nothing in it: the Cashbook card below already says so in
                            // these words, and the block must not answer a failed read with four zeroes (19 Dec 2026).
                            if (cashUnreadable) Text(
                                S.cashHomeUnreadable,
                                color = t.rust,
                                fontSize = 11.5.sp,
                                modifier = Modifier.testTag("stats_cash_unreadable"),
                            )
                            groups.forEach { g ->
                                if (groups.size > 1) Text(
                                    S.currencyName(g.currency),
                                    color = t.textSecondary,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.testTag("stats_currency_" + g.currency),
                                )
                                Column(Modifier.fillMaxWidth().testTag("stats_group_" + g.currency), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    // The two cash figures are the ones the failed read owns, so they are not drawn as zero:
                                    // the notice above says why they are missing, and the debts raised in the period are
                                    // readable from the book itself and stay.
                                    val rowDefs = if (cashUnreadable) listOf(
                                        Triple(P.statsDebtMine, g.debtMineMinor, "debt_mine"),
                                        Triple(P.statsDebtOnMe, g.debtOnMeMinor, "debt_on_me"),
                                    ) else listOf(
                                        Triple(P.statsCashOut, g.cashOutMinor, "cash_out"),
                                        Triple(P.statsCashIn, g.cashInMinor, "cash_in"),
                                        Triple(P.statsDebtMine, g.debtMineMinor, "debt_mine"),
                                        Triple(P.statsDebtOnMe, g.debtOnMeMinor, "debt_on_me"),
                                    )
                                    for (row in rowDefs) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(row.first, color = t.textSecondary, fontSize = 12.sp)
                                            Text(
                                                formatMoney(row.second, g.currency),
                                                color = t.text,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.testTag("stats_" + row.third + "_" + g.currency),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Pair2(stack) { m ->
                            SummaryCard(S.collectedMonth, coll, t.blue, t.blueTint, m, glyph = "✓", lineTag = { "stat_collected_$it" })
                            SummaryCard(S.purchasesMonth, buy, t.lav, t.lavTint, m, glyph = "▣", lineTag = { "stat_purchases_$it" })
                        }
                    }
                }
            })
            if (cashbookEnabled) {
                add(SquareTileItem("home_cashbook", openCash) { mod ->
                    val cashItems = remember(snap, cashSnap) { app.qayyid.data.CashbookAggregator.unifiedItems(snap, cashSnap) }
                    // One-currency view: every row converted to the chosen currency first, then this month's net taken in it, so this
                    // card reads the same way as the four above. A currency with no rate keeps its own figure on its row and is named
                    // under the net instead of being counted as zero.
                    val cashOne = oneBase?.let { cashRowsInBase(cashItems, it) }
                    val cashSum = cashOne?.items ?: cashItems
                    val monthExclusions = cashOne?.exclusions { item ->
                        !item.cancelled && item.dateIso >= monthStart && item.dateIso <= today.toString() && item.amountMinor != 0L
                    }
                    val cashCur = oneBase ?: curs.firstOrNull() ?: app.qayyid.data.CashbookAggregator.currencies(snap, cashSnap).firstOrNull() ?: "YER"
                    val monthCash = remember(cashSum, cashCur, monthStart) {
                        app.qayyid.data.CashbookAggregator.summarize(cashSum, cashCur, monthStart, today.toString())
                    }
                    // The face of this card speaks for the month in every currency the cashbook holds: one currency's net and one
                    // currency's entry count were printed as the month's, so a month spent only in USD read as nothing in YER.
                    val cashCurs = remember(snap, cashSnap) { app.qayyid.data.CashbookAggregator.currencies(snap, cashSnap) }
                    val monthPerCur = remember(cashSum, cashCurs, monthStart) {
                        cashCurs.map { cc -> cc to app.qayyid.data.CashbookAggregator.summarize(cashSum, cc, monthStart, today.toString()) }
                    }
                    val monthEntries = monthPerCur.sumOf { it.second.items.size }
                    val cashCap = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 2 else 4
                    val cashAll = if (oneBase != null) emptyList() else currencyOrder(monthPerCur.filter { it.second.netMinor != 0L }.map { it.first }, snap.currencyUsage)
                        .mapNotNull { code -> monthPerCur.firstOrNull { it.first == code } }
                    val cashShown = cashAll.take(cashCap)
                    val cashLines = if (cashUnreadable || oneBase != null || cashShown.isEmpty()) null else cashShown.map { (code, s) ->
                        SummaryLine(
                            rowWithWord(netRowWord(s.netMinor), formatMinor(app.qayyid.export.Unsigned.magnitude(s.netMinor), code)),
                            if (s.netMinor < 0L) Color(0xFFF3B3AD) else Color(0xFF8BE0D2),
                        )
                    }
                    val cashMore = cashAll.size - cashShown.size
                    val monthNetZero = monthPerCur.all { it.second.netMinor == 0L }
                    val posNet = monthCash.netMinor >= 0L
                    val lagoonGrad = if (t.isDark) {
                        listOf(Color(0xFF143342), Color(0xFF1C4654), Color(0xFF193E48))
                    } else {
                        listOf(Color(0xFF153E4E), Color(0xFF1F5A67), Color(0xFF1B4B53))
                    }
                    CollapsibleCard(
                        title = S.cashbookTitle,
                        subtitle = if (cashUnreadable) cashUnreadableTitle else S.periodThisMonth + " · " + S.entriesCount(monthEntries.toLong()),
                        // A neutral ledger mark, not a currency sign: the slot is a single-character badge, so the owner's word
                        // «صندوق» cannot sit in it and the card's own title carries it.
                        glyph = "▦",
                        glyphBg = Color(0x29FFFFFF),
                        glyphColor = Color.White,
                        sheetGlyphBg = if (posNet) t.tealTint else t.rustTint,
                        sheetGlyphColor = if (posNet) t.teal else t.rust,
                        summaryText = when {
                            cashUnreadable -> S.cashHomeUnreadable
                            !cashLines.isNullOrEmpty() -> null
                            (if (oneBase != null) monthCash.netMinor == 0L else monthNetZero) -> S.cashNetBalanced
                            else -> netText(monthCash.netMinor, cashCur)
                        },
                        summaryLines = cashLines,
                        summaryMore = if (cashMore > 0) "+" + cashMore else null,
                        summaryNote = if (cashUnreadable) null else estimateNotes(oneBase, null),
                        summaryExclusions = if (cashUnreadable) null else cardExclusionNotes(monthExclusions),
                        summaryColor = if (cashUnreadable) Color(0xFFF3B3AD) else if (posNet) Color(0xFF8BE0D2) else Color(0xFFF3B3AD),
                        heroGradient = lagoonGrad,
                        borderColor = Color(0x428BE0D2),
                        expanded = openCash,
                        onToggle = { openCash = !openCash },
                        topAligned = true,
modifier = mod.testTag("home_cashbook"),
                    ) {
                        if (cashUnreadable) {
                            BigButton(cashUnreadableTitle, "home_cash_unreadable", Modifier.fillMaxWidth().padding(16.dp)) { openCash = false; onOpenCashbook() }
                        } else CashbookHomeCardBody(
                            ledger = snap,
                            cash = cashSnap,
                            onAddCash = { kind -> openCash = false; onAddCash(kind) },
                            onOpenFull = { openCash = false; onOpenCashbook() },
                        )
                    }
                })
            }
            if (curs.size >= 2) {
                add(SquareTileItem("home_est", openEst) { mod ->
                    // Both sides are what is still owed, the same figures the two cards above show. The payable side used to
                    // be the NET of its side while the card above it showed open bills, so a supplier's unspent credit pulled
                    // the estimate down and the two cards disagreed about what the shop still owes.
                    EstimateCard(snap, curs, rec, payOpen, expanded = openEst, onToggle = { openEst = !openEst }, modifier = mod)
                })
            }
            add(SquareTileItem("home_aging", openAging) { mod ->
                AgingCard(snap, curs, today, expanded = openAging, onToggle = { openAging = !openAging }, modifier = mod)
            })
            if (curs.isNotEmpty()) {
                add(SquareTileItem("home_week", openWeek) { mod ->
                    val cyanGrad = if (t.isDark) {
                        listOf(Color(0xFF1A344B), Color(0xFF22445E), Color(0xFF213754))
                    } else {
                        listOf(Color(0xFF1E415E), Color(0xFF295978), Color(0xFF29466B))
                    }
                    CollapsibleCard(
                        title = S.weekTitle + if (curs.size > 1) " · " + S.currencyShort(c0) else "",
                        // The personal book's parties are neither customers nor suppliers, and the counts read as counts:
                        // «شخصان عليهما دين · شخص له دين» rather than «2 عملاء · 1 موردون».
                        subtitle = if (personal) P.peopleOweMeCount(custDebtCount.toLong()) + " · " + P.peopleIOweCount(supDebtCount.toLong())
                        else S.customersWithDebtCount(custDebtCount.toLong()) + " · " + S.suppliersWithDebtCount(supDebtCount.toLong()),
                        glyph = "▤",
                        glyphBg = Color(0x29FFFFFF),
                        glyphColor = Color.White,
                        sheetGlyphBg = t.lavTint,
                        sheetGlyphColor = t.navy,
                        heroGradient = cyanGrad,
                        borderColor = Color(0x42A3DCF5),
                        topAligned = true,
                        expanded = openWeek,
                        onToggle = { openWeek = !openWeek },
                        modifier = mod,
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f).background(t.tealTint, RoundedCornerShape(12.dp)).padding(10.dp).testTag("stat_customers")) {
                                Text(if (personal) P.debtors else S.customersWithDebt, color = t.textSecondary, fontSize = 11.sp)
                                Text(custDebtCount.toString(), color = t.teal, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).background(t.rustTint, RoundedCornerShape(12.dp)).padding(10.dp).testTag("stat_suppliers")) {
                                Text(if (personal) P.creditors else S.suppliersWithDebt, color = t.textSecondary, fontSize = 11.sp)
                                Text(supDebtCount.toString(), color = t.rust, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        WeekChart(snap, c0, today, curs.size > 1)
                    }
                })
            }
            add(SquareTileItem("home_backup", false) { mod ->
                val days = if (lastBackup == 0L) -1L else (System.currentTimeMillis() - lastBackup) / 86_400_000L
                val bad = lastBackup == 0L || days >= 7
                val subText = if (lastBackup == 0L) S.backupNever else isolate(app.qayyid.export.StatementCsv.dateText(java.time.Instant.ofEpochMilli(lastBackup).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()))
                val backupGrad = if (bad) {
                    if (t.isDark) listOf(Color(0xFF423122), Color(0xFF523D28), Color(0xFF3C2F2D))
                    else listOf(Color(0xFF573C22), Color(0xFF704D2B), Color(0xFF523B32))
                } else {
                    if (t.isDark) listOf(Color(0xFF222C40), Color(0xFF2C3852), Color(0xFF25334A))
                    else listOf(Color(0xFF29344A), Color(0xFF364561), Color(0xFF2C3D59))
                }
                SquareActionTile(
                    title = S.backupTitle,
                    subtitle = subText,
                    valueText = S.backupAction,
                    valueColor = if (bad) Color(0xFFF5D491) else Color(0xFFCBD8F0),
                    borderColor = if (bad) Color(0x42F5D491) else Color(0x3DCBD8F0),
                    iconBg = Color(0x29FFFFFF),
                    heroGradient = backupGrad,
                    onClick = onBackup,
                    modifier = mod.testTag("home_backup"),
                ) {
                    NavGlyph("backup", if (t.isDark) Color.White else t.navy, false)
                }
            })
        }

        // Tagged so a test can ask this exact list to scroll to one of its own tiles, instead of guessing which scrollable to move.
        // 24dp at the end, not 96: the 96 was the room a floating button needed, and the button now has a strip of its own below.
        LazyColumn(Modifier.weight(1f).testTag("home_tiles"), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The one-currency mode is app-wide, so its control sits on every screen that draws a converted figure. On the lists and
            // the cashbook it was already here; without it on Home a converted card carried no marker and no way to the rates.
            // The empty book's own card, first in the list and above the tiles: the sentence the full screen used to carry, and the same
            // `add_first` control, so the way to add the first person is inside Home and not in front of it.
            if (emptyBook) item {
                Column(Modifier.fillMaxWidth().testTag("home_empty_card"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (personal) P.emptyHome else S.emptyHome, color = t.textSecondary, fontSize = 15.sp, modifier = Modifier.testTag("home_empty_sentence"))
                    BigButton(if (personal) P.addFirstPerson else S.addFirstCustomer, "add_first", Modifier.fillMaxWidth(), onClick = onAddFirst)
                }
            }
            if (curs.isNotEmpty()) item { OneCurrencyChip(snap.activeCurrencies(), "one_currency_home", bare = true) }
            // Above the tiles, because a chain that stopped is the one thing on this screen that is about the safety of
            // everything else on it. Same two sentences the auto-backup section prints, never a new one.
            if (backupWarnings.isNotEmpty()) item {
                Column(Modifier.fillMaxWidth().testTag("home_backup_warning"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for ((i, line) in backupWarnings.withIndex()) {
                        Text(line, color = t.rust, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag(if (i == 0) "home_backup_first" else "home_backup_more"))
                    }
                }
            }
            // Directly under the backup warning and above the cards: what happened, that nothing changed, and where the way out is.
            // No button and no toast - the sentence is the whole notice.
            if (startupReadLine != null) item {
                Text(startupReadLine, color = t.rust, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("home_startup_read_warning"))
            }
            if (writeRefusedLine != null) item {
                Text(writeRefusedLine, color = t.rust, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("home_write_refused_warning"))
            }
            squareTileGrid(homeTiles)
        }
    }
}

/** Two cards side by side, or one under the other when [stack]. The content gets the modifier it must use. */
@Composable
private fun Pair2(stack: Boolean, content: @Composable (Modifier) -> Unit) {
    if (stack) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { content(Modifier.weight(1f)) }
}

/** Debt age instead of "overdue" (owner): no due dates; how long money has been owed. */
@Composable
fun AgingCard(
    snap: Snapshot,
    currencies: List<String>,
    today: java.time.LocalDate,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val t = LocalTokens.current
    var selectedCurrency by remember(currencies) { mutableStateOf(currencies.firstOrNull().orEmpty()) }
    val currency = if (selectedCurrency in currencies) selectedCurrency else currencies.firstOrNull().orEmpty()
    val report = androidx.compose.runtime.remember(snap, currency, today) { snap.agingReport(Side.RECEIVABLE, currency, today) }
    val labels = listOf(S.age0, S.age1, S.age2, S.age3)
    val dayRanges = listOf(S.ageDays0, S.ageDays1, S.ageDays2, S.ageDays3)
    val shades = if (t.isDark) {
        listOf(Color(0xFF4FD1BF), Color(0xFFF2C66D), Color(0xFFF2995A), Color(0xFFF48A7A))
    } else {
        listOf(Color(0xFF1F8A68), Color(0xFFD4951F), Color(0xFFD46522), Color(0xFFC93A2B))
    }
    val rowBgs = if (t.isDark) {
        listOf(
            Color(0xFF34D399).copy(alpha = 0.09f),
            Color(0xFFF2C66D).copy(alpha = 0.09f),
            Color(0xFFF2995A).copy(alpha = 0.10f),
            Color(0xFFF48A7A).copy(alpha = 0.11f)
        )
    } else {
        listOf(Color(0xFFEFFAF5), Color(0xFFFFF9EB), Color(0xFFFFF4EB), Color(0xFFFEF2F2))
    }
    val rowOpenBgs = if (t.isDark) {
        listOf(
            Color(0xFF34D399).copy(alpha = 0.15f),
            Color(0xFFF2C66D).copy(alpha = 0.15f),
            Color(0xFFF2995A).copy(alpha = 0.16f),
            Color(0xFFF48A7A).copy(alpha = 0.17f)
        )
    } else {
        listOf(Color(0xFFE3F5EC), Color(0xFFFDF1D4), Color(0xFFFDE7D5), Color(0xFFFCE3E2))
    }
    val rowBorders = if (t.isDark) {
        listOf(
            Color(0xFF34D399).copy(alpha = 0.22f),
            Color(0xFFF2C66D).copy(alpha = 0.23f),
            Color(0xFFF2995A).copy(alpha = 0.24f),
            Color(0xFFF48A7A).copy(alpha = 0.25f)
        )
    } else {
        listOf(
            Color(0xFF1F8A68).copy(alpha = 0.22f),
            Color(0xFFD4951F).copy(alpha = 0.24f),
            Color(0xFFD46522).copy(alpha = 0.24f),
            Color(0xFFC1382A).copy(alpha = 0.23f)
        )
    }
    val trackColors = if (t.isDark) {
        listOf(
            Color(0xFF34D399).copy(alpha = 0.17f),
            Color(0xFFF2C66D).copy(alpha = 0.17f),
            Color(0xFFF2995A).copy(alpha = 0.18f),
            Color(0xFFF48A7A).copy(alpha = 0.18f)
        )
    } else {
        listOf(
            Color(0xFF1F8A68).copy(alpha = 0.15f),
            Color(0xFFD4951F).copy(alpha = 0.16f),
            Color(0xFFD46522).copy(alpha = 0.16f),
            Color(0xFFC1382A).copy(alpha = 0.15f)
        )
    }
    val accentTexts = if (t.isDark) {
        listOf(Color(0xFF6EE7B7), Color(0xFFFCD34D), Color(0xFFFDBA74), Color(0xFFFCA5A5))
    } else {
        listOf(Color(0xFF136B50), Color(0xFF9A690D), Color(0xFFB34C10), Color(0xFFB5382A))
    }
    // Whether any currency has aged money, so the settled line is never printed while another currency is not.
    val anyAgedElsewhere = androidx.compose.runtime.remember(snap, currencies, today) {
        currencies.any { c -> snap.agingReport(Side.RECEIVABLE, c, today).totalMinor > 0L }
    }
    val total = report.totalMinor
    val recentTotal = report.buckets[0].amountMinor + report.buckets[1].amountMinor
    val lateTotal = report.buckets[2].amountMinor + report.buckets[3].amountMinor
    val shortCur = S.currencyShort(currency)
    var expandedBucket by remember(currency) { mutableStateOf<Int?>(null) }
    var localExpanded by remember { mutableStateOf(false) }
    val cardExpanded = expanded ?: localExpanded
    val toggleCard = onToggle ?: { localExpanded = !localExpanded }

    val bronzeGrad = if (t.isDark) {
        listOf(Color(0xFF423122), Color(0xFF523D28), Color(0xFF3C2F2D))
    } else {
        listOf(Color(0xFF573C22), Color(0xFF704D2B), Color(0xFF523B32))
    }
    CollapsibleCard(
        title = if (isPersonalBook()) P.agingTitle else S.agingTitle,
        // One currency form per screen, the short one inside a card: the figure on this card is already "5,000 ر.ي", so the
        // subtitle names the same currency the same way instead of carrying the full name beside it.
        // «لا شيء مستحق» is a claim about the whole card, and the card reads one currency at a time: it may only be printed
        // when every currency is settled. When another currency still has aged money, the card says nothing rather than
        // something false, and the sentence for that case is the owner's to choose.
        subtitle = if (total > 0L) "${report.totalCustomers} · ${S.currencyShort(currency)}" else if (anyAgedElsewhere) null else S.allSettled,
        glyph = "◷",
        glyphBg = Color(0x29FFFFFF),
        glyphColor = Color.White,
        sheetGlyphBg = if (lateTotal > 0L) t.amberTint else t.tealTint,
        sheetGlyphColor = if (lateTotal > 0L) t.amber else t.teal,
        summaryText = if (total > 0L) formatMinor(total, currency) + " " + shortCur else null,
        summaryColor = Color(0xFFF5D491),
        heroGradient = bronzeGrad,
        borderColor = Color(0x42F5D491),
        expanded = cardExpanded,
        onToggle = toggleCard,
        modifier = modifier.testTag("aging_card"),
    ) {
        Text(S.agingNote, color = t.textSecondary, fontSize = 11.sp)

        if (currencies.size > 1) {
            CurrencyDropdown(
                codes = currencies,
                selected = currency,
                onSelect = { selectedCurrency = it; expandedBucket = null },
                fieldTag = "aging_cur_field",
                itemTag = { "aging_cur_$it" },
                compact = true,
                // The short form here, on purpose: this field sits compact inside a card whose figures already read "5,000 ر.ي",
                // so the full name would be the second name for one currency on one card, and the wider label is what a small
                // screen clips (owner's rule: the short form only where the layout needs it).
                fieldLabel = { S.currencyShort(it) },
            )
        }

        Spacer(Modifier.height(10.dp))
        if (total == 0L) {
            Text(S.allSettled, color = t.textSecondary, fontSize = 12.sp)
        } else {
            val compact = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f

            // Soft-tinted 2-part merchant summary: recent vs. late
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier.weight(1f)
                        .background(rowBgs[0], RoundedCornerShape(13.dp))
                        .border(1.dp, rowBorders[0], RoundedCornerShape(13.dp))
                        .padding(horizontal = 11.dp, vertical = 9.dp)
                ) {
                    Text(S.agingRecentLabel, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    FitAmountText(formatMinor(recentTotal, currency) + " " + shortCur, t.teal, 14f, FontWeight.Bold)
                }
                val lateBg = if (lateTotal > 0L) rowBgs[3] else rowBgs[0]
                val lateBorder = if (lateTotal > 0L) rowBorders[3] else rowBorders[0]
                Column(
                    Modifier.weight(1f)
                        .background(lateBg, RoundedCornerShape(13.dp))
                        .border(1.dp, lateBorder, RoundedCornerShape(13.dp))
                        .padding(horizontal = 11.dp, vertical = 9.dp)
                ) {
                    Text(S.agingLateLabel, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    if (lateTotal > 0L) {
                        FitAmountText(formatMinor(lateTotal, currency) + " " + shortCur, t.rust, 14f, FontWeight.Bold)
                    } else {
                        Text(S.agingNoLate, color = t.teal, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // Simple 3-column table header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(S.agingColPeriod, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1.75f))
                if (!compact) {
                    Text(if (isPersonalBook()) P.agingColumn else S.agingColCustomers, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.6f))
                }
                Box(Modifier.weight(1.15f), contentAlignment = Alignment.CenterEnd) {
                    Text(S.agingColAmount, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(4.dp))

            // Distinct softly tinted bucket rows with inline progress bar per row
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                report.buckets.forEachIndexed { i, bk ->
                    val v = bk.amountMinor
                    val count = bk.customers.size
                    val pct = ((v * 100L + total / 2L) / total).toInt().coerceIn(0, 100)
                    val isOpen = expandedBucket == i && count > 0
                    val amtColor = if (v == 0L) t.textSecondary else accentTexts[i]
                    val bucketShape = RoundedCornerShape(13.dp)
                    val rowMod = if (count > 0) {
                        Modifier.fillMaxWidth()
                            .background(if (isOpen) rowOpenBgs[i] else Color.Transparent)
                            .clickable { expandedBucket = if (isOpen) null else i }
                            .padding(horizontal = 11.dp, vertical = 10.dp)
                    } else {
                        Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp)
                    }

                    Column(
                        Modifier.fillMaxWidth()
                            .background(rowBgs[i], bucketShape)
                            .border(1.dp, rowBorders[i], bucketShape)
                    ) {
                        Row(rowMod, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1.75f).padding(end = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.size(8.dp).background(shades[i], CircleShape))
                                    Text(labels[i], color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    if (count > 0) {
                                        Text(if (isOpen) "▴" else "▾", color = t.textSecondary, fontSize = 10.sp)
                                    }
                                }
                                Text(
                                    if (compact) "${dayRanges[i]} · $count" else dayRanges[i],
                                    color = t.textSecondary,
                                    fontSize = 10.sp
                                )
                                Spacer(Modifier.height(5.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.weight(1f).height(6.dp).background(trackColors[i], RoundedCornerShape(99.dp))) {
                                        if (pct > 0) {
                                            Box(
                                                Modifier.fillMaxWidth(pct / 100f)
                                                    .fillMaxHeight()
                                                    .background(shades[i], RoundedCornerShape(99.dp))
                                            )
                                        }
                                    }
                                    Text("$pct%", color = accentTexts[i], fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!compact) {
                                Text(
                                    if (count > 0) count.toString() else "—",
                                    color = if (count > 0) t.text else t.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(0.6f)
                                )
                            }
                            Box(Modifier.weight(1.15f), contentAlignment = Alignment.CenterEnd) {
                                FitAmountText(formatMinor(v, currency), amtColor, 12f, FontWeight.Bold, Modifier.testTag("aging_$i"))
                            }
                        }

                        if (isOpen) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(rowBorders[i]))
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                bk.customers.forEach { c ->
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .background(t.surface, RoundedCornerShape(10.dp))
                                            .border(1.dp, rowBorders[i], RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(c.name, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            ageBadgeText(c.maxDays)?.let { Text(it, color = t.textSecondary, fontSize = 10.sp) }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        FitAmountText(formatMinor(c.amountMinor, currency), accentTexts[i], 12f, FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // The money whose date cannot be read, in neutral colours: it is neither young nor late, and before this it was counted as a debt
            // entered today. Its amount is inside the total above, so the row and the total agree.
            if (report.unknown.amountMinor > 0L) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(t.surface, RoundedCornerShape(13.dp))
                        .border(1.dp, t.border, RoundedCornerShape(13.dp))
                        .padding(horizontal = 11.dp, vertical = 10.dp)
                        .testTag("aging_unknown"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).background(t.textSecondary, CircleShape))
                        Text(S.agingUnknownDate, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(S.agingUnknownDateNote, color = t.textSecondary, fontSize = 10.sp)
                    Text(
                        formatMoney(report.unknown.amountMinor, currency),
                        color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("aging_unknown_amount"),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.border))

            // Summary footer row
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(S.agingTotal, color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.75f))
                if (!compact) {
                    Text(report.totalCustomers.toString(), color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.6f))
                }
                Box(Modifier.weight(1.15f), contentAlignment = Alignment.CenterEnd) {
                    FitAmountText(formatMinor(total, currency), t.teal, 13f, FontWeight.Bold)
                }
            }
            Text(if (isPersonalBook()) P.agingHint else S.agingHint, color = t.textSecondary, fontSize = 10.sp)
        }
    }
}

@Composable
fun StatTile(label: String, value: String, accent: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Column(modifier.background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(label, color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** Seven days, two bars per day: money received (teal) and new debt given (navy), one currency. */
@Composable
fun WeekChart(snap: Snapshot, currency: String, today: java.time.LocalDate, showCurrency: Boolean) {
    val t = LocalTokens.current
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val got = days.map { snap.flow("PAYMENT", Side.RECEIVABLE, currency, it.toString(), it.toString()) }
    val gave = days.map { snap.flow("DEBT", Side.RECEIVABLE, currency, it.toString(), it.toString()) }
    val max = (got + gave).max()
    Card(Modifier.testTag("week_chart")) {
        Column {
            Text(S.weekTitle + if (showCurrency) " · " + S.currencyName(currency) else "", color = t.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Legend(S.weekCollected, t.teal); Legend(S.weekNewDebt, t.blue)
            }
            Spacer(Modifier.height(8.dp))
            if (max == 0L) Text(S.weekEmpty, color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
            else Row(
                Modifier.fillMaxWidth().height(64.dp).drawBehind {
                    drawLine(t.border, androidx.compose.ui.geometry.Offset(0f, size.height - 14.dp.toPx()), androidx.compose.ui.geometry.Offset(size.width, size.height - 14.dp.toPx()), 1.dp.toPx())
                },
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom,
            ) {
                days.forEachIndexed { i, d ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.fillMaxHeight()) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                            Bar(got[i], max, t.teal); Bar(gave[i], max, t.blue)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(S.dayLetters[d.dayOfWeek.value - 1].toString(), color = t.textSecondary, fontSize = 9.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(5.dp))
        Text(text, color = LocalTokens.current.textSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun Bar(v: Long, max: Long, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.width(7.dp).fillMaxHeight(if (v <= 0) 0.03f else (v.toFloat() / max).coerceIn(0.08f, 1f)).background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
}

@Composable
fun BackupStatus(lastAt: Long, onBackup: () -> Unit) {
    val t = LocalTokens.current
    val days = if (lastAt == 0L) -1L else (System.currentTimeMillis() - lastAt) / 86_400_000L
    val bad = lastAt == 0L || days >= 7 // 7 days is my assumption, not an owner decision
    val text = when {
        lastAt == 0L -> S.backupNever
        else -> S.backupOk + ": " + isolate(app.qayyid.export.StatementCsv.dateText(java.time.Instant.ofEpochMilli(lastAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString())) + if (bad) " · " + S.backupStale else ""
    }
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().background(if (bad) t.amberTint else t.surface, shape)
            .border(1.dp, if (bad) t.amber.copy(alpha = 0.55f) else t.border, shape).clickable(onClick = onBackup).padding(14.dp).testTag("home_backup"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(34.dp).background(if (bad) t.surface.copy(alpha = 0.7f) else t.lavTint, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
            NavGlyph("backup", if (bad) t.amber else t.navy, false)
        }
        Text(text, color = if (bad) t.amber else t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(S.backupAction + " ‹", color = t.navy, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * The date line of a ledger row: the entry date, and beside it the debt's due date when the merchant set one.
 *
 * Nothing at all when it is empty, so a debt without a due date reads exactly as it does today (owner's call on the display,
 * 13 Dec 2026). The due date is quiet text on the same line, not a badge and not a second row.
 */
internal fun entryDateLine(e: LedgerEntryEntity): String = buildString {
    append(isolate(app.qayyid.export.StatementCsv.dateText(e.entryDate)))
    val due = e.dueDate?.takeIf { it.isNotBlank() }
    if (due != null) {
        append("  ·  ")
        append(S.dueDateLabel)
        append(" ")
        append(isolate(app.qayyid.export.StatementCsv.dateText(due)))
    }
}

@Composable
fun EntryRow(snap: Snapshot, e: LedgerEntryEntity, showParty: Boolean, onClick: () -> Unit) {
    val t = LocalTokens.current
    val cancelled = e.id in snap.reversedIds
    val customer = e.side == "RECEIVABLE"
    val word = when (e.type) { "DEBT" -> S.debtWord(customer); "PAYMENT" -> S.paymentWord(customer); else -> S.reversal }
    val color = when {
        cancelled -> t.textSecondary
        e.type == "REVERSAL" -> t.amber
        e.type == "PAYMENT" -> if (customer) t.teal else t.rust
        else -> if (customer) t.teal else t.rust
    }
    val (glyph, tint) = when {
        e.type == "REVERSAL" -> "↺" to t.amberTint
        e.type == "PAYMENT" -> (if (customer) "↓" else "↑") to (if (customer) t.tealTint else t.rustTint)
        else -> "＋" to (if (customer) t.tealTint else t.rustTint)
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp).testTag("entry_${e.reference}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconBadge(glyph, tint, color, 30)
        Column(Modifier.weight(1f)) {
            val who = if (showParty) snap.party(e.partyId)?.name ?: "" else ""
            Text(if (who.isNotEmpty()) "$word · $who" else word, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(buildString { append(entryDateLine(e)); if (cancelled) append("  ·  ${S.cancelled}") }, color = t.textSecondary, fontSize = 11.sp)
        }
        Text(
            // Direction is the row's own word (دين عنده / دفع لي); the figure beside it is the amount, never a sign.
            formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(e.effectMinor), e.currency),
            color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            textDecoration = if (cancelled) TextDecoration.LineThrough else null,
        )
    }
}

@Composable
fun PartyListScreen(snap: Snapshot, side: Side, onAdd: (Side) -> Unit, onParty: (String, Side) -> Unit, personal: Boolean = false,
    /** Brings an archived party back to the lists. Only the archived view offers it. */
    onRestore: (String) -> Unit = {},
    /** Told whether the search field has focus, so the floating "new transaction" button can step aside while the keyboard is up. */
    onSearchFocus: (Boolean) -> Unit = {}) {
    val t = LocalTokens.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val remindAfterDays = remember(ctx) { (ctx.applicationContext as app.qayyid.QayyidApp).prefs.remindAfterDays }
    val todayD = app.qayyid.data.LocalClock.today()
    val customers = side == Side.RECEIVABLE
    var query by remember { mutableStateOf("") }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onSearchFocus(false) } }
    var filter by remember(side) { mutableStateOf("all") } // all, debt, overdue, settled
    var sort by remember(side) { mutableStateOf("recent") } // recent, amount, name
    val all = snap.partiesOf(side)
    // The archived parties have a view of their own: they are out of every total, count and card on the other screens, so
    // without this list there is no way to see one again or to bring it back.
    val archived = remember(snap, side) { snap.archivedParties(side) }
    // The amount the list sorts by, and it never compares one currency's minor units with another's: YER 900.00 is 90,000 minor
    // units and KWD 50.000 is 50,000, so the riyal figure outranked the dinar one although it is the smaller sum.
    //
    // Rates are session-only by the owner's design, so in the state the person is normally in there is no rate and no figure in one
    // currency to rank by. Two honest cases, and no invented rate in either: with the one-currency view on, the rank is the party's
    // whole balance converted into that currency; with it off, the list is grouped by currency in the app's own order and ordered
    // by size inside each group. The rank is (group, amount), and an unknown sorts last.
    val rankBase = OneCurrencyView.base
    val groupOrder = remember(snap) { snap.orderedCurrencies() }
    val partyMeta = remember(snap, side, todayD, rankBase, groupOrder) {
        all.associate { p ->
            val bals = snap.balances(p.id, side)
            val rank: Pair<Int, Long>? = if (rankBase != null) {
                val converted = bals.map { (c, v) -> inBase(v, c, rankBase) }
                if (converted.any { it == null }) null else 0 to converted.sumOf { it ?: 0L }
            } else {
                val first = bals.indexOfFirst { it.second != 0L }
                if (first < 0) null else {
                    val gi = groupOrder.indexOf(bals[first].first)
                    (if (gi < 0) Int.MAX_VALUE else gi) to kotlin.math.abs(bals[first].second)
                }
            }
            // "Has a debt" is one rule for the count on Home and the rows here: at least one open bill in some currency. A customer
            // holding 600 of credit against a 500 bill has a negative net but still owes 500, and the collection list is built from
            // the same open debts; using the net here dropped him from the list while Home counted him.
            val hasDebt = snap.currencies.any { c -> snap.openDebts(p.id, side, c).sumOf { it.second } > 0L }
            val isSettled = bals.all { it.second == 0L }
            val oldestOpenDays = snap.currencies.mapNotNull { c ->
                val open = snap.openDebts(p.id, side, c)
                open.firstOrNull()?.first?.let { iso ->
                    val d = try { java.time.LocalDate.parse(iso) } catch (_: Exception) { todayD }
                    java.time.temporal.ChronoUnit.DAYS.between(d, todayD).coerceAtLeast(0L)
                }
            }.maxOrNull() ?: -1L
            val latestDate = snap.entriesOf(p.id, side).maxWithOrNull(app.qayyid.database.entryOrder)?.entryDate ?: ""
            p.id to Triple(hasDebt, isSettled, Triple(oldestOpenDays, rank, latestDate))
        }
    }
    val shown = remember(all, archived, query, filter, sort, partyMeta, remindAfterDays) {
        // The archived view is its own list, never mixed into the live one: a party appears in one place only, and no
        // figure on this screen counts an archived party's rows.
        val source = if (filter == "archived") archived else all
        val qFiltered = source.filter { app.qayyid.domain.PersonSearch.matches(it.name, it.phone, query) }
        val fFiltered = qFiltered.filter { p ->
            val meta = partyMeta[p.id]
            val hasDebt = meta?.first == true
            val isSettled = meta?.second == true
            val oldestDays = meta?.third?.first ?: -1L
            when (filter) {
                "debt" -> hasDebt
                // Strictly older, the same boundary CollectionRule uses for the age rule: at exactly the merchant's number a debt is not yet
                // past it, and one day must not separate the badge's verdict from the reminder's on the same debt.
                "overdue" -> hasDebt && oldestDays > remindAfterDays
                "settled" -> isSettled
                // The archived view already is the filter.
                "archived" -> true
                else -> true
            }
        }
        when (sort) {
            // Group first, then size inside the group: never a comparison across currencies, and never a sort that quietly
            // orders nothing when no rate has been typed.
            "amount" -> fFiltered.sortedWith(
                compareBy<app.qayyid.database.PartyEntity> { partyMeta[it.id]?.third?.second?.first ?: Int.MAX_VALUE }
                    .thenByDescending { partyMeta[it.id]?.third?.second?.second ?: 0L }
                    .thenBy { it.name },
            )
            "name" -> fFiltered.sortedBy { it.name }
            else -> fFiltered.sortedWith(compareByDescending<app.qayyid.database.PartyEntity> { partyMeta[it.id]?.third?.third ?: "" }.thenBy { it.name })
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(if (personal) (if (customers) P.debtors else P.creditors) else if (customers) S.customers else S.suppliers, null)
        if (all.isEmpty() && archived.isEmpty()) {
            // The one-currency control is a mode indicator, not a data row: it stays on an empty list, above the empty-state message, because a
            // person who turned the view on has to see that it is on, and be able to turn it off, before there is anything to count.
            if (snap.activeCurrencies().isNotEmpty()) {
                OneCurrencyChip(snap.activeCurrencies(), if (customers) "one_currency_debtors" else "one_currency_creditors")
            }
            EmptyState(if (personal) (if (customers) P.emptyDebtors else P.emptyCreditors) else if (customers) S.emptyCustomers else S.emptySuppliers, if (personal) P.newPerson else if (customers) S.newCustomer else S.newSupplier, "add_party") { onAdd(side) }
            return@Column
        }
        OutlinedTextField(query, { query = it }, placeholder = { Text(S.search, color = t.textSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }, singleLine = true,
            leadingIcon = { SearchGlyph(t.textSecondary) }, shape = RoundedCornerShape(16.dp),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = t.navy, unfocusedBorderColor = t.border, focusedContainerColor = t.surface, unfocusedContainerColor = t.surface),
            modifier = Modifier.fillMaxWidth().padding(16.dp, 10.dp, 16.dp, 4.dp).testTag("search").onFocusChanged { onSearchFocus(it.isFocused) })
        // The tab's total, built from the same figures its rows carry: what the parties on this side still owe, per currency, never
        // one party's credit netted against another's debt. With the one-currency view on it is one number in the chosen currency, and
        // a currency with no rate is named beside it and left out of the sum, exactly as a row does it.
        // Over the rows the person is looking at, after the filter and the search: a total that does not match the list under it is
        // wrong on its face, and a filter that leaves one currency out must not leave it inside the number. Still open debts per
        // party, never the net, so one party's credit cannot pull down another party's debt.
        val tabTotals = tabOpenTotals(snap, shown.map { it.id }, side)
        // The total and the one-currency control that explains it are items at the top of the list, added below: above the list their height came
        // straight out of the list's own, and with the view on that left the list 12 px on API 30 and 0 px on API 36.
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val filters = listOf(
                "all" to S.filterAll,
                "debt" to (if (customers) S.filterHasDebtCust else S.filterHasDebtSup),
                "overdue" to S.filterOverdue,
                "settled" to S.filterSettled,
            ) + if (archived.isNotEmpty()) listOf("archived" to S.filterArchived) else emptyList()
            items(filters) { (id, label) ->
                val sel = filter == id
                FilterChip(
                    selected = sel,
                    onClick = { filter = id },
                    label = { Text(label, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium) },
                    shape = RoundedCornerShape(10.dp),
                    colors = qChipColors(),
                    border = qChipBorder(sel),
                    // Each party list keeps its own status filter across tab switches, so a caller (a test, a saved preset) has to be
                    // able to name the chip it wants instead of assuming the list shows everything.
                    modifier = Modifier.testTag("filter_" + id),
                )
            }
        }
        LazyRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val sorts = listOf(
                "recent" to S.sortRecent,
                "amount" to S.sortHighestDebt,
                "name" to S.sortAlpha,
            )
            items(sorts) { (id, label) ->
                val sel = sort == id
                Box(
                    Modifier
                        .background(if (sel) t.lavTint else Color.Transparent, RoundedCornerShape(8.dp))
                        .border(1.dp, if (sel) t.navy else t.border, RoundedCornerShape(8.dp))
                        .clickable { sort = id }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(label, color = if (sel) t.navy else t.textSecondary, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        val bigText = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
        // The new-transaction button floats 16dp up from the bottom and is 44dp high, so it covers the last 60dp of this list.
        // The bottom padding is what keeps the last party reachable: 76dp puts it clear of the button with 16dp to spare.
        // Tagged so a test can ask this exact list to scroll to one of its own rows, instead of guessing which scrollable to move.
        // 24dp at the end: the 76 was the room the floating button needed, and the button now has a strip of its own below the list.
        LazyColumn(Modifier.weight(1f).testTag("party_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp, 4.dp, 20.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // With the one-currency view on, the control, the total and the notes that explain it are ONE compact line at the top of the list, and
            // they scroll away with the rows. Above the list they were part of the fixed chrome, which grows by a chip, a total line and two notes
            // when the view is on; on a 320x640 screen that left the list 12 px on API 30 and 0 px on API 36. As two stacked items of the list they
            // still took the whole of a 108 px viewport, so no party row reached the screen. One line is what a small screen can pay for the block:
            // the search field and the filter and sort rows stay above the list because they are controls and have to stay reachable. The rule is
            // unchanged: same numbers, same wording, same note for a currency with no rate.
            if (snap.activeCurrencies().isNotEmpty() || tabTotals.isNotEmpty()) {
                item(key = "one_currency_line") {
                    val oneBase = OneCurrencyView.base
                    Row(
                        Modifier.fillMaxWidth().testTag("tab_total"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (snap.activeCurrencies().isNotEmpty()) {
                            OneCurrencyChip(snap.activeCurrencies(), if (customers) "one_currency_debtors" else "one_currency_creditors", bare = true, compact = true)
                        }
                        if (tabTotals.isNotEmpty()) {
                            if (oneBase != null) {
                                val total = totalInBase(tabTotals, oneBase)
                                Text(S.debtTabTotal + " " + formatMoney(app.qayyid.export.Unsigned.magnitude(total.sumMinor), oneBase), color = t.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                // Both notes keep their wording and their order, joined on the one line. The line is the last thing on the row, so a
                                // screen too narrow for both cuts the end of the second note and never the estimate marker that starts the first.
                                // The exclusions come from the same helper as every other converted card, so a currency left out for being too
                                // large is named here too - this line used to show only the no-rate note and drop the rest silently.
                                notesText(estimateNotes(oneBase, null), cardExclusionNotes(total.exclusions))?.let {
                                    Text(it.replace("\n", " · "), color = t.textSecondary, fontSize = 10.sp, maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(S.debtTabTotal, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    tabTotals.forEach { (c, v) -> Text(formatMoney(v, c), color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                                }
                            }
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                item {
                    Card {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(S.noMatchingParties, color = t.textSecondary, fontSize = 14.sp)
                            if (filter != "all" || query.isNotBlank()) {
                                SoftButton(S.periodShowAll, "reset_party_filter") { filter = "all"; query = "" }
                            }
                        }
                    }
                }
            }
            items(shown, key = { it.id }) { p ->
                // A row of this list carries the book's own word: the business book names a customer or a supplier, the
                // personal book names the direction of the debt, and neither can borrow the other's vocabulary.
                val personalRows = isPersonalBook()
                val accent = if (customers) t.teal else t.rust
                // An archived row is not opened like a live one: the only thing to do with it is bring it back, so the
                // chevron becomes that action and the row itself stops navigating.
                @Composable fun rowTrailing(p: app.qayyid.database.PartyEntity, size: androidx.compose.ui.unit.TextUnit) {
                    if (filter == "archived") Box(
                        Modifier.clickable { onRestore(p.id) }.padding(horizontal = 8.dp, vertical = 6.dp).testTag("restore_" + p.name),
                    ) { Text(S.partyRestore, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    else Text("‹", color = t.textSecondary, fontSize = size, fontWeight = FontWeight.Bold)
                }
                fun rowOpen(p: app.qayyid.database.PartyEntity): Modifier =
                    if (filter == "archived") Modifier else Modifier.clickable { onParty(p.id, side) }
                @Composable fun nameBlock(m: Modifier) = Column(m, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // Two lines always: beside the amounts column a short name was cut to «أخي م...», and the name is what the
                    // person reads first. The row grows a line only when the name needs it.
                    Text(p.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    p.phone?.let { Text(isolate(it), color = t.textSecondary, fontSize = 12.sp) }
                }
                // One plain amount per currency, never summed: green = owed to the merchant, terracotta = the merchant owes.
                // The amounts take what they want and the name took the leftover, which left «علي محمد» reading «علي مح...» over two
                // lines. The column now has a ceiling, and the amount shrinks a step or two to stay whole inside it instead of
                // squeezing the name to nothing. The name is what the person looks for in this list.
                @Composable fun amounts() = Column(if (bigText) Modifier.fillMaxWidth() else Modifier.widthIn(max = 108.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // A balance is a difference, and a difference of zero is not an empty account: when a debt is still
                    // open and a credit covers it, the row shows the debt and names the credit under it instead of saying
                    // «مسدّد», which is only true when nothing is open and nothing is left over.
                    val figs = snap.balances(p.id, side).map { (c, net) ->
                        val open = snap.openDebts(p.id, side, c).sumOf { it.second }
                        val credit = snap.wallet(p.id, side, c).total
                        if (open > 0L && credit > 0L) Triple(c, open, credit) else Triple(c, net, 0L)
                    }.filter { it.second != 0L || it.third != 0L }
                    val bal = figs.map { it.first to it.second }
                    val oneBase = OneCurrencyView.base
                    if (oneBase != null) {
                        // One-currency view (session only): the party's currencies added up in the chosen one. A currency with no rate is
                        // named under the amount and left out of the sum, never counted as zero.
                        val (sum, missing) = totalInBase(bal, oneBase)
                        if (bal.isEmpty()) Text(S.settled, color = t.textSecondary, fontSize = 13.sp)
                        else {
                            // Built from the word that is there: a cancelling zero carries none, and the row must not keep the space where
                            // the word would have been. The colour and the weight are untouched - what a settled row should look like is the
                            // owner's call, not this line's.
                            val shown = rowWithWord(balanceWords(side, sum, personalRows), formatMoney(app.qayyid.export.Unsigned.magnitude(sum), oneBase))
                            FitAmountText(shown, accent, 17f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                        }
                        if (missing.isNotEmpty()) Text(
                            S.noRateShort,
                            color = t.textSecondary, fontSize = 11.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        val heldFigs = figs.filter { it.third != 0L }
                        if (heldFigs.isNotEmpty()) {
                            val (heldSum, _) = totalInBase(heldFigs.map { it.first to it.third }, oneBase)
                            Text(S.walletBalance + " " + formatMoney(app.qayyid.export.Unsigned.magnitude(heldSum), oneBase), color = t.textSecondary, fontSize = 12.sp)
                        }
                    } else {
                    if (bal.isEmpty()) Text(S.settled, color = t.textSecondary, fontSize = 13.sp)
                    // At very large text the whole line is the amount's: it shrinks to fit instead of being cut (a 14-digit amount lost its decimals).
                    // A balance in the party's favour is a credit and the row says the word; the figure never carries a sign.
                    bal.forEach { (c, v) ->
                        val shown = balanceWords(side, v, personalRows) + " " + formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(v), c)
                        FitAmountText(shown, accent, 17f, FontWeight.ExtraBold, Modifier.fillMaxWidth())
                    }
                    figs.filter { it.third != 0L }.forEach { (c, _, credit) ->
                        Text(S.walletBalance + " " + formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(credit), c), color = t.textSecondary, fontSize = 12.sp)
                    }
                    }
                }
                if (bigText) {
                    // Very large system text: name and amounts do not fit side by side (the name was squeezed to nothing), so the amounts go under the name.
                    Column(Modifier.fillMaxWidth().softCard(t, 20).then(rowOpen(p)).padding(horizontal = 16.dp, vertical = 12.dp).testTag("party_${p.name}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(p.name.take(1), if (customers) t.tealTint else t.lavTint, if (customers) t.teal else t.lav, 44)
                            nameBlock(Modifier.weight(1f))
                            rowTrailing(p, 20.sp)
                        }
                        amounts()
                    }
                } else Row(
                    Modifier.fillMaxWidth().softCard(t, 20).then(rowOpen(p))
                        .padding(horizontal = 16.dp, vertical = 12.dp).testTag("party_${p.name}"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(p.name.take(1), if (customers) t.tealTint else t.lavTint, if (customers) t.teal else t.lav, 44)
                    nameBlock(Modifier.weight(1f))
                    amounts()
                    rowTrailing(p, 18.sp)
                }
            }
            // Very large system text: a fixed button would leave the list almost no room, so the button scrolls with the list instead.
            if (bigText) item { Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 72.dp)) { BigButton(if (personal) P.newPerson else if (customers) S.newCustomer else S.newSupplier, "add_party", Modifier.fillMaxWidth()) { onAdd(side) } } }
        }
        if (!bigText) Box(Modifier.fillMaxWidth().padding(20.dp, 4.dp, 20.dp, 12.dp)) { // 12dp: the new-transaction button has its own strip below now
            BigButton(if (personal) P.newPerson else if (customers) S.newCustomer else S.newSupplier, "add_party", Modifier.fillMaxWidth()) { onAdd(side) }
        }
    }
}

/** Small rounded label: balance chips, status chips. Colour pairs are the AA pairs of the palette (text on its own tint). */
@Composable
private fun Pill(text: String, fg: Color, bg: Color, outlined: Boolean = false) {
    val t = LocalTokens.current
    val shape = RoundedCornerShape(50)
    Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.background(bg, shape).then(if (outlined) Modifier.border(1.dp, t.textSecondary, shape) else Modifier).padding(horizontal = 10.dp, vertical = 3.dp))
}

// ---------- party ----------

@Composable
fun AddPartyScreen(side: Side, prefillPhone: String? = null, prefillName: String? = null, onSave: (String, String?, Boolean, Boolean, onFail: () -> Unit) -> Unit, onBack: () -> Unit) {
    val t = LocalTokens.current
    val personal = isPersonalBook()
    val customers = side == Side.RECEIVABLE
    var name by remember(prefillName) { mutableStateOf(prefillName ?: "") }
    var phone by remember(prefillPhone) { mutableStateOf(prefillPhone ?: "") }
    // The role is a visible choice inside the form, not a question asked before it and not a one-way switch: both roles are shown
    // and either can be picked, pre-set from the side the form opened on. The switch beside it adds the other role as well, which
    // is how a person ends up as both. The book still refuses a party with no role at all (LedgerRepository.addParty).
    var isCustomer by remember(side) { mutableStateOf(side == Side.RECEIVABLE) }
    var both by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // A name or a phone number typed here is the only thing this screen holds; a prefilled phone that was not touched does not count.
    val partyDirty = name.isNotBlank() || phone != (prefillPhone ?: "")
    val leaveParty = rememberLeaveGuard(partyDirty)
    androidx.activity.compose.BackHandler(enabled = partyDirty) { leaveParty(onBack) }
    GuardedExit(guard = { proceed -> if (partyDirty) leaveParty(proceed) else proceed() }) {
        Column(Modifier.fillMaxSize().background(t.bg)) {
            TopBar(if (personal) P.newPersonTitle else if (customers) S.newCustomer.removePrefix("+ ") else S.newSupplier.removePrefix("+ "), { leaveParty(onBack) })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(name, { name = it; err = false }, label = { Text(S.name) }, isError = err,
                    supportingText = { if (err) Text(S.required) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_name"))
                OutlinedTextField(phone, { phone = it }, label = { Text(S.phone) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_phone"))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // A personal book asks the question it can answer: which side the debt is on, in the owner's own two words
                    // («دين لك» / «دين عليك», his words of 15 Dec 2026), the same pair the debts tab and the person picker already use. The
                    // stored role is unchanged - the first chip is still the receivable side and the second the payable one, which
                    // is why their tags still name the roles - so nothing the book holds changes meaning: only what is shown and
                    // chosen (Hameed, 14 Dec 2026: the personal form still offered عميل and مورد).
                    val roleChoices = if (personal) listOf(true to S.debtForMeTab, false to S.debtOnMeTab)
                    else listOf(true to S.customerRole, false to S.supplierRole)
                    roleChoices.forEach { (customerRole, label) ->
                        FilterChip(
                            selected = isCustomer == customerRole,
                            onClick = { isCustomer = customerRole },
                            label = { Text(label, fontSize = 13.sp, fontWeight = if (isCustomer == customerRole) FontWeight.Bold else FontWeight.Medium) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag(if (customerRole) "party_role_customer" else "party_role_supplier"),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (personal) (if (isCustomer) P.alsoCreditor else P.alsoDebtor) else if (isCustomer) S.alsoSupplier else S.alsoCustomer, color = t.text, fontSize = 16.sp)
                    Switch(both, { both = it }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = t.teal, checkedThumbColor = t.onTeal, uncheckedTrackColor = t.border, uncheckedThumbColor = t.textSecondary, uncheckedBorderColor = t.textSecondary),
                        modifier = Modifier.semantics { contentDescription = if (personal) (if (isCustomer) P.alsoCreditor else P.alsoDebtor) else if (isCustomer) S.alsoSupplier else S.alsoCustomer })
                }
            }
            Box(Modifier.padding(16.dp)) {
                BigButton(S.save, "save", enabled = !busy) {
                    if (name.isBlank()) err = true else {
                        busy = true
                        onSave(name, phone.ifBlank { null }, isCustomer || both, !isCustomer || both) { busy = false }
                    }
                }
            }
    }
    }
}

/**
 * The greeting the share prepares for a profile, from the profile's side.
 *
 * The side is the route's, so a profile opened from the wrong side sent the wrong greeting as well as the wrong statement: the
 * outgoing message called a supplier a customer. Kept as its own function so the rule is one line a case can read.
 */
fun shareCaptionFor(name: String, side: Side): String =
    if (side == Side.RECEIVABLE) S.customerShareText(name) else S.supplierShareText(name)

@Composable
fun PartyProfileScreen(snap: Snapshot, partyId: String, side: Side, onDebt: () -> Unit, onPayment: () -> Unit, onEntry: (String) -> Unit, onBack: () -> Unit, onWalletDeposit: (currency: String, amountMinor: Long) -> Unit = { _, _ -> }) {
    val t = LocalTokens.current
    val p = snap.party(partyId)
    val customers = side == Side.RECEIVABLE
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(p?.name ?: "", onBack)
        if (p == null) return@Column
        val todayDate = app.qayyid.data.LocalClock.today()
        val todayIso = todayDate.toString()
        var pFrom by remember(partyId, side) { mutableStateOf("") }
        var pTo by remember(partyId, side) { mutableStateOf("") }
        var logFilter by remember(partyId, side) { mutableStateOf("all") }
        var openBalance by androidx.compose.runtime.saveable.rememberSaveable(partyId, side) { mutableStateOf(false) }
        var openTx by androidx.compose.runtime.saveable.rememberSaveable(partyId, side) { mutableStateOf(false) }
        var openContact by androidx.compose.runtime.saveable.rememberSaveable(partyId, side) { mutableStateOf(false) }
        var openWallet by androidx.compose.runtime.saveable.rememberSaveable(partyId, side) { mutableStateOf(false) }
        var openStatement by androidx.compose.runtime.saveable.rememberSaveable(partyId, side) { mutableStateOf(false) }
        var openLog by androidx.compose.runtime.saveable.rememberSaveable(partyId, side) { mutableStateOf(false) }
        val presets = remember(todayIso) {
            listOf(
                Triple("all", S.periodAll, "" to ""),
                Triple("this_month", S.periodThisMonth, todayDate.withDayOfMonth(1).toString() to todayIso),
                Triple("last_3m", S.periodLast3Months, todayDate.minusMonths(3).toString() to todayIso),
                Triple("this_year", S.periodThisYear, todayDate.withDayOfYear(1).toString() to todayIso),
            )
        }
        val bal = snap.balances(p.id, side)
        val accent = if (customers) t.teal else t.rust
        // The ledger screen and the statement are the same sequence read twice, so they use the same order, newest
        // first: entry date, then the moment the row was written, then the reference, then the id. Sorting by the date
        // alone left same-day rows in the order they happen to sit in the book, which a restore or a shared-box import
        // can make differ from the file the merchant sends.
        val allLog = snap.entriesOf(p.id, side).sortedWith(app.qayyid.database.entryOrder.reversed())
        val activeLogRange = presets.firstOrNull { it.first == logFilter }?.third ?: ("" to "")
        val hasLogFilter = logFilter != "all"
        val log = if (hasLogFilter) {
            allLog.filter { e -> (activeLogRange.first.isBlank() || e.entryDate >= activeLogRange.first) && (activeLogRange.second.isBlank() || e.entryDate <= activeLogRange.second) }
        } else {
            allLog
        }
        val activePresetLabel = presets.firstOrNull { it.first == logFilter }?.second ?: S.periodAll

        val ctx = androidx.compose.ui.platform.LocalContext.current
        var msg by remember(partyId, side) { mutableStateOf<String?>(null) }
        var pending by remember { mutableStateOf<app.qayyid.data.StatementFile?>(null) }
        var stmtBusy by remember { mutableStateOf(false) }
        val stmtScope = androidx.compose.runtime.rememberCoroutineScope()
        var lastSaveUri by remember { mutableStateOf<android.net.Uri?>(null) }
        fun saveToUri(uri: android.net.Uri?, f: app.qayyid.data.StatementFile?) {
            if (uri == null || f == null) return
            stmtScope.launch {
                // A retry on the same file asks the provider to truncate it; a first save does not. Whether the provider honours that is its
                // business, and nothing on screen promises it.
                val retry = uri == lastSaveUri
                val outcome = attempt {
                    withContext(Dispatchers.IO) {
                        val name = app.qayyid.data.StatementSave.pickerDisplayName(ctx, uri)
                        app.qayyid.data.StatementSave.save(
                            f.bytes,
                            retrySameFile = retry,
                            // The size the destination reports, read only after the write: null when it cannot say, which the result records
                            // as unverified rather than as a match.
                            reportedSize = { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { n -> n >= 0 } },
                            open = { mode -> ctx.contentResolver.openOutputStream(uri, mode) },
                        ) to name
                    }
                }
                onMain("statementSave") {
                    outcome.onSuccess { (r, name) ->
                        lastSaveUri = uri
                        app.qayyid.data.StatementSave.record(ctx, r)
                        msg = app.qayyid.data.StatementSave.sentenceOf(r, name)
                    }.onFailure { msg = S.statementFailed }
                }
            }
        }
        val saver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")) { uri: android.net.Uri? ->
            val f = pending; pending = null; saveToUri(uri, f)
        }
        val pdfSaver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { uri: android.net.Uri? ->
            val f = pending; pending = null; saveToUri(uri, f)
        }
        val xlsxSaver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri: android.net.Uri? ->
            val f = pending; pending = null; saveToUri(uri, f)
        }
        val txtSaver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")) { uri: android.net.Uri? ->
            val f = pending; pending = null; saveToUri(uri, f)
        }
        fun periodOutcome(cur: String?): app.qayyid.domain.StatementPeriod.Outcome {
            val dates = snap.entries.filter { it.partyId == p.id && it.side == side.name && (cur == null || it.currency == cur) }.map { it.entryDate }
            return app.qayyid.domain.StatementPeriod.resolved(pFrom, pTo, dates + todayIso, todayIso)
        }
        val chosen = pFrom.isNotBlank() || pTo.isNotBlank()
        val periodBad = chosen && periodOutcome(null) is app.qayyid.domain.StatementPeriod.Outcome.Bad
        val fromBad = periodBad && pFrom.isNotBlank() && !app.qayyid.domain.IsoDate.isValid(pFrom)
        val toBad = periodBad && pTo.isNotBlank() && !app.qayyid.domain.IsoDate.isValid(pTo)
        fun periodFor(cur: String): Pair<Boolean, app.qayyid.domain.StatementPeriod.Period?> {
            if (!chosen) return true to null
            val o = periodOutcome(cur)
            return if (o is app.qayyid.domain.StatementPeriod.Outcome.Ok) true to o.period else false to null
        }
        val curs = bal.map { it.first }
        var stmtCur by remember(p.id, side, curs) { mutableStateOf(if (curs.size > 1) "ALL" else curs.firstOrNull().orEmpty()) }
        val activeStmtCur = if (curs.size <= 1) curs.firstOrNull().orEmpty() else if (stmtCur == "ALL" || stmtCur in curs) stmtCur else "ALL"
        var stmtFmt by remember(p.id, side) { mutableStateOf("pdf") }
        val clipboard = LocalClipboardManager.current
        var pickingPeriod by remember { mutableStateOf<String?>(null) }
        var shareCur by remember { mutableStateOf<String?>(null) }
        val waNumber = p.phone?.let { app.qayyid.domain.Phone.international(it, snap.business?.country) }
        val warnedKey = "share_warned"
        val sharePrefs = (ctx.applicationContext as app.qayyid.QayyidApp).prefs.sp

        fun fmtShortLabel(fmt: String): String = when (fmt) {
            "xlsx" -> "Excel"
            "csv" -> "CSV"
            "txt" -> "نص"
            else -> "PDF"
        }

        // The statement carries the book's own words: the personal book names the debt on the party line instead of a customer
        // or a supplier. The mode is read here, at the entry point, so the export code stays a pure function of what it is given.
        val personalBook = isPersonalBook()
        fun buildStatementFileFor(cur: String, fmt: String, isAll: Boolean, per: app.qayyid.domain.StatementPeriod.Period?): app.qayyid.data.StatementFile? {
            // With the one-currency view on, every format is the two-table document: the real currencies as they are, then
            // the same rows in the display currency as an estimate. It covers every currency at once, so the ALL or single
            // choice does not apply here, and the conversion uses the rates typed in this session only: nothing is read
            // from the book and nothing is written back.
            val oneBase = OneCurrencyView.base
            if (oneBase != null) {
                val oneRates = OneCurrencyView.rates
                return when (fmt) {
                    "xlsx" -> app.qayyid.data.StatementExport.xlsxOneCurrency(snap, p.id, side, curs, oneBase, oneRates, todayIso, per, personalBook)
                    "csv" -> app.qayyid.data.StatementExport.csvOneCurrency(snap, p.id, side, curs, oneBase, oneRates, todayIso, per, personalBook)
                    "txt" -> app.qayyid.data.StatementExport.txtOneCurrency(snap, p.id, side, curs, oneBase, oneRates, todayIso, per, personalBook)
                    else -> app.qayyid.data.StatementPdf.fileOneCurrency(snap, p.id, side, curs, oneBase, oneRates, todayIso, per, personalBook)
                }
            }
            return when (fmt) {
                "xlsx" -> if (isAll) app.qayyid.data.StatementExport.xlsxCombined(snap, p.id, side, curs, todayIso, per, personalBook)
                    else app.qayyid.data.StatementExport.xlsx(snap, p.id, side, cur, todayIso, per, personalBook)
                "csv" -> if (isAll) app.qayyid.data.StatementExport.csvCombined(snap, p.id, side, curs, todayIso, per, personalBook)
                    else app.qayyid.data.StatementExport.csv(snap, p.id, side, cur, todayIso, per, personalBook)
                "txt" -> if (isAll) app.qayyid.data.StatementExport.txtCombined(snap, p.id, side, curs, todayIso, per, personalBook)
                    else app.qayyid.data.StatementExport.txt(snap, p.id, side, cur, todayIso, per, personalBook)
                else -> if (isAll) app.qayyid.data.StatementPdf.fileCombined(snap, p.id, side, curs, todayIso, per, personalBook)
                    else app.qayyid.data.StatementPdf.file(snap, p.id, side, cur, todayIso, per, personalBook)
            }
        }

        shareCur?.let { cur ->
            val first = !sharePrefs.getBoolean(warnedKey, false)
            val isAllShare = cur == "ALL" && curs.size > 1
            val fmtLabel = fmtShortLabel(stmtFmt)
            val actionTitle = S.sendSelectedWhatsapp(isAllShare, fmtLabel)
            QayyidDialog(onDismiss = { shareCur = null }, title = if (first) S.shareWarnTitle else actionTitle,
                confirmButton = {
                    TextButton(onClick = {
                        shareCur = null
                        val (okP, per) = if (isAllShare) {
                            if (!chosen) true to null else {
                                val o = periodOutcome(null)
                                if (o is app.qayyid.domain.StatementPeriod.Outcome.Ok) true to o.period else false to null
                            }
                        } else periodFor(cur)
                        if (okP) sharePrefs.edit().putBoolean(warnedKey, true).apply() else msg = if (fromBad || toBad) S.dateInvalid + " " + isolate("31/1/2026") else S.dateReversed
                        if (!stmtBusy && okP) {
                            // busy is set on the click, not inside the launch: two taps before the first write landed both
                            // passed the guard, and the statement was built and shared twice.
                            stmtBusy = true
                            val curLocal = cur; val fmtLocal = stmtFmt; val allLocal = isAllShare
                            val text = shareCaptionFor(p.name, side)
                            stmtScope.launch {
                                // The build and the cache write are told apart because the user was told them apart: a build
                                // failure used to crash this launch, so it gets its own line; a send failure keeps the line the
                                // share has always shown. The file and the intent are disk work; only starting it touches the screen.
                                val built = attempt { withContext(Dispatchers.Default) { buildStatementFileFor(curLocal, fmtLocal, allLocal, per) } }
                                val send = built.getOrNull()?.let { file ->
                                    attempt { withContext(Dispatchers.IO) { app.qayyid.data.ShareStatement.whatsappSend(ctx, file, text) } }
                                }
                                onMain("statementShare") {
                                    try {
                                        if (built.isFailure) msg = S.statementFailed
                                        else if (send == null) msg = S.statementEmpty
                                        else if (send.isFailure) msg = S.whatsappShareFailed
                                        else attempt { app.qayyid.data.ShareStatement.startSend(ctx, send.getOrThrow()) }
                                            .onFailure { e -> msg = if (e is android.content.ActivityNotFoundException) S.noWhatsappShare else S.whatsappShareFailed }
                                    } finally { stmtBusy = false }
                                }
                            }
                        }
                    }, modifier = Modifier.testTag("share_confirm")) { Text(actionTitle) }
                },
                dismissButton = { TextButton(onClick = { shareCur = null }) { Text(S.baseChangeCancel) } }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (first) Text(S.shareWarnText)
                    Text(S.shareHint(p.name, waNumber?.let { isolate("+$it") } ?: S.noPhone), modifier = Modifier.testTag("share_hint"))
                }
            }
        }
        pickingPeriod?.let { which ->
            val currentIso = if (which == "from") pFrom else pTo
            val minIso = if (which == "to" && app.qayyid.domain.IsoDate.isValid(pFrom)) pFrom else null
            PeriodDatePickerDialog(
                initialIso = currentIso,
                minIso = minIso,
                onSelect = { iso ->
                    if (which == "from") {
                        pFrom = iso
                        if (pTo.isNotBlank() && pTo < iso) pTo = ""
                    } else if (minIso == null || iso >= minIso) {
                        pTo = iso
                    }
                    pickingPeriod = null
                },
                onClear = if (currentIso.isNotBlank()) ({
                    if (which == "from") pFrom = "" else pTo = ""
                    pickingPeriod = null
                }) else null,
                onDismiss = { pickingPeriod = null },
            )
        }

        val profileTiles = buildList<SquareTileItem> {
            add(SquareTileItem("prof_balance", openBalance) { mod ->
                var info by remember { mutableStateOf(false) }
                if (info) RepaymentInfoDialog { info = false }
                // Same rule as the party list: an open debt covered by a credit is not a settled account, so the card
                // shows the debt still open and names the credit under its rows.
                val heldByC = bal.mapNotNull { (c, _) ->
                    val open = snap.openDebts(partyId, side, c).sumOf { it.second }
                    val credit = snap.wallet(partyId, side, c).total
                    if (open > 0L && credit > 0L) Triple(c, open, credit) else null
                }
                val heldCur = heldByC.associate { it.first to it.third }
                val cardBal = bal.map { (c, v) -> c to (heldByC.firstOrNull { it.first == c }?.second ?: v) }
                val cardState = balanceCardState(cardBal)
                // With one currency the card states its direction and shows that figure, as it always did. With more than one it
                // states no direction at all: there is no single one to state, and a direction read off one chosen currency was the
                // defect Fateh's review named. Then the title is the count of balances, and every row says its own direction.
                val multiCurrency = cardState.count > 1
                // The header carries the direction, so a row that agrees with it is the amount and its currency and nothing
                // else: the header already said it. The exception is a row that stands the other way, which only happens with
                // two currencies (a party can owe one and hold a credit in the other): that row says which way it stands, or a
                // credit would read as a debt under a header that says debt. Both sides work this way now, so a supplier's
                // card is the customer's card. The words are the book's: the personal book's party is neither a customer nor a
                // supplier, so its rows carry its own pair and never a supplier's.
                val headerOwed = (cardState.single?.second ?: 0L) >= 0L
                fun rowUnderHeader(c: String, v: Long): String = rowUnderHeaderText(customers, headerOwed, side, v, c, personalBook)
                fun ownRow(c: String, v: Long): String = ownDirectionRow(customers, side, v, c, personalBook)
                // The collapsed face: one currency is its figure and its code under a header that states the direction; more than
                // one is every balance, in the book's order, each with its own word and its code, so nothing stands for the rest.
                val primaryBalText = when {
                    multiCurrency -> cardState.rows.joinToString("  ·  ") { (c, v) -> ownRow(c, v) + " " + S.currencyShort(c) }
                    cardState.single != null -> cardState.single!!.let { (c, v) ->
                        listOf(rowUnderHeader(c, v), S.currencyShort(c)).filter { it.isNotEmpty() }.joinToString(" ")
                    }
                    else -> formatMinor(0, bal.firstOrNull()?.first.orEmpty())
                }
                // Nothing owed is not money: the card stays, so the merchant sees the account is settled, but it stops
                // carrying the weight and the colour of a figure he has to act on.
                val nothingOwed = cardState.nothingOwed
                CollapsibleCard(
                    // One header function for both books: the business card keeps its direction-aware pair, and the personal
                    // card says its own pair (or «الحساب مصفى» when the account is clear) instead of a customer's or a
                    // supplier's words, or a fixed phrase that named a debt whichever way the balance stood.
                    title = if (multiCurrency) S.currenciesCount(cardState.count.toLong())
                        else balanceCardHeader(customers, cardState.single?.second ?: 0L, personalBook),
                    subtitle = p.phone?.let { isolate(it) } ?: "تفاصيل الرصيد",
                    glyph = "◈",
                    glyphBg = if (nothingOwed) t.bg.copy(alpha = 0.7f) else if (customers) t.tealTint else t.rustTint,
                    glyphColor = if (nothingOwed) t.textSecondary else accent,
                    summaryText = primaryBalText,
                    summaryColor = if (nothingOwed) t.textSecondary else accent,
                    tint = if (customers) t.tealTint else t.rustTint,
                    borderColor = if (nothingOwed) t.border else accent.copy(alpha = 0.24f),
                    expanded = openBalance,
                    onToggle = { openBalance = !openBalance },
                    modifier = mod.testTag("profile_balance"),
                ) {
                    p.phone?.let { ph -> Text(isolate(ph), color = t.textSecondary, fontSize = 12.sp) }
                    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // Nothing owed is not money inside the card either: the collapsed card already drops the accent when
                        // the balance is zero, and the figure drawn here has to follow the same rule or the open card says
                        // the opposite of the closed one.
                        val figureColor = if (nothingOwed) t.textSecondary else accent
                        if (bal.isEmpty()) Text(formatMinor(0, bal.firstOrNull()?.first.orEmpty()), color = figureColor, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                        cardBal.forEach { (c, v) ->
                            // Same rule as the collapsed card: the header says the direction, so the row is the figure alone,
                            // unless the row stands the other way from the header and has to say so itself.
                            val shown = if (multiCurrency) ownRow(c, v) else rowUnderHeader(c, v)
                            AmountWithCurrency(shown, figureColor, 32f, S.currencyShort(c), figureColor, 14f, modifier = Modifier.testTag("bal_$c"))
                        }
                        // Where a credit is holding a debt open, this says where the money is, so the figure above is
                        // read as the debt that still stands and not as the whole account.
                        cardBal.forEach { (c, _) -> heldCur[c]?.let { held ->
                            Text(
                                S.walletBalance + " " + formatMinor(held, c) + " " + S.currencyShort(c),
                                color = t.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("held_$c"),
                            )
                        } }
                        // The two sides of one person meet here, one currency at a time: what is owed to him minus what he owes,
                        // with the word following the sign of that net. Hameed's «مش بيخصم» was partly this: a person with 100 for
                        // him and 30 on him showed 100 on one list and 30 on another, and the net only appeared on Home. Shown only
                        // when he really holds a balance on the other side in that currency, and the words are the Home net card's
                        // own (netRowWord), so nothing new enters the vocabulary. Never added across currencies.
                        val otherSide = if (side == Side.RECEIVABLE) Side.PAYABLE else Side.RECEIVABLE
                        bal.map { (c, v) -> Triple(c, v - snap.balance(partyId, otherSide, c), snap.balance(partyId, otherSide, c)) }
                            .filter { (_, _, other) -> other != 0L }
                            .forEach { (c, n, _) ->
                                Text(
                                    S.netLabel + " " + rowWithWord(netRowWord(n), formatMinor(app.qayyid.export.Unsigned.magnitude(n), c) + " " + S.currencyShort(c)),
                                    color = figureColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("net_$c"),
                                )
                            }
                    }
                    if (customers && curs.isNotEmpty()) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(t.border))
                        val todayR = java.time.LocalDate.now()
                        for (c in curs) {
                            if (curs.size > 1) Text(S.currencyShort(c), color = t.textSecondary, fontSize = 12.sp)
                            RepaymentProfileBlock(snap.repayment(p.id, c, todayR), c) { info = true }
                        }
                    }
                }
            })
            add(SquareTileItem("prof_tx", openTx) { mod ->
                CollapsibleCard(
                    title = "تسجيل حركة",
                    subtitle = "${S.debtWord(customers)} · ${S.paymentWord(customers)}",
                    glyph = "＋",
                    glyphBg = t.lavTint,
                    glyphColor = t.navy,
                    expanded = openTx,
                    onToggle = { openTx = !openTx },
                    modifier = mod,
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton(S.debtWord(customers), "profile_debt", Modifier.weight(1f), color = if (customers) t.navy else t.rust, onColor = if (customers) t.onNavy else t.onRust, onClick = { openTx = false; onDebt() })
                        BigButton(S.paymentWord(customers), "profile_payment", Modifier.weight(1f), color = t.blueTint, onColor = t.blue, onClick = { openTx = false; onPayment() })
                    }
                }
            })
            add(SquareTileItem("prof_contact", openContact) { mod ->
                // What he owes is his open debts per currency, the figure the collection list reminds him for; the net
                // balance is not used, so a customer with credit held is neither skipped nor asked for the wrong sum.
                val positiveBals = bal.map { (c, _) -> c to snap.openDebts(p.id, app.qayyid.domain.Side.RECEIVABLE, c).sumOf { it.second } }.filter { it.second > 0L }
                var showProfileRemind by remember { mutableStateOf(false) }
                val showContactReminder = customers && positiveBals.isNotEmpty()
                val contactReminderAmt = positiveBals.joinToString(" و ") { (c, v) ->
                    formatMinor(v, c).filter { it != '\u2066' && it != '\u2069' } + " " + S.currencyShort(c)
                }
                if (showProfileRemind && waNumber != null) {
                    ReminderConfirmDialog(reminderMessageTextFor(p.name, positiveBals), waNumber, onDismiss = { showProfileRemind = false }, onSend = {
                        showProfileRemind = false
                        val link = app.qayyid.domain.Phone.whatsappLink(waNumber, reminderMessageTextFor(p.name, positiveBals))
                        runCatching { app.qayyid.data.ShareStatement.openWhatsappLink(ctx, link) }
                            .onSuccess {
                                val prefs = (ctx.applicationContext as app.qayyid.QayyidApp).prefs
                                prefs.markWhatsappReminderCurrencies(p.id, positiveBals, todayIso)
                            }
                            .onFailure { msg = S.noWhatsapp }
                    })
                }
                CollapsibleCard(
                    title = "التواصل",
                    subtitle = p.phone?.let { isolate(it) } ?: if (showContactReminder) "${S.callWord} · ${S.whatsappWord} · تذكير" else "${S.callWord} · ${S.whatsappWord}",
                    glyph = "☎",
                    glyphBg = t.blueTint,
                    glyphColor = t.blue,
                    expanded = openContact,
                    onToggle = { openContact = !openContact },
                    modifier = mod,
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoftButton(S.callWord, "profile_call", Modifier.weight(1f)) {
                            val n = p.phone?.let { app.qayyid.domain.Phone.dialable(it) }
                            if (n == null) msg = S.noPhone else runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$n"))) }.onFailure { msg = S.noPhone }
                        }
                        SoftButton(S.whatsappWord, "profile_whatsapp", Modifier.weight(1f)) {
                            val n = p.phone?.let { app.qayyid.domain.Phone.international(it, snap.business?.country) }
                            if (n == null) msg = S.noPhone else runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$n"))) }.onFailure { msg = S.noWhatsapp }
                        }
                    }
                    if (showContactReminder) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(t.border))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(S.contactRemindLabel, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(isolate(contactReminderAmt), color = t.teal, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        BigButton(
                            S.reminderWhatsapp,
                            "profile_remind_wa_contact",
                            Modifier.fillMaxWidth(),
                            color = t.tealTint,
                            onColor = t.teal,
                        ) {
                            // The exact message is shown first, the same sheet and the same builder as the collection list.
                            if (waNumber == null) msg = S.noPhone else showProfileRemind = true
                        }
                    }
                    // The day and time the app reminds this customer, per account he owes in. Setting one re-arms the
                    // alarms, because the app runs at the set of times its accounts are set to.
                    for ((c, _) in positiveBals) ReminderScheduleRow(p.id, app.qayyid.domain.Side.RECEIVABLE, c)
                    msg?.let { Text(it, color = if (it == S.statementSaved || it == S.statementCopied) t.teal else t.rust, fontSize = 12.sp, modifier = Modifier.testTag("profile_msg")) }
                }
            })
            // The prepaid wallet: what the customer has already paid that no debt is using yet. Read from the same
            // ledger rule as everything else; a deposit is an ordinary payment marked as one.
            if (curs.isNotEmpty()) {
                add(SquareTileItem("prof_wallet", openWallet) { mod ->
                    // The deposit's currency is his to see and change. A customer can hold more than one, and this card used to
                    // write the deposit into whichever currency sorts first, with nothing on the card saying which one that was.
                    var walletPick by androidx.compose.runtime.saveable.rememberSaveable(p.id) { mutableStateOf(curs.first()) }
                    val walletCur = if (walletPick in curs) walletPick else curs.first()
                    val ws = snap.wallet(p.id, side, walletCur)
                    var amount by remember { mutableStateOf("") }
                    var walletSel by remember { mutableStateOf(androidx.compose.ui.text.TextRange(0)) }
                    fun setWalletAmount(v: String) { amount = v; walletSel = androidx.compose.ui.text.TextRange(v.length) }
                    var walletMsg by remember { mutableStateOf<String?>(null) }
                    CollapsibleCard(
                        title = S.walletBalance,
                        subtitle = S.currencyShort(walletCur),
                        glyph = "◍",
                        glyphBg = t.tealTint,
                        glyphColor = t.teal,
                        summaryText = formatMinor(ws.total, walletCur).filter { it != '\u2066' && it != '\u2069' },
                        summaryColor = if (ws.total > 0) t.teal else t.textSecondary,
                        expanded = openWallet,
                        onToggle = { openWallet = !openWallet },
                        modifier = mod,
                    ) {
                        if (curs.size > 1) {
                            // One chip per currency this party holds here. Changing it clears the amount: the same digits mean a
                            // different sum in a currency with a different exponent.
                            CurrencyDropdown(
                                codes = curs,
                                selected = walletCur,
                                onSelect = { walletPick = it; setWalletAmount(""); walletMsg = null },
                                fieldTag = "wallet_cur_field",
                                itemTag = { "wallet_cur_$it" },
                                // Short for the same reason as the aging card's: the wallet's own total line under it already
                                // names the currency in the short form, and the field shares the card with it.
                                fieldLabel = { S.currencyShort(it) },
                            )
                        }
                        Text(S.walletBalance + ": " + formatMinor(ws.total, walletCur) + " " + S.currencyShort(walletCur), fontSize = 14.sp, modifier = Modifier.testTag("wallet_total"))
                        OutlinedTextField(
                            value = androidx.compose.ui.text.input.TextFieldValue(amount, walletSel),
                            onValueChange = { v ->
                                // The same treatment as the budget field, the cashbox and the entry form: the value is what he
                                // typed, the grouping is a display, and a refusal says which cause it was.
                                val reason = amountRefusal(amount, v.text, walletCur)
                                if (reason != AmountRefusal.NONE) walletMsg = amountRefusalText(reason, walletCur)
                                else {
                                    amount = v.text
                                    walletSel = v.selection
                                    walletMsg = if (amountAboveLedgerLimit(v.text, walletCur))
                                        S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, walletCur)) else null
                                }
                            },
                            visualTransformation = GroupedAmountTransformation(walletCur),
                            singleLine = true, label = { Text(S.walletDeposit) },
                            shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("wallet_amount"),
                        )
                        walletMsg?.let { Text(it, color = t.rust, fontSize = 12.sp, modifier = Modifier.testTag("wallet_msg")) }
                        BigButton(S.walletDeposit, "wallet_deposit", Modifier.fillMaxWidth()) {
                            val amt = parseAmount(amount, walletCur)
                            when {
                                amt == null || amt <= 0 -> walletMsg = S.errAmount
                                else -> { setWalletAmount(""); onWalletDeposit(walletCur, amt) }
                            }
                        }
                    }
                })
            }
            if (curs.isNotEmpty()) {
                add(SquareTileItem("prof_statement", openStatement) { mod ->
                    val stmtSub = if (pFrom.isNotBlank() || pTo.isNotBlank()) {
                        // Day/month/year, the shape every other screen prints: the stored value stays ISO, the screen never shows it.
                        "${S.periodFrom} ${if (pFrom.isNotBlank()) isolate(app.qayyid.export.StatementCsv.dateText(pFrom)) else "البداية"} ${S.periodTo} ${if (pTo.isNotBlank()) isolate(app.qayyid.export.StatementCsv.dateText(pTo)) else "اليوم"}"
                    } else {
                        "تصدير ومشاركة الكشف"
                    }
                    CollapsibleCard(
                        title = S.statementWord,
                        subtitle = stmtSub,
                        glyph = "▤",
                        glyphBg = t.amberTint,
                        glyphColor = t.amber,
                        expanded = openStatement,
                        onToggle = { openStatement = !openStatement },
                        modifier = mod.testTag("prof_statement"),
                    ) {
                        Text(S.statementPeriodHint, color = t.textSecondary, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PeriodDateField(
                                label = S.periodFromLabel,
                                value = pFrom,
                                isError = fromBad || (periodBad && !toBad),
                                supportingText = { if (fromBad) Text(S.dateInvalid + " " + isolate("31/1/2026"), modifier = Modifier.testTag("period_from_msg")) },
                                tag = "period_from",
                                modifier = Modifier.weight(1f),
                                onOpenPicker = { pickingPeriod = "from" },
                                onClear = { pFrom = "" },
                            )
                            PeriodDateField(
                                label = S.periodToLabel,
                                value = pTo,
                                isError = toBad || (periodBad && !fromBad),
                                supportingText = {
                                    if (toBad) Text(S.dateInvalid + " " + isolate("31/1/2026"), modifier = Modifier.testTag("period_to_msg"))
                                    else if (periodBad && !fromBad) Text(S.dateReversed, modifier = Modifier.testTag("period_range_msg"))
                                },
                                tag = "period_to",
                                modifier = Modifier.weight(1f),
                                onOpenPicker = { pickingPeriod = "to" },
                                onClear = { pTo = "" },
                            )
                        }
                        val hasMultiCur = curs.size > 1
                        val isAllCur = hasMultiCur && activeStmtCur == "ALL"
                        val fmtLabel = fmtShortLabel(stmtFmt)
                        fun resolveSelectedPeriod(): Pair<Boolean, app.qayyid.domain.StatementPeriod.Period?> {
                            if (!chosen) return true to null
                            val o = if (isAllCur) periodOutcome(null) else periodOutcome(activeStmtCur)
                            return if (o is app.qayyid.domain.StatementPeriod.Outcome.Ok) true to o.period else false to null
                        }
                        @Composable
                        fun FormatChoiceCard(
                            id: String,
                            badge: String,
                            badgeBg: Color,
                            badgeFg: Color,
                            title: String,
                            sub: String,
                            modifier: Modifier,
                        ) {
                            val selected = stmtFmt == id
                            Surface(
                                shape = RoundedCornerShape(13.dp),
                                color = if (selected) t.lavTint else t.surface,
                                border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) t.navy else t.border),
                                modifier = modifier.testTag("stmt_fmt_$id").clickable { stmtFmt = id; msg = null },
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(shape = RoundedCornerShape(7.dp), color = badgeBg) {
                                            Text(
                                                badge,
                                                color = badgeFg,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                        Box(
                                            Modifier.size(18.dp)
                                                .background(if (selected) t.navy else Color.Transparent, CircleShape)
                                                .border(1.5.dp, if (selected) t.navy else t.border, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected) Text("✓", color = t.onNavy, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Column {
                                        Text(title, color = t.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Text(sub, color = t.textSecondary, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (hasMultiCur) {
                                Text(S.statementCurrencyLabel, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                // One control everywhere: the same dropdown the entry form uses. «كل العملات» is a choice in it,
                                // not a currency, so it keeps its own words in the field and in the list.
                                CurrencyDropdown(
                                    codes = listOf("ALL") + curs,
                                    selected = activeStmtCur,
                                    onSelect = { stmtCur = it; msg = null },
                                    fieldTag = "stmt_cur_field",
                                    itemTag = { "stmt_cur_$it" },
                                    fieldLabel = { if (it == "ALL") S.statementAllCurrencies else S.currencyShort(it) },
                                    itemLabel = { if (it == "ALL") S.statementAllCurrencies else S.currencyName(it) },
                                    fillWidth = true,
                                )
                            }
                            Text(
                                if (isAllCur) S.statementChooseCombinedFormat else S.statementChooseFormat,
                                color = t.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FormatChoiceCard("pdf", "PDF", t.rustTint, t.rust, "ملف PDF", "للطباعة والمشاركة", Modifier.weight(1f))
                                FormatChoiceCard("xlsx", "XLSX", t.tealTint, t.teal, "ملف Excel", "جدول منسّق", Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FormatChoiceCard("csv", "CSV", t.blueTint, t.blue, "جدول CSV", "بيانات جدولية", Modifier.weight(1f))
                                FormatChoiceCard("txt", "TXT", t.lavTint, t.navy, "ملف نصي", "نص مباشر", Modifier.weight(1f))
                            }
                            Box(Modifier.fillMaxWidth().height(1.dp).background(t.border))
                            BigButton(
                                S.sendSelectedWhatsapp(isAllCur, fmtLabel),
                                "profile_share_wa_" + activeStmtCur,
                                Modifier.fillMaxWidth(),
                                color = t.teal,
                                onColor = t.onTeal,
                            ) { if (waNumber == null) msg = S.noPhone else shareCur = activeStmtCur }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SoftButton(S.downloadSelectedFormat(fmtLabel), "profile_download_" + activeStmtCur, Modifier.weight(1f)) {
                                    val (okP, per) = resolveSelectedPeriod()
                                    if (!okP) {
                                        msg = if (fromBad || toBad) S.dateInvalid + " " + isolate("31/1/2026") else S.dateReversed
                                    } else if (!stmtBusy) {
                                        stmtBusy = true
                                        val curLocal = activeStmtCur; val fmtLocal = stmtFmt; val allLocal = isAllCur
                                        stmtScope.launch {
                                            val outcome = attempt { withContext(Dispatchers.Default) { buildStatementFileFor(curLocal, fmtLocal, allLocal, per) } }
                                            onMain("statementDownload") {
                                                try {
                                                    val f = outcome.getOrNull()
                                                    if (outcome.isFailure) msg = S.statementFailed
                                                    else if (f != null) {
                                                        pending = f
                                                        // A launcher can throw; it must stay a message, never a crash out of the launch.
                                                        attempt {
                                                            when (fmtLocal) {
                                                                "xlsx" -> xlsxSaver.launch(f.fileName)
                                                                "csv" -> saver.launch(f.fileName)
                                                                "txt" -> txtSaver.launch(f.fileName)
                                                                else -> pdfSaver.launch(f.fileName)
                                                            }
                                                        }.onFailure { msg = S.statementFailed }
                                                    } else msg = S.statementEmpty // nothing to build for this currency: say so instead of doing nothing
                                                } finally { stmtBusy = false }
                                            }
                                        }
                                    }
                                }
                                SoftButton(S.copyStatementText, "profile_copy_" + activeStmtCur, Modifier.weight(1f)) {
                                    val (okP, per) = resolveSelectedPeriod()
                                    if (!okP) {
                                        msg = if (fromBad || toBad) S.dateInvalid + " " + isolate("31/1/2026") else S.dateReversed
                                    } else if (!stmtBusy) {
                                        stmtBusy = true
                                        val curLocal = activeStmtCur; val allLocal = isAllCur
                                        stmtScope.launch {
                                            val outcome = attempt { withContext(Dispatchers.Default) { buildStatementFileFor(curLocal, "txt", allLocal, per) } }
                                            onMain("statementCopy") {
                                                try {
                                                    val f = outcome.getOrNull()
                                                    if (outcome.isFailure) msg = S.statementFailed
                                                    else if (f != null) {
                                                        clipboard.setText(AnnotatedString(String(f.bytes, Charsets.UTF_8)))
                                                        msg = S.statementCopied
                                                    } else msg = S.statementEmpty // nothing copied, so never say it was
                                                } finally { stmtBusy = false }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        msg?.let { Text(it, color = if (it == S.statementSaved || it == S.statementCopied) t.teal else t.rust, fontSize = 12.sp, modifier = Modifier.testTag("profile_msg")) }
                    }
                })
            }
            add(SquareTileItem("prof_log", openLog) { mod ->
                CollapsibleCard(
                    title = S.log,
                    subtitle = if (hasLogFilter) "الفلتر: $activePresetLabel" else "جميع الحركات المسجلة",
                    glyph = "≡",
                    glyphBg = t.tealTint,
                    glyphColor = t.teal,
                    summaryText = if (hasLogFilter) "${log.size} / ${allLog.size}" else allLog.size.toString(),
                    summaryColor = t.textSecondary,
                    expanded = openLog,
                    onToggle = { openLog = !openLog },
                    // The tile carries its key as a tag, the way the statement tile does: the log is where a payment is allocated
                    // from, and a test that has to reach it cannot address a tile with no handle (run 49315957202 waited 30 s for
                    // prof_log on the 2.0 profile screen while the tile was on screen at Rect(16,393,304,600)).
                    modifier = mod.testTag("prof_log"),
                ) {
                    if (allLog.isNotEmpty()) {
                        LazyRow(
                            Modifier.fillMaxWidth()
                                .background(t.bg, RoundedCornerShape(13.dp))
                                .border(1.dp, t.border, RoundedCornerShape(13.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(presets) { (id, label, _) ->
                                val active = logFilter == id
                                Box(
                                    Modifier
                                        .background(if (active) t.surface else Color.Transparent, RoundedCornerShape(9.dp))
                                        .border(if (active) 1.dp else 0.dp, if (active) t.border else Color.Transparent, RoundedCornerShape(9.dp))
                                        .clickable { logFilter = id }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                        .testTag("period_preset_$id")
                                ) {
                                    Text(
                                        label,
                                        color = if (active) t.navy else t.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (hasLogFilter) {
                        Row(
                            Modifier.fillMaxWidth()
                                .background(t.lavTint, RoundedCornerShape(11.dp))
                                .border(1.dp, t.lav.copy(alpha = 0.22f), RoundedCornerShape(11.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${S.periodActivePrefix} ${S.periodFrom} ${isolate(activeLogRange.first)} ${S.periodTo} ${isolate(activeLogRange.second)}",
                                color = t.text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                S.periodShowAll,
                                color = t.navy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { logFilter = "all" }.testTag("period_clear_filter")
                            )
                        }
                    }
                    if (log.isEmpty() && allLog.isNotEmpty() && hasLogFilter) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(S.periodEmptyLog, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            SoftButton(S.periodShowAll, "period_empty_reset") { logFilter = "all" }
                        }
                    } else if (log.isEmpty()) {
                        Text("لا توجد حركات مسجلة", color = t.textSecondary, fontSize = 13.sp)
                    } else {
                        var lastMonth = ""
                        log.forEach { e ->
                            val month = e.entryDate.take(7)
                            if (month != lastMonth) {
                                lastMonth = month
                                Text(isolate(month), color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                            }
                            TimelineRow(snap, e) { openLog = false; onEntry(e.id) }
                        }
                    }
                }
            })
        }

        LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            squareTileGrid(profileTiles)
        }
    }
}

/** One entry on a profile: wording, date, an outlined tag for a cancelled entry, signed amount (struck through when cancelled). The row keeps the entry_<reference> tag. */
@Composable
private fun TimelineRow(snap: Snapshot, e: LedgerEntryEntity, onClick: () -> Unit) {
    val t = LocalTokens.current
    val cancelled = e.id in snap.reversedIds
    val customer = e.side == "RECEIVABLE"
    // The book's own words: the personal book's party is neither a customer nor a supplier, so its log names the direction
    // in its own pair («عليه دين» / «له دين») and calls a payment what the receipt calls it, «دفعة».
    val personal = isPersonalBook()
    val word = when (e.type) {
        "DEBT" -> if (personal) (if (customer) app.qayyid.P.partyDebtor else app.qayyid.P.partyCreditor) else S.debtWord(customer)
        "PAYMENT" -> if (personal) app.qayyid.export.Unsigned.PAYMENT_COLUMN else S.paymentWord(customer)
        else -> S.reversal
    }
    val color = when { cancelled -> t.textSecondary; e.type == "REVERSAL" -> t.amber; else -> if (customer) t.teal else t.rust }
    Row(
        Modifier.fillMaxWidth().softCard(t, 16).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp).testTag("entry_${e.reference}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(word, color = if (cancelled) t.textSecondary else t.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (cancelled) Pill(S.cancelled, t.textSecondary, Color.Transparent, outlined = true)
            }
            Text(entryDateLine(e), color = t.textSecondary, fontSize = 12.sp)
        }
        Text(
            // Direction is the row's own word (دين عنده / دفع لي); the figure beside it is the amount, never a sign.
            formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(e.effectMinor), e.currency),
            color = color, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
            textDecoration = if (cancelled) TextDecoration.LineThrough else null,
        )
    }
}

// ---------- add debt / payment ----------

/** True when the add-entry form holds something typed that Back would lose: an amount or a note. */
fun entryFormHasUnsavedContent(amountText: String, note: String): Boolean = amountText.isNotBlank() || note.isNotBlank()

/** True when the form differs from how it opened: typed content, or a party, currency or date that was changed. */
fun entryFormIsDirty(
    amountText: String, note: String,
    partyId: String?, initialPartyId: String?, currency: String, initialCurrency: String, date: String, initialDate: String,
): Boolean = entryFormHasUnsavedContent(amountText, note) || partyId != initialPartyId || currency != initialCurrency || date != initialDate

/** What Back does on the add-entry form. */
enum class EntryBack { NOTHING, ASK_LEAVE, CLOSE }

/** While a save is running Back does nothing; else a changed form asks first; else it closes. */
fun entryBackAction(hasUnsaved: Boolean, busy: Boolean): EntryBack =
    if (busy) EntryBack.NOTHING else if (hasUnsaved) EntryBack.ASK_LEAVE else EntryBack.CLOSE

@Composable
fun AddEntryScreen(
    snap: Snapshot, initialDebt: Boolean, presetParty: String?, presetSide: Side,
    save: (debt: Boolean, partyId: String, side: Side, currency: String, amount: Long, note: String?, dateIso: String, dueIso: String?, key: String, done: (Result<LedgerEntryEntity>) -> Unit) -> Unit,
    undo: (entryId: String, done: (Result<LedgerEntryEntity>) -> Unit) -> Unit,
    snapshotNow: () -> Snapshot, onClose: () -> Unit,
    cashbookEnabled: Boolean = false,
    // A write that landed while the activity was being recreated never reached its callback. The marker in prefs is then
    // the only evidence the entry exists, so the restored draft is closed instead of being saved a second time.
    wasSaved: (String) -> Boolean = { false },
    forgetSave: (String) -> Unit = {},
) {
    val t = LocalTokens.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var side by remember(presetSide) { mutableStateOf(presetSide) }
    // Typed and chosen values survive a font-size, dark-mode or system-language change, which recreates the activity.
    var partyId by rememberSaveable(presetParty) { mutableStateOf(presetParty) }
    // What a new entry starts in: the book's default currency, else the country currency.
    val defaultCur = snap.business?.defaultCurrency?.takeIf { it.isNotEmpty() }
        ?: (S.countries.firstOrNull { it.first == snap.business?.country }?.third ?: snap.currencies.firstOrNull() ?: "")
    var currency by rememberSaveable { mutableStateOf(defaultCur) }
    val initialDate = remember { app.qayyid.data.LocalClock.today().toString() }
    var entryDate by rememberSaveable { mutableStateOf(initialDate) }
    // Optional, empty by default, and only a debt carries one.
    var dueDate by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    // Where the caret sits in the grouped text, saved with the text so a recreation does not send it back to zero (where the
    // next digit would be prepended). -1 means "the end of the amount", which is where a field starts and where a fill leaves it.
    var amountSelOffset by rememberSaveable { mutableStateOf(-1) }
    val amountSel = androidx.compose.ui.text.TextRange(restoredCaretOffset(amountSelOffset, text.length))
    // One way in for every place that sets the amount, so the caret can never point past the end of the new text.
    fun setAmount(v: String) { text = v; amountSelOffset = -1 }
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<LedgerEntryEntity?>(null) }
    // The receipt object cannot survive a recreation, but the fact that the write landed must: an empty form with no receipt
    // reads as "it did not save", and the merchant enters the same amount again.
    var savedFlag by rememberSaveable { mutableStateOf(false) }
    // This draft's own id: it survives a recreation, and it is the key the write marks in prefs the moment it commits.
    val saveKey = rememberSaveable { java.util.UUID.randomUUID().toString() }
    // Set the moment a save is asked for and cleared by its callback: after a recreation it is the only sign that a write
    // was in flight when this form was thrown away.
    var submitInFlight by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(saveKey) {
        if (!savedFlag && wasSaved(saveKey)) {
            // The entry is in the book; this form never heard it. Close the draft and stand the plain confirmation up.
            savedFlag = true
            setAmount("")
            note = ""
            forgetSave(saveKey)
        } else if (submitInFlight && !wasSaved(saveKey)) {
            // The form came back with a submit it never saw the end of, and nothing in the book answers for it. The draft
            // stays and the merchant is told to look before saving again: the app never decides this for him.
            error = S.saveUncertain
        }
        submitInFlight = false
    }
    var busy by remember { mutableStateOf(false) }
    // The kind is asked here, not on the way in: the side is already known, so the words fit a customer or a supplier.
    // What the entry is, not just how much: a recreate must not turn a payment into a debt (or back) under the same amount.
    var isDebt by rememberSaveable(initialDebt) { mutableStateOf(initialDebt) }
    val customers = side == Side.RECEIVABLE
    // The book whose words this screen uses: its balance line and the receipt's label are the book's, not the business
    // book's, so a personal receipt never says «للمورد».
    val personal = isPersonalBook()
    val accent = if (!isDebt) t.blue else if (customers) t.teal else t.rust
    val btnAccent = if (!isDebt) t.btnBlue else if (customers) t.btnTeal else t.btnRust
    val onAccent = Color.White

    val done = saved
    if (done == null && savedFlag) {
        // The write landed and the receipt was lost to a recreation (font size, dark mode, system language). A plain
        // confirmation stands where the receipt was, and the form stays closed.
        androidx.activity.compose.BackHandler { onClose() }
        Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text("✓", color = t.teal, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(S.saved, color = t.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("saved_title"))
            Spacer(Modifier.weight(1f))
            BigButton(S.done, "close_saved", Modifier.fillMaxWidth(), color = btnAccent, onColor = onAccent) { onClose() }
        }
        return
    }
    if (done != null) {
        androidx.activity.compose.BackHandler { onClose() }
        val now = snapshotNow()
        val doneParty = now.party(done.partyId)
        val isCustDone = done.side == "RECEIVABLE"
        // The receipt goes to the customer, so the payment line says "دفعة", the word the files use, not "دفع لي":
        // the ledger screen keeps "دفع لي" because only the shop owner reads it.
        val txWord = receiptTxWord(done.type, isCustDone, personal)
        val bal = now.balance(done.partyId, Side.valueOf(done.side), done.currency)
        var undoing by remember(done.id) { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().background(t.bg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text("✓", color = t.teal, fontSize = 64.sp, fontWeight = FontWeight.Bold)
            Text(S.saved, color = t.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("saved_title"))
            Spacer(Modifier.height(8.dp))
            Text("$txWord: " + formatMoneyEquivalent(done.amountMinor, done.currency), color = t.text, fontSize = 18.sp)
            Text("${S.date}: ${isolate(app.qayyid.export.StatementCsv.dateText(done.entryDate))}", color = t.textSecondary, fontSize = 14.sp)
            // Built with rowWithWord, so a zero leaves no word and no stray space behind it; and in the personal book a settled
            // account says the owner's word for it instead of drawing nothing.
            val receiptBalWord = balanceWords(Side.valueOf(done.side), bal, personal)
                .ifEmpty { if (personal && bal == 0L) app.qayyid.P.settledAccount else "" }
            Text("${S.newBalance}: " + rowWithWord(receiptBalWord, formatMoneyEquivalent(app.qayyid.export.Unsigned.magnitude(bal), done.currency)),
                color = t.textSecondary, fontSize = 18.sp, modifier = Modifier.testTag("saved_balance"))
            Spacer(Modifier.weight(1f))
            error?.let { Text(it, color = t.rust, modifier = Modifier.padding(bottom = 8.dp)) }
            BigButton(
                S.sendReceiptWhatsapp,
                "send_receipt_wa",
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                color = Color(0xFF16804B),
                onColor = Color.White,
            ) {
                val strip = { s: String -> s.filter { c -> c != '\u2066' && c != '\u2069' } }
                val receipt = S.receiptWhatsappText(
                    shopName = now.business?.name ?: S.appName,
                    partyName = doneParty?.name ?: "",
                    txWord = txWord,
                    amountText = strip(formatMoney(done.amountMinor, done.currency)),
                    dateIso = done.entryDate,
                    ref = done.reference,
                    note = done.description,
                    // The label carries the direction for the amount that follows it; a credit says so in words.
                    remainingLabel = app.qayyid.data.StatementExport.summaryLabel(if (isCustDone) Side.RECEIVABLE else Side.PAYABLE, bal, personal),
                    balanceText = strip(formatMoney(app.qayyid.export.Unsigned.magnitude(bal), done.currency)),
                )
                val intl = doneParty?.phone?.let { app.qayyid.domain.Phone.international(it, now.business?.country) }
                val link = if (intl != null) {
                    app.qayyid.domain.Phone.whatsappLink(intl, receipt)
                } else {
                    "https://wa.me/?text=" + android.net.Uri.encode(receipt)
                }
                try {
                    app.qayyid.data.ShareStatement.openWhatsappLink(ctx, link)
                    error = null
                } catch (_: android.content.ActivityNotFoundException) {
                    error = S.noWhatsapp
                }
            }
            // 10 seconds to undo, then the button goes away (the entry can still be cancelled from its details).
            var left by remember(done.id) { mutableStateOf(10) }
            androidx.compose.runtime.LaunchedEffect(done.id) { while (left > 0) { kotlinx.coroutines.delay(1000); left-- } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (left > 0) SoftButton(S.undo + " (" + left + ")", "undo", Modifier.weight(1f), enabled = !undoing) {
                    undoing = true
                    undo(done.id) { r -> undoing = false; if (r is Result.Ok) onClose() else error = S.errLine((r as Result.Err).error) }
                }
                BigButton(S.done, "done", Modifier.weight(1f), onClick = onClose)
            }
        }
        return
    }

    val amount = parseAmount(text, currency)
    // Back on a form with typed content asks before it throws the content away; an empty form closes as it always did.
    val hasUnsaved = entryFormIsDirty(text, note, partyId, presetParty, currency, defaultCur, entryDate, initialDate)
    // One guard for every exit this form has: the arrow, the system back gesture, the gear and the mode switch. It asks only when something was typed.
    val leave = rememberLeaveGuard(hasUnsaved)
    // Stays enabled while a save runs and does nothing: a disabled handler would let MainActivity's own Back pop the screen.
    androidx.activity.compose.BackHandler(enabled = hasUnsaved || busy) {
        when (entryBackAction(hasUnsaved, busy)) {
            EntryBack.NOTHING -> {}
            EntryBack.ASK_LEAVE -> leave(onClose)
            EntryBack.CLOSE -> onClose()
        }
    }
    GuardedExit(guard = { proceed ->
        // A save in flight swallows the gear as it swallows back; otherwise a dirty form asks first and a clean one just goes.
        when (entryBackAction(hasUnsaved, busy)) {
            EntryBack.NOTHING -> {}
            EntryBack.ASK_LEAVE -> leave(proceed)
            EntryBack.CLOSE -> proceed()
        }
    }) {
        Column(Modifier.fillMaxSize().background(t.bg)) {
            TopBar(if (isDebt) S.debtWord(customers) else S.paymentWord(customers), {
                when (entryBackAction(hasUnsaved, busy)) {
                    EntryBack.NOTHING -> {}
                    EntryBack.ASK_LEAVE -> leave(onClose)
                    EntryBack.CLOSE -> onClose()
                }
            })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The side is the merchant's choice on this screen too, not only in the chooser: a mis-tap there is one tap to
                // fix here. With a party already chosen the chips only move the side, and the write grants that side's role in
                // the same transaction (LedgerRepository.grantRoleInTx), so correcting a side can never leave a half-written row.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(customers, { side = Side.RECEIVABLE; if (presetParty == null) partyId = null }, label = { Text(if (isPersonalBook()) P.kindDebtor else S.customers) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(customers), modifier = Modifier.testTag("side_customers"))
                    FilterChip(!customers, { side = Side.PAYABLE; if (presetParty == null) partyId = null }, label = { Text(if (isPersonalBook()) P.kindCreditor else S.suppliers) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(!customers), modifier = Modifier.testTag("side_suppliers"))
                }
                if (presetParty == null) {
                    Text(S.chooseParty, color = t.textSecondary, fontSize = 14.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(snap.partiesOf(side), key = { it.id }) { p ->
                            FilterChip(partyId == p.id, { partyId = p.id }, label = { Text(p.name) }, shape = RoundedCornerShape(12.dp), colors = qChipColors(), border = qChipBorder(partyId == p.id), modifier = Modifier.testTag("pick_${p.name}"))
                        }
                    }
                } else Text(snap.party(presetParty)?.name ?: "", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                // Currency is chosen per transaction, from every currency the app knows: the book's own currencies and the
                // ones it already holds entries in come first, then the rest of the table in its own order. No plan rule and
                // no purchase wording: every currency is offered on every book, with or without a token (owner, 11 Dec 2026).
                // One order for every currency list in the app: display currency, then SAR, USD, EUR, then the rest by code.
                // One control too: the same dropdown every other currency field uses (owner, 15 Dec 2026).
                // Broad on purpose, and checked against the write path: recordDebt and recordPayment pass useCurrency = true and create and
                // enable the chosen code inside the same transaction (LedgerRepository.kt:433), so a currency the book does not hold yet is
                // a code the ledger accepts, not a dead end. Left as it was (audit round 2, 17 Dec 2026).
                CurrencyDropdown(
                    codes = app.qayyid.domain.Currencies.offeredFor(snap.displayBase),
                    selected = currency,
                    onSelect = { currency = it },
                    fieldTag = "cur_field",
                    itemTag = { "cur_$it" },
                    fillWidth = true,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(isDebt, { isDebt = true }, label = { Text(S.debtWord(customers)) }, shape = RoundedCornerShape(12.dp),
                        colors = qChipColors(), border = qChipBorder(isDebt), modifier = Modifier.weight(1f).testTag("act_debt"))
                    FilterChip(!isDebt, { isDebt = false }, label = { Text(S.paymentWord(customers)) }, shape = RoundedCornerShape(12.dp),
                        colors = qChipColors(), border = qChipBorder(!isDebt), modifier = Modifier.weight(1f).testTag("act_payment"))
                }
                val amountFocus = remember { FocusRequester() }
                val focusManager = LocalFocusManager.current
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(t.surface, RoundedCornerShape(16.dp))
                        .border(1.dp, t.border, RoundedCornerShape(16.dp))
                        .clickable { amountFocus.requestFocus() }
                        .padding(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(S.amount, color = t.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(S.currencyName(currency), color = t.textSecondary, fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                if (text.isEmpty()) {
                                    Text("0", color = t.textSecondary.copy(alpha = 0.7f), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                                }
                                BasicTextField(
                                    value = androidx.compose.ui.text.input.TextFieldValue(text, amountSel),
                                    onValueChange = { v ->
                                        // What the keyboard left is the value; the grouping is drawn over it, never written into it.
                                        val reason = amountRefusal(text, v.text, currency)
                                        if (reason != AmountRefusal.NONE) error = amountRefusalText(reason, currency)
                                        else {
                                            text = v.text
                                            amountSelOffset = v.selection.end
                                            error = if (amountAboveLedgerLimit(v.text, currency))
                                                S.budgetAmountAboveLimit(formatMoney(app.qayyid.domain.Ledger.MAX_UNITS, currency)) else null
                                        }
                                    },
                                    visualTransformation = GroupedAmountTransformation(currency),
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = Tajawal,
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accent,
                                        textDirection = TextDirection.Ltr,
                                    ),
                                    cursorBrush = SolidColor(t.navy),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(amountFocus)
                                        .testTag("amount_text"),
                                )
                            }
                            if (text.isNotEmpty()) {
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .background(t.bg, CircleShape)
                                        .clickable {
                                            setAmount("")
                                            error = null
                                            amountFocus.requestFocus()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("×", color = t.textSecondary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Text("اضغط لإدخال المبلغ مباشرة عبر لوحة الأرقام", color = t.textSecondary.copy(alpha = 0.75f), fontSize = 11.5.sp)
                    }
                }
                if (!isDebt && partyId != null) {
                    val due = snap.balance(partyId!!, side, currency)
                    // The field shows a grouped figure, so this fills it in the same shape: the amount reads the same
                    // whether it was typed or filled, and the caret goes to the end.
                    if (due > 0) SoftButton(S.fullAmount + "  " + formatMinor(due, currency), "full_amount") {
                        setAmount(groupAmountInput(formatMinor(due, currency).filter { it.isDigit() || it == '.' }))
                    }
                }
                // No future dates here either: the picker used to offer them and the save refused them afterwards, which is the
                // same fault as an amount field that refuses late (main's sweep, 22 Dec 2026). The cashbook's picker already
                // passes this (CashbookScreens.kt:3078); this is the same rule in the same place.
                QuickEntryDatePicker(dateIso = entryDate, onDateChange = {
                    entryDate = it
                    // The debt's date can move after a due date was set; a due date before it is not a value the book accepts.
                    if (dueDate.isNotEmpty() && dueDate < it) dueDate = ""
                }, maxIso = app.qayyid.data.LocalClock.today().toString())
                // The due date is optional and only a debt carries one. Empty is the default and the normal case: the reminder
                // and the follow-up then keep the age-based behaviour they have today. The two labels below are MINE, not the
                // owner's, and need his approval before this ships.
                if (isDebt) {
                    OptionalDueDateField(dueIso = dueDate, entryDateIso = entryDate, onDueChange = { dueDate = it })
                }
                OutlinedTextField(note, { note = it }, label = { Text(S.note) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("note"))
                error?.let { Text(it, color = t.rust, fontSize = 14.sp, modifier = Modifier.testTag("error")) }
            }
            Box(Modifier.padding(16.dp)) {
                BigButton(S.save + ": " + (if (isDebt) S.debtWord(customers) else S.paymentWord(customers)), "save", color = btnAccent, onColor = onAccent,
                    enabled = !busy && partyId != null && currency.isNotEmpty()) {
                    val a = amount
                    val wholeDigits = text.substringBefore('.').replace(",", "").ifEmpty { "0" }
                    if (a == null) { error = if (wholeDigits.length > 15) S.errTooBig else S.errAmount; return@BigButton }
                    if (a <= 0) { error = S.errAmount; return@BigButton }
                    busy = true
                    submitInFlight = true
                    save(isDebt, partyId!!, side, currency, a, note.ifBlank { null }, entryDate, dueDate.takeIf { it.isNotBlank() }, saveKey) { r ->
                        busy = false
                        submitInFlight = false
                        when (r) {
                            is Result.Ok -> {
                                saved = r.value
                                savedFlag = true
                                forgetSave(saveKey)
                                // The receipt is a plain remember, so a recreation (font size, dark mode, system language) brings
                                // the form back without it. The draft is cleared with the write so that a restored form can never
                                // hold the amount that was just saved and save it a second time.
                                setAmount("")
                                note = ""
                                error = null
                            }
                            is Result.Err -> error = S.errLine(r.error)
                        }
                    }
                }
            }
    }
    }
}

// ---------- transaction details ----------

@Composable
fun EntryDetailsScreen(
    snap: Snapshot, entryId: String,
    onCancelEntry: (String, (Result<LedgerEntryEntity>) -> Unit) -> Unit,
    onEditNote: (String, String?, (Result<Unit>) -> Unit) -> Unit,
    onEditDate: (String, String, (Result<Unit>) -> Unit) -> Unit,
    onAllocate: ((String) -> Unit)? = null,
    onBack: () -> Unit,
) {
    val t = LocalTokens.current
    val e = snap.entry(entryId)
    var confirm by remember { mutableStateOf(false) }
    var editNote by remember { mutableStateOf(false) }
    var editDate by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }
    var dateDraft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    // A debt with payments against it cannot be reversed. Rather than a wall, the refusal names the payments and offers
    // the one action that clears the way: reverse the payment, then the debt can go.
    var blockedBy by remember { mutableStateOf<List<app.qayyid.database.LedgerEntryEntity>>(emptyList()) }
    Column(Modifier.fillMaxSize().background(t.bg)) {
        TopBar(S.details, onBack)
        if (e == null) return@Column
        val cancelled = e.id in snap.reversedIds
        val word = when (e.type) { "DEBT" -> S.debtWord(e.side == "RECEIVABLE"); "PAYMENT" -> S.paymentWord(e.side == "RECEIVABLE"); else -> S.reversal }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(word + if (cancelled) " (${S.cancelled})" else "", color = t.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(snap.party(e.partyId)?.name ?: "", color = t.textSecondary, fontSize = 16.sp)
                    Text(formatMoneyEquivalent(e.amountMinor, e.currency), color = t.text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                        textDecoration = if (cancelled) TextDecoration.LineThrough else null)
                    Text("${S.reference}: ${isolate(e.reference)}", color = t.textSecondary)
                    // Note and date are editable on any entry that is not itself a reversal (D-3); the repo audits both.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${S.date}: ${isolate(app.qayyid.export.StatementCsv.dateText(e.entryDate))}", color = t.textSecondary, modifier = Modifier.weight(1f))
                        if (e.type != "REVERSAL") TextButton(onClick = { dateDraft = e.entryDate; editDate = true }, modifier = Modifier.testTag("edit_date")) { Text(S.changeKind) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e.description ?: S.note, color = if (e.description != null) t.text else t.textSecondary, modifier = Modifier.weight(1f))
                        if (e.type != "REVERSAL") TextButton(onClick = { noteDraft = e.description ?: ""; editNote = true }, modifier = Modifier.testTag("edit_note")) { Text(S.changeKind) }
                    }
                    // A payment's distribution is manual, and a cancelled payment's is read-only: the screen it opens says so
                    // and refuses to save, and the affordance itself is disabled here.
                    if (e.type == "PAYMENT" && onAllocate != null) {
                        TextButton(onClick = { onAllocate.invoke(e.id) }, enabled = !cancelled, modifier = Modifier.testTag("allocate_payment")) { Text(S.allocTitle) }
                    }
                }
            }
            if (e.type != "REVERSAL" && !cancelled) {
                Text(S.cancelExplain, color = t.textSecondary, fontSize = 14.sp)
                BigButton(S.cancelEntry, "cancel_entry", color = t.rust, onColor = t.onRust, enabled = !busy) { confirm = true }
            }
            msg?.let { Text(it, color = t.rust, modifier = Modifier.testTag("error")) }
        }
    }
    if (editNote && e != null && e.type != "REVERSAL") {
        QayyidDialog(
            onDismiss = { editNote = false }, title = S.note,
            content = {
                OutlinedTextField(noteDraft, { noteDraft = it }, label = { Text(S.note) }, modifier = Modifier.fillMaxWidth().testTag("note_edit_input"))
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    onEditNote(entryId, noteDraft) { r ->
                        busy = false
                        if (r is Result.Ok) editNote = false else msg = S.errLine((r as Result.Err).error)
                    }
                }, modifier = Modifier.testTag("save_note")) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { editNote = false }) { Text(S.back) } },
        )
    }
    if (editDate && e != null && e.type != "REVERSAL") {
        QayyidDialog(
            onDismiss = { editDate = false }, title = S.chooseDate,
            content = {
                // The same rule for a date being changed after the fact: a movement cannot be dated after today, so the picker does
                // not offer it rather than the save refusing it.
                QuickEntryDatePicker(
                    dateIso = dateDraft,
                    onDateChange = { dateDraft = it },
                    maxIso = app.qayyid.data.LocalClock.today().toString(),
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    onEditDate(entryId, dateDraft) { r ->
                        busy = false
                        if (r is Result.Ok) editDate = false
                        else msg = (r as? Result.Err)?.let { S.errLine(it.error) } ?: S.errGeneric
                    }
                }, modifier = Modifier.testTag("save_date")) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { editDate = false }) { Text(S.back) } },
        )
    }
    if (confirm) {
        QayyidDialog(
            onDismiss = { confirm = false }, title = S.cancelEntry, content = { Text(S.cancelExplain) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirm = false
                    busy = true
                    onCancelEntry(entryId) { r ->
                        busy = false
                        if (r is Result.Err) {
                            msg = S.errLine(r.error)
                            if (r.error == LedgerError.DebtHasActiveAllocations) blockedBy = snap.paymentsAgainstDebt(entryId)
                        }
                    }
                }, modifier = Modifier.testTag("confirm_cancel")) { Text(S.cancelEntry, color = t.rust) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(S.back) } },
        )
    }
    if (blockedBy.isNotEmpty()) {
        QayyidDialog(
            onDismiss = { blockedBy = emptyList() }, title = S.cancelEntry,
            content = {
                // Same sheet, same trap: one row per payment still holding the debt, and a debt can be paid against many times. The
                // rows carry the only control that frees it, so a row past the fold with no scroll is an entry he cannot cancel
                // (audit, 20 Dec 2026).
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(S.errHasPayments, color = t.text)
                    // One row per payment still holding this debt: its reference, date and amount, and the action that
                    // clears it. Reversing the payment voids its rows, which is what frees the debt.
                    // a plain for loop, not forEach: the body calls composables, and a forEach lambda is not composable
                    for (p in blockedBy) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${p.reference} · ${p.entryDate} · ${formatMoneyEquivalent(p.amountMinor, p.currency)}", color = t.text, fontSize = 14.sp)
                            TextButton(enabled = !busy, onClick = {
                                busy = true
                                onCancelEntry(p.id) { r ->
                                    busy = false
                                    if (r is Result.Ok) { blockedBy = emptyList(); msg = null } else msg = S.errLine((r as Result.Err).error)
                                }
                            }, modifier = Modifier.testTag("reverse_payment_" + p.id)) { Text(S.cancelEntry, color = t.rust) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { blockedBy = emptyList() }) { Text(S.back) } },
            dismissButton = {},
        )
    }
}

/** The sheet that shows the exact reminder before WhatsApp opens. Sending stays the merchant's own press. One sheet for every reminder path. */
@Composable
fun ReminderConfirmDialog(message: String, number: String, onDismiss: () -> Unit, onSend: () -> Unit) {
    val t = LocalTokens.current
    QayyidDialog(onDismiss = onDismiss, title = S.remindConfirmTitle,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onSend, modifier = Modifier.testTag("remind_preview_send")) { Text(S.remindConfirmSend) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss, modifier = Modifier.testTag("remind_preview_back")) { Text(S.back) } },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(S.remindConfirmNote, color = t.textSecondary, fontSize = 12.sp)
                Text(message, color = t.text, fontSize = 14.sp, modifier = Modifier.testTag("remind_preview_text"))
                Text(isolate(number), color = t.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("remind_preview_number"))
            }
        })
}

/**
 * «ديون»: the two directions of the money between the shop and its people, each on its own view.
 *
 * The owner's decision (12 Dec 2026, with Fateh): the fourth tab is «ديون» rather than «التحصيل», and inside it two views rather than
 * one mixed list, because the action differs by direction. On «دين لك» the merchant chases and reminds; on «دين عليك» he is the one
 * paying. The labels are his words exactly.
 *
 * Above each view: the open totals per currency for that direction, from Snapshot.totals(side), which is every open amount on that
 * side and not a net, so a zero net can never hide an open amount.
 *
 * «دين لك» keeps the collection working surface exactly as it was - the reminder card, the reminded-today marking, the last-paid
 * badge, the filters, the presets and the search - because chasing is what that surface is for, and no control loses its place.
 * «دين عليك» lists the people the shop owes, per currency, and opens their profile.
 *
 * Not built yet, and named rather than implied: a due date and an upcoming/overdue reading on «دين عليك», the separate display of an
 * unapplied credit beside an open invoice, and a reminder badge that says handoff rather than sent. Those need wording from the
 * owner before they are drawn, and the list here is the record of what is missing rather than a claim that it is done.
 */
/**
 * The label a credit line carries, in the book being read.
 *
 * The personal book names the two sides by the debt, so a credit is «لهم دين». The work book has the owner's own phrase for a credit under a
 * debt header, «رصيد زائد» (core:export Unsigned.ROW_EXCESS, his words of 10 Dec); using the personal label there made a supplier the shop had
 * overpaid read as another sum owed.
 */
internal fun debtsCreditLabel(personal: Boolean, net: Boolean = false): String = when {
    // The figure on this tab is the credit left after open invoices, while home and the statement show what is held. The word «بعد» is the
    // whole difference between two honest numbers and one misleading one (deep check, 22 Dec 2026).
    net && personal -> P.creditors + " " + S.debtsCreditAfterInvoices
    net -> app.qayyid.export.Unsigned.ROW_EXCESS + " " + S.debtsCreditAfterInvoices
    personal -> P.creditors
    else -> app.qayyid.export.Unsigned.ROW_EXCESS
}

/**
 * Every currency the debts summary has something to say about: those with an open total and those with only a credit.
 *
 * The loop used to run over the open totals alone, so a currency where the shop held a credit and owed nothing never appeared. Open totals keep
 * their place first, then the credit-only currencies, so a currency with a debt does not move.
 */
internal fun debtsSummaryCurrencies(
    totals: List<Pair<String, Long>>,
    credits: List<Pair<String, Long>>,
): List<String> = (totals.map { it.first } + credits.filter { it.second != 0L }.map { it.first }).distinct()

/** The total over the shown parties; both the total and reminder lines use the book's display order. */
internal fun tabOpenTotals(snap: Snapshot, partyIds: List<String>, side: Side): List<Pair<String, Long>> =
    snap.orderedCurrencies().mapNotNull { currency ->
        val total = partyIds.sumOf { id -> snap.openDebts(id, side, currency).sumOf { it.second } }
        if (total > 0L) currency to total else null
    }

@Composable
fun DebtsScreen(
    snap: Snapshot, onParty: (partyId: String, side: Side) -> Unit, onNewTx: (Side) -> Unit = {},
    /** The personal book's third view is the one people list, so the tab passes its add action down to that list. */
    onAddParty: (Side) -> Unit = {},
    /** Opens the archived-parties screen. This tab is where a balance nobody can see has to announce itself. */
    onArchived: () -> Unit = {},
) {
    val t = LocalTokens.current
    val personal = isPersonalBook()
    // Which view the tab shows: «دين لك» (people who owe the shop), «دين عليك» (people the shop owes), and in a personal book the one
    // people list as a third view. «الأشخاص» is a segment here and not a bar tab (Hameed, 14 Dec 2026), so this is where the people
    // list lives. A saved "people" falls back to «دين لك» in a business book, so a stale index can
    // never draw the personal list there.
    var viewKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("mine") }
    val view = if (!personal && viewKey == "people") "mine" else viewKey
    val side = if (view == "onme") Side.PAYABLE else Side.RECEIVABLE
    // Both figures are built from the live parties of the side: an archived party is out of every other list and every other
    // figure in the app, and this tab listed it (a restore can bring back an archived party that still holds an open debt).
    // The same function the rows below are built from, so the figure above them is their sum and cannot drift from it.
    val totals = remember(snap, side) {
        DebtsTabRows.totals(snap.parties, side, currencyOrder(snap.currencies, snap.currencyUsage)) { id, s, c -> snap.openDebts(id, s, c) }
    }
    // A credit is real money owed the other way: it gets its own line under the total, never folded into it.
    val credits = remember(snap, side) {
        DebtsTabRows.credits(snap.parties, side, currencyOrder(snap.currencies, snap.currencyUsage)) { id, s, c -> snap.balance(id, s, c) }
    }
    val rows = remember(snap, side) {
        DebtsTabRows.rows(snap.parties, side, currencyOrder(snap.currencies, snap.currencyUsage)) { id, s, c -> snap.openDebts(id, s, c) }
    }
    // A party nobody can see holding money: the tab is where it has to say so, because the party is on no other list and there is no row to
    // tap (deep check, 22 Dec 2026). Counted over both sides, so it is said once wherever he is standing.
    // What is held in the wallet, gross, the figure home and the statement show. The credit line below is net of open invoices, so the two
    // are different measures of the same money and the screen says both rather than letting one be read as the other (deep check, 22 Dec 2026).
    val walletHeld = remember(snap, side) { snap.walletTotals(side) }
    val archivedWithMoney = remember(snap) {
        DebtsTabRows.archivedWithMoney(snap.parties, currencyOrder(snap.currencies, snap.currencyUsage)) { id, s, c -> snap.balance(id, s, c) }
    }
    Column(Modifier.fillMaxSize()) {
        // One app bar for the whole tab, in the place every other screen puts it. The two views sit under it: drawn above it, the
        // segmented control pushed the title into the middle of the screen and the payable view had no bar at all.
        TopBar(S.debts, null)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.FilterChip(
                selected = view == "mine", onClick = { viewKey = "mine" },
                label = { Text(S.debtForMeTab, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).testTag("debts_view_mine"),
            )
            androidx.compose.material3.FilterChip(
                selected = view == "onme", onClick = { viewKey = "onme" },
                label = { Text(S.debtOnMeTab, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).testTag("debts_view_on_me"),
            )
            // The third view, in the personal book only, in his own word for the list.
            if (personal) androidx.compose.material3.FilterChip(
                selected = view == "people", onClick = { viewKey = "people" },
                label = { Text(P.people, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).testTag("debts_view_people"),
            )
        }
        // The people view has no direction, so its list has no directional total or new-operation button.
        if (view != "people") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Every currency with either an open total or a credit, not only the ones with an open total: a currency where the shop holds
                // only a credit never reached this summary, so the merchant was told nothing about money sitting with a supplier.
                for (c in debtsSummaryCurrencies(totals, credits)) {
                    val v = totals.firstOrNull { it.first == c }?.second
                    if (v != null && v != 0L) {
                        Row(Modifier.fillMaxWidth().testTag("debts_total_" + c), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(S.debtsOpenTotal, color = t.textSecondary, fontSize = 12.sp)
                            // The figure is the rows' own sum and is never a net, so it carries the side's own word and no sign.
                            Text(rowWithWord(balanceWords(side, v, personal), formatMinor(kotlin.math.abs(v), c) + " " + S.currencyShort(c)),
                                color = t.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("debts_total_value_" + c))
                        }
                    }
                    credits.firstOrNull { it.first == c }?.let { (_, credit) ->
                        if (credit != 0L) {
                            Row(Modifier.fillMaxWidth().testTag("debts_credit_" + c), horizontalArrangement = Arrangement.SpaceBetween) {
                                // The book's own word for a credit: the personal book says «لهم دين», the work book the owner's «رصيد زائد» for a
                                // credit under a debt header. The personal label on a shop's supplier read as more money owed rather than money
                                // already paid.
                                // The label names the measure: this is the credit LEFT after open invoices, not everything the party holds.
                                Text(debtsCreditLabel(personal, net = true), color = t.textSecondary, fontSize = 11.sp)
                                Text(formatMinor(credit, c) + " " + S.currencyShort(c), color = t.textSecondary, fontSize = 11.sp,
                                    modifier = Modifier.testTag("debts_credit_value_" + c))
                                // And the gross, whenever open invoices hide part of it, so the money is reachable from here too.
                                val held = walletHeld.firstOrNull { it.first == c }?.second ?: 0L
                                if (held > credit) Text(
                                    S.debtsWalletHeld + " " + formatMinor(held, c) + " " + S.currencyShort(c),
                                    color = t.textSecondary, fontSize = 11.sp, modifier = Modifier.testTag("debts_wallet_held_" + c),
                                )
                            }
                        }
                    }
                }
                if (debtsSummaryCurrencies(totals, credits).isEmpty()) Text(S.debtsNoOpen, color = t.textSecondary, fontSize = 12.sp)
                if (archivedWithMoney > 0) Text(
                    S.archivedWithMoneyLine(archivedWithMoney),
                    color = t.rust, fontSize = 12.sp, modifier = Modifier.testTag("archived_with_money").clickable { onArchived() },
                )
            }
            // «+ عملية جديدة» inside the debts tab, in both keys, starting from the key's own direction: under «دين لك» it opens the
            // person picker already on the receivable side, under «دين عليك» on the payable side. It never asks the type again, which is
            // the same rule the new-operation screen follows for the type it was opened with, and this tab is the one place the owner
            // asked for the action and did not have it.
            BigButton(S.newTx, "debts_new_tx", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { onNewTx(side) }
        }
        if (view == "people") {
            // The personal book's one people list, drawn as the tab's third view: its own app bar is off, because the tab's bar and the
            // segments above it are the header and the list is the body.
            Box(Modifier.weight(1f)) { PeopleScreen(snap, { onAddParty(Side.RECEIVABLE) }, onParty, withTopBar = false) }
        } else if (view == "mine") {
            // The collection surface, unchanged: every control it had is inside this view.
            Box(Modifier.weight(1f)) { CollectionScreen(snap, { id -> onParty(id, Side.RECEIVABLE) }, withTopBar = false) }
        } else {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rows.isEmpty()) item { Text(if (personal) P.emptyCreditors else S.debtsNoOpenPayable, color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("debts_on_me_empty")) }
                items(rows.size) { i ->
                    val (p, open) = rows[i]
                    Column(Modifier.fillMaxWidth().background(t.surface, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp))
                        .clickable { onParty(p.id, Side.PAYABLE) }.padding(14.dp).testTag("debts_on_me_" + p.name), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.name, color = t.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        for ((c, v) in open) {
                            Text(rowWithWord(balanceWords(Side.PAYABLE, v, personal), formatMinor(kotlin.math.abs(v), c) + " " + S.currencyShort(c)),
                                color = t.rust, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

/** Collection tab: customers who owe, oldest unpaid debt first, colour by debt age (0-30 amber-light, 31-60 amber, 61-90 orange, 90+ terracotta). */
@Composable
fun CollectionScreen(snap: Snapshot, onParty: (String) -> Unit,
    /** «ديون» nests this screen under its own header, so the app bar is drawn once, at the top of the tab, not again inside it. */
    withTopBar: Boolean = true) {
    val personal = isPersonalBook()
    val t = LocalTokens.current
    val rctx = androidx.compose.ui.platform.LocalContext.current
    val qapp = rctx.applicationContext as app.qayyid.QayyidApp
    val todayD = app.qayyid.data.LocalClock.today()
    val items = remember(snap, todayD) { snap.collection(todayD) }
    // The approved collection filter (owner). Status and sort are the always-visible choices; the rest
    // of the approved options live behind the filter tile and reuse the same CollectionFilter, so the screen and the
    // engine can never disagree about what a filter means.
    // The whole filter is one encoded value, so a saved preset can be applied as easily as a chip: the screen and the
    // engine can never disagree about what a filter means, and there is only one thing to save.
    var colEncoded by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(app.qayyid.domain.CollectionFilter.Filter(status = app.qayyid.domain.CollectionFilter.Status.OWES, sort = app.qayyid.domain.CollectionFilter.Sort.OLDEST).encode())
    }
    val colFilter = remember(colEncoded) { app.qayyid.domain.CollectionFilter.decode(colEncoded) }
    val colStatus = colFilter.status
    val colSort = colFilter.sort
    fun setFilter(f: app.qayyid.domain.CollectionFilter.Filter) { colEncoded = f.encode() }
    val shown = remember(snap, todayD, colEncoded) { snap.collection(todayD, colFilter) }
    var presets by remember { mutableStateOf(qapp.prefs.collectionPresets()) }
    var presetNameOpen by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var remindTick by remember { mutableStateOf(0) }
    var lastTapMs by remember { mutableStateOf(0L) }
    var remindMsg by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf<Pair<app.qayyid.data.Snapshot.CollectionItem, String>?>(null) }
    val reps = remember(snap, todayD) { items.associate { (it.partyId + "|" + it.currency) to snap.repayment(it.partyId, it.currency, todayD) } }
    val remindAfterDays = qapp.prefs.remindAfterDays
    val remindGroups = remember(snap, remindTick, todayD, remindAfterDays) {
        app.qayyid.domain.RemindToday.groups(items.map { app.qayyid.domain.RemindToday.Row(it.partyId, it.name, it.phone, it.currency, it.openMinor, it.oldestDays, it.openDebts) }, remindAfterDays, todayD)
    }
    // One string for the sheet and for the link: what the merchant reads is what WhatsApp is given. It carries every
    // currency this customer owes, the same message his profile sends, because this text leaves the app: two screens must
    // not remind one customer about one debt in two different ways.
    fun reminderAmounts(it0: app.qayyid.data.Snapshot.CollectionItem): List<Pair<String, Long>> =
        tabOpenTotals(snap, listOf(it0.partyId), Side.RECEIVABLE)
    fun openReminder(it0: app.qayyid.data.Snapshot.CollectionItem, number: String, amounts: List<Pair<String, Long>>) {
        val link = app.qayyid.domain.Phone.whatsappLink(number, reminderMessageTextFor(it0.name, amounts))
        try {
            app.qayyid.data.ShareStatement.openWhatsappLink(rctx, link)
            qapp.prefs.markWhatsappReminderCurrencies(it0.partyId, amounts, todayD.toString())
            remindTick++
            remindMsg = null
        } catch (_: android.content.ActivityNotFoundException) { remindMsg = S.noWhatsapp }
    }
    // The exact words are shown before WhatsApp opens, and sending stays the merchant's own press.
    var remindPreview by remember { mutableStateOf<Pair<app.qayyid.data.Snapshot.CollectionItem, String>?>(null) }
    remindPreview?.let { (it0, number) ->
        val amounts = reminderAmounts(it0)
        ReminderConfirmDialog(reminderMessageTextFor(it0.name, amounts), number, onDismiss = { remindPreview = null },
            onSend = { remindPreview = null; openReminder(it0, number, amounts) })
    }
    again?.let { (it0, number) ->
        QayyidDialog(onDismiss = { again = null }, title = S.remindAgainTitle,
            confirmButton = { androidx.compose.material3.TextButton(onClick = { again = null; remindPreview = it0 to number }, modifier = Modifier.testTag("remind_again_yes")) { Text(S.remindAgainYes) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { again = null }, modifier = Modifier.testTag("remind_again_no")) { Text(S.back) } },
            content = { Text(S.remindAgainText(S.daysAgo(app.qayyid.domain.RemindToday.daysSince(qapp.prefs.lastWhatsappReminder(it0.partyId + "|" + it0.currency), todayD) ?: 0L))) })
    }
    var openRemind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var openAllDebtors by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // People, not rows: one row per person and currency, and the card counts customers.
    val remindCount = remindGroups.flatMap { g -> g.rows }.map { it.partyId }.distinct().size
    val collectionTiles = listOf(
        SquareTileItem("col_remind", openRemind) { mod ->
            CollapsibleCard(
                title = S.remindTodayTitle,
                subtitle = "الحد الحالي: $remindAfterDays يومًا",
                glyph = "◔",
                glyphBg = t.amberTint,
                glyphColor = t.amber,
                summaryText = remindCount.toString(),
                summaryColor = if (remindCount > 0) t.amber else t.textSecondary,
                expanded = openRemind,
                onToggle = { openRemind = !openRemind },
                headerTag = "remind_title",
                modifier = mod,
            ) {
                if (remindGroups.isEmpty()) {
                    Text(S.remindTodayEmpty, color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("remind_empty"))
                } else {
                    Text(S.remindTodayNote, color = t.textSecondary, fontSize = 11.sp)
                    remindMsg?.let { m -> Text(m, color = t.rust, fontSize = 12.sp, modifier = Modifier.testTag("remind_msg")) }
                    for (g in remindGroups) {
                        Text(S.currencyName(g.currency), color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        for (r in g.rows) {
                            val ci = items.first { x -> x.partyId == r.partyId && x.currency == r.currency }
                            val number = r.phone?.let { app.qayyid.domain.Phone.international(it, snap.business?.country) }?.takeIf { it.isNotBlank() }
                            val key = r.partyId + "|" + r.currency
                            val last = qapp.prefs.lastWhatsappReminder(key)
                            val recent = app.qayyid.domain.RemindToday.remindedRecently(last, todayD)
                            val lastDays = app.qayyid.domain.RemindToday.daysSince(last, todayD)
                            Column(Modifier.fillMaxWidth().background(t.bg, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp)).clickable { openRemind = false; onParty(r.partyId) }
                                .padding(horizontal = 12.dp, vertical = 10.dp).testTag("remind_row_" + r.name + "_" + r.currency).let { if (recent) it.alpha(0.6f) else it },
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(r.name, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        ageBadgeText(r.oldestDays)?.let { Text(it, color = t.textSecondary, fontSize = 11.sp) }
                                        reps[r.partyId + "|" + r.currency]?.state?.takeIf { it != app.qayyid.domain.RepaymentBadge.State.NO_HISTORY }?.let { RepaymentChip(it, "badge_remind_" + r.name + "_" + r.currency, Modifier.padding(top = 3.dp)) }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        FitAmountText(formatMinor(r.openMinor, r.currency), t.teal, 14f, FontWeight.Bold)
                                        Text(S.currencyName(r.currency), color = t.textSecondary, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                        // What the shop holds for him is its own line, never folded into the amount above.
                                        if (ci.heldMinor > 0L) Text(heldCreditText(ci.heldMinor, r.currency, isPersonalBook()), color = t.textSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false, modifier = Modifier.testTag("remind_held_" + r.name + "_" + r.currency))
                                    }
                                }
                                if (lastDays != null) Text(S.remindOpened + " - " + S.remindLast(S.daysAgo(lastDays)), color = t.textSecondary, fontSize = 11.sp, modifier = Modifier.testTag("remind_last_" + r.name + "_" + r.currency))
                                if (number == null) {
                                    Text(S.remindNoPhone, color = t.rust, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("remind_nophone_" + r.name + "_" + r.currency))
                                } else SoftButton(S.remindTodayButton, "remind_btn_" + r.name + "_" + r.currency, Modifier.fillMaxWidth().semantics { contentDescription = S.remindTodayButtonDesc(r.name) }) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastTapMs < 2000L) return@SoftButton
                                    lastTapMs = now
                                    // No number, no sheet: the button is not drawn without one, and this keeps a blank
                                    // number from ever reaching the preview.
                                    if (number.isBlank()) remindMsg = S.remindNoPhone
                                    else if (recent) again = ci to number else remindPreview = ci to number
                                }
                            }
                        }
                    }
                }
            }
        },
        SquareTileItem("col_all", openAllDebtors) { mod ->
            CollapsibleCard(
                title = if (personal) P.allDebtors else "جميع العملاء المدينين",
                subtitle = "مرتّبون من الأقدم دينًا",
                glyph = "◉",
                glyphBg = t.tealTint,
                glyphColor = t.teal,
                // People, not currency rows: snap.collection holds one item per party and currency, so counting items made a
                // customer who owes in two currencies count twice under a title that says customers.
                summaryText = shown.distinctBy { it.partyId }.size.toString(),
                summaryColor = t.teal,
                expanded = openAllDebtors,
                onToggle = { openAllDebtors = !openAllDebtors },
                modifier = mod,
            ) {
                if (shown.isEmpty()) {
                    Text(if (personal) P.collectionEmpty else S.collectionEmpty, color = t.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("collection_empty"))
                } else {
                    Text(S.collectionNote, color = t.textSecondary, fontSize = 11.sp)
                    for (it0 in shown) {
                        val bucket = if (it0.oldestDays <= 30) 0 else if (it0.oldestDays <= 60) 1 else if (it0.oldestDays <= 90) 2 else 3
                        val tint = if (t.isDark) listOf(t.amberTint, Color(0xFF4A3510), Color(0xFF4A2A14), t.rustTint)[bucket] else listOf(t.amberTint, Color(0xFFFBE7BE), Color(0xFFF8D9B8), t.rustTint)[bucket]
                        val fg = if (t.isDark) listOf(t.amber, t.amber, Color(0xFFF2B27A), t.rust)[bucket] else listOf(t.amber, t.amber, Color(0xFF8A4E14), t.rust)[bucket]
                        Row(Modifier.fillMaxWidth().background(t.bg, RoundedCornerShape(14.dp)).border(1.dp, t.border, RoundedCornerShape(14.dp)).clickable { openAllDebtors = false; onParty(it0.partyId) }.padding(horizontal = 12.dp, vertical = 10.dp).testTag("collect_${it0.name}"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(it0.name.take(1), t.tealTint, t.teal, 36)
                            Column(Modifier.weight(1f)) {
                                Text(it0.name, color = t.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                // A row whose only date cannot be read has no age: it says so where the age would be, instead of drawing an age
                                // computed from an invented date, and instead of leaving a blank the merchant cannot act on.
                                when (val ageSlot = collectionAgeSlot(it0.openDebts, it0.oldestDays)) {
                                    CollectionAgeSlot.Unknown ->
                                        Text(S.agingUnknownDate, color = t.textSecondary, fontSize = 11.sp, modifier = Modifier.background(t.surface, RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 1.dp).testTag("collect_age_${it0.name}"))
                                    is CollectionAgeSlot.Days ->
                                        Text(ageSlot.text, color = fg, fontSize = 11.sp, modifier = Modifier.background(tint, RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 1.dp).testTag("collect_age_${it0.name}"))
                                    CollectionAgeSlot.None -> Unit
                                }
                                // The last-payment column of the summary: the date of the newest payment that still stands,
                                // read off the same age the engine already computed so the two can never disagree.
                                it0.lastPaymentDays?.let { d ->
                                    // The app's own date shape, the same one every other screen prints: never a raw ISO date.
                                    Text(S.lastPaymentHeader + ": " + isolate(app.qayyid.export.StatementCsv.dateText(todayD.minusDays(d).toString())), color = t.textSecondary, fontSize = 10.sp, modifier = Modifier.testTag("collect_lastpay_" + it0.name))
                                }
                                reps[it0.partyId + "|" + it0.currency]?.state?.takeIf { it != app.qayyid.domain.RepaymentBadge.State.NO_HISTORY }?.let { RepaymentChip(it, "badge_" + it0.name + "_" + it0.currency, Modifier.padding(top = 3.dp)) }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                FitAmountText(formatMinor(it0.openMinor, it0.currency), t.teal, 14f, FontWeight.Bold)
                                Text(S.currencyName(it0.currency), color = t.textSecondary, fontSize = 10.sp, maxLines = 1, softWrap = false)
                                // What the shop holds for him is its own line, never folded into the amount above.
                                if (it0.heldMinor > 0L) Text(heldCreditText(it0.heldMinor, it0.currency, isPersonalBook()), color = t.textSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false, modifier = Modifier.testTag("collect_held_" + it0.name))
                            }
                        }
                    }
                }
            }
        },
    )
    Column(Modifier.fillMaxSize()) {
        if (withTopBar) TopBar(S.collection, null)
        LazyColumn(Modifier.weight(1f).testTag("collection_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 88.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                // Status first: who the list is about. Then the order, which the note under the tile repeats.
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val statuses = listOf(
                        app.qayyid.domain.CollectionFilter.Status.OWES to S.filterHasDebtCust,
                        app.qayyid.domain.CollectionFilter.Status.SETTLED to S.filterSettled,
                        app.qayyid.domain.CollectionFilter.Status.OVERPAID to S.filterOverpaid,
                    )
                    for ((st, label) in statuses) {
                        val sel = colStatus == st
                        FilterChip(
                            selected = sel,
                            onClick = { setFilter(colFilter.copy(status = st)) },
                            label = { Text(label, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                            shape = RoundedCornerShape(10.dp),
                            colors = qChipColors(),
                            border = qChipBorder(sel),
                            modifier = Modifier.testTag("col_status_" + st.name),
                        )
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val sorts = listOf(
                        app.qayyid.domain.CollectionFilter.Sort.BIGGEST to S.sortHighestDebt,
                        app.qayyid.domain.CollectionFilter.Sort.NEWEST to S.sortRecent,
                        app.qayyid.domain.CollectionFilter.Sort.NAME to S.sortAlpha,
                    )
                    for ((so, label) in sorts) {
                        val sel = colSort == so
                        FilterChip(
                            selected = sel,
                            onClick = { setFilter(colFilter.copy(sort = so)) },
                            label = { Text(label, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                            shape = RoundedCornerShape(10.dp),
                            colors = qChipColors(),
                            border = qChipBorder(sel),
                            modifier = Modifier.testTag("col_sort_" + so.name),
                        )
                    }
                    // Oldest first is the list's own default, so it needs no chip of its own: the way back to it is the
                    // existing clear-filter chip, which appears only once another order is chosen.
                    if (colSort != app.qayyid.domain.CollectionFilter.Sort.OLDEST) {
                        FilterChip(
                            selected = false,
                            onClick = { setFilter(colFilter.copy(sort = app.qayyid.domain.CollectionFilter.Sort.OLDEST)) },
                            label = { Text(S.periodClearFilter, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1) },
                            shape = RoundedCornerShape(10.dp),
                            colors = qChipColors(),
                            border = qChipBorder(false),
                            modifier = Modifier.testTag("col_sort_reset"),
                        )
                    }
                }
                // Saved filters: a preset is the whole filter, applied in one tap. The save chip names the current one.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((presetLabel, enc) in presets) {
                        val sel = enc == colEncoded
                        FilterChip(
                            selected = sel,
                            onClick = { setFilter(app.qayyid.domain.CollectionFilter.decode(enc)) },
                            label = { Text(presetLabel, fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                            shape = RoundedCornerShape(10.dp),
                            colors = qChipColors(),
                            border = qChipBorder(sel),
                            modifier = Modifier.testTag("col_preset_" + presetLabel),
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { presetName = ""; presetNameOpen = true },
                        label = { Text(S.filterSavePreset, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1) },
                        shape = RoundedCornerShape(10.dp),
                        colors = qChipColors(),
                        border = qChipBorder(false),
                        modifier = Modifier.testTag("col_preset_save"),
                    )
                }
                if (presetNameOpen) AlertDialog(
                    onDismissRequest = { presetNameOpen = false },
                    confirmButton = {
                        TextButton(onClick = {
                            qapp.prefs.saveCollectionPreset(presetName, colEncoded)
                            presets = qapp.prefs.collectionPresets()
                            presetNameOpen = false
                        }) { Text(S.save) }
                    },
                    dismissButton = { TextButton(onClick = { presetNameOpen = false }) { Text(S.ok) } },
                    title = { Text(S.filterPresets) },
                    text = {
                        OutlinedTextField(presetName, { presetName = it }, singleLine = true, label = { Text(S.filterSavePreset) },
                            shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("col_preset_name"))
                    },
                )
            }
            squareTileGrid(collectionTiles)
        }
    }
}

@Composable
private fun PeriodDateField(
    label: String,
    value: String,
    isError: Boolean,
    supportingText: @Composable (() -> Unit)?,
    tag: String,
    modifier: Modifier = Modifier,
    onOpenPicker: () -> Unit,
    onClear: () -> Unit,
) {
    val t = LocalTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) onOpenPicker()
        }
    }
    OutlinedTextField(
        // The field shows a date the way every document does; the value it holds stays ISO, and the field is
        // read-only and opened by the picker, so nothing is ever parsed back out of this text.
        value = shownDate(value),
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        // One line, never wrapped: a wrapped label made one of the two fields taller than its neighbour on the statement card.
        label = { Text(label, maxLines = 1, softWrap = false) },
        placeholder = { Text(S.chooseDate, fontSize = 12.sp) },
        isError = isError,
        supportingText = supportingText,
        interactionSource = interactionSource,
        trailingIcon = {
            if (value.isNotEmpty()) {
                Box(
                    Modifier.size(36.dp).clickable(onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) { Text("✕", color = t.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            } else {
                Box(
                    Modifier.size(36.dp).clickable(onClick = onOpenPicker),
                    contentAlignment = Alignment.Center,
                ) { CalendarGlyph(t.textSecondary) }
            }
        },
        modifier = modifier.testTag(tag),
    )
}

/**
 * The due date on a debt: optional, and the row itself is the control.
 *
 * One row, the label the owner approved on 13 Dec 2026 and the date beside it. Tapping it opens the date picker, and clearing
 * happens inside that picker, so the form carries no second phrase and no clear button of its own. Empty is the normal case: a
 * debt with no due date keeps the age-based reminder it has always had.
 */
@Composable
internal fun OptionalDueDateField(dueIso: String, entryDateIso: String, onDueChange: (String) -> Unit) {
    val t = LocalTokens.current
    var showCal by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().testTag("due_date_field"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.dueDateLabel, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
            // A dash is the empty state: nothing is claimed about a date nobody set.
            if (dueIso.isEmpty()) "—" else isolate(app.qayyid.export.StatementCsv.dateText(dueIso)),
            color = if (dueIso.isEmpty()) t.textSecondary else t.navy,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .testTag("due_date_value")
                .background(t.lavTint, RoundedCornerShape(8.dp))
                .clickable { showCal = true }
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
    if (showCal) {
        PeriodDatePickerDialog(
            // The earliest a due date can be is the day the debt was written: a mistyped year would otherwise make the debt late
            // the instant it is saved. The first day offered is the debt's own date, not today, which would be wrong for a
            // back-dated debt.
            initialIso = dueIso.ifEmpty { entryDateIso },
            minIso = entryDateIso,
            onSelect = { onDueChange(it); showCal = false },
            onClear = { onDueChange(""); showCal = false },
            onDismiss = { showCal = false },
        )
    }
}

@Composable
internal fun QuickEntryDatePicker(dateIso: String, onDateChange: (String) -> Unit, maxIso: String? = null) {
    val t = LocalTokens.current
    val today = app.qayyid.data.LocalClock.today()
    val todayIso = today.toString()
    val yesterdayIso = today.minusDays(1).toString()
    val isCustom = dateIso != todayIso && dateIso != yesterdayIso
    var showCal by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(S.entryDateLabel, color = t.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
                isolate(app.qayyid.export.StatementCsv.dateText(dateIso)),
                color = t.navy,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(t.lavTint, RoundedCornerShape(8.dp))
                    .clickable { showCal = true }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val todaySel = dateIso == todayIso
            val yestSel = dateIso == yesterdayIso
            FilterChip(
                selected = todaySel,
                onClick = { onDateChange(todayIso) },
                label = { Text(S.dateToday, fontSize = 12.sp, fontWeight = if (todaySel) FontWeight.Bold else FontWeight.Medium) },
                shape = RoundedCornerShape(10.dp),
                colors = qChipColors(),
                border = qChipBorder(todaySel),
            )
            FilterChip(
                selected = yestSel,
                onClick = { onDateChange(yesterdayIso) },
                label = { Text(S.dateYesterday, fontSize = 12.sp, fontWeight = if (yestSel) FontWeight.Bold else FontWeight.Medium) },
                shape = RoundedCornerShape(10.dp),
                colors = qChipColors(),
                border = qChipBorder(yestSel),
            )
            FilterChip(
                selected = isCustom,
                onClick = { showCal = true },
                leadingIcon = {
                    CalendarGlyph(if (isCustom) t.onNavy else t.textSecondary)
                },
                label = { Text(if (isCustom) isolate(app.qayyid.export.StatementCsv.dateText(dateIso)) else S.dateOther, fontSize = 12.sp, fontWeight = if (isCustom) FontWeight.Bold else FontWeight.Medium) },
                shape = RoundedCornerShape(10.dp),
                colors = qChipColors(),
                border = qChipBorder(isCustom),
            )
        }
    }
    if (showCal) {
        PeriodDatePickerDialog(
            initialIso = dateIso,
            minIso = null,
            maxIso = maxIso,
            onSelect = { onDateChange(it); showCal = false },
            onClear = null,
            onDismiss = { showCal = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PeriodDatePickerDialog(
    initialIso: String,
    minIso: String? = null,
    onSelect: (String) -> Unit,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
    maxIso: String? = null,
) {
    val maxDate = remember(maxIso) {
        if (maxIso != null && app.qayyid.domain.IsoDate.isValid(maxIso)) java.time.LocalDate.parse(maxIso) else null
    }
    val maxMillis = remember(maxDate) { maxDate?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli() }
    val minDate = remember(minIso) {
        if (minIso != null && app.qayyid.domain.IsoDate.isValid(minIso)) java.time.LocalDate.parse(minIso) else null
    }
    val initDate = remember(initialIso, minDate, maxDate) {
        val base = if (app.qayyid.domain.IsoDate.isValid(initialIso)) java.time.LocalDate.parse(initialIso)
        else app.qayyid.data.LocalClock.today()
        val lowered = if (minDate != null && base.isBefore(minDate)) minDate else base
        if (maxDate != null && lowered.isAfter(maxDate)) maxDate else lowered
    }
    val minMillis = remember(minDate) {
        minDate?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                (minMillis == null || utcTimeMillis >= minMillis) && (maxMillis == null || utcTimeMillis <= maxMillis)
            override fun isSelectableYear(year: Int): Boolean =
                (minDate == null || year >= minDate.year) && (maxDate == null || year <= maxDate.year)
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val ms = state.selectedDateMillis
                if (ms != null) {
                    val iso = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    onSelect(iso)
                } else onDismiss()
            }) { Text(S.done) }
        },
        dismissButton = {
            Row {
                if (onClear != null) TextButton(onClick = onClear) { Text(S.clearDate) }
                TextButton(onClick = onDismiss) { Text(S.baseChangeCancel) }
            }
        },
    ) {
        DatePicker(state = state)
    }
}

/** Joins the last two words with a no-break space so a short tail like "دين" does not sit alone; earlier spaces still wrap. */
private fun String.keepLastWordsTogether(): String {
    val i = lastIndexOf(' ')
    return if (i <= 0) this else substring(0, i) + '\u00A0' + substring(i + 1)
}
