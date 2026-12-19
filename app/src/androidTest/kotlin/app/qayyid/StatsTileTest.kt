package app.qayyid

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.qayyid.data.Mode
import app.qayyid.domain.Result
import app.qayyid.domain.Side
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * The statistics block's face follows the period its subtitle names, in every month of the year.
 *
 * The defect was in the screen: the subtitle followed the chips while the amount was built once from the month's start, so «سنة» sat over
 * a month's collections. The end-to-end case reaches this through Home, but it cannot tell «شهر» from «سنة» in January, where the two
 * ranges are the same range, so it proves nothing for one month a year.
 *
 * Here the screen is composed directly with the day it calls today passed in as a value - HomeScreen's own parameter, production takes the
 * real clock - fixed at 15 June 2026. The month and the year then always differ, no clock anywhere is changed, and the real tile is what
 * is drawn: the real chips, the real formatMoney, the real rows (audit, 19 Dec 2026).
 *
 * The limit, stated rather than glossed: this is coverage of the block itself, not proof that Home reaches it or that it sits in Home's
 * list. The end-to-end case in ScreensTest keeps that job.
 *
 * Formatter rule, learned the hard way: the collapsed face draws formatMinor with no currency mark and the expanded sheet's rows draw
 * formatMoney with one. A case reading the face uses formatMinor; a case reading the sheet uses formatMoney. Three false reds in one night
 * came from getting that backwards (audit, 19 Dec 2026).
 */
class StatsTileTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var madePersonal = false

    private fun removePersonal(qApp: QayyidApp) {
        qApp.closeForSwap(Mode.PERSONAL)
        val path = ctx.getDatabasePath(app.qayyid.database.DbSlot.PERSONAL.db).path
        listOf("", "-wal", "-shm", "-journal").forEach { File(path + it).delete() }
        File(ctx.noBackupFilesDir, app.qayyid.database.DbSlot.PERSONAL.keyFile).delete()
        // Its cashbook is encrypted with that key, so it goes too: a recreated book would otherwise open the old file with a new key, fail,
        // and report a cashbook that cannot be read to every case after this one.
        listOf("", ".bak", ".tmp", ".corrupt").forEach { File(ctx.noBackupFilesDir, "cashbook.personal.enc" + it).delete() }
    }

    @After fun cleanup() {
        if (madePersonal) runCatching { removePersonal(ctx as QayyidApp) }
    }

    @Test fun theFaceFollowsThePeriodItsSubtitleNamesInEveryMonth() {
        val qApp = ctx as QayyidApp
        if (qApp.modeExists(Mode.PERSONAL)) removePersonal(qApp)
        qApp.createMode(Mode.PERSONAL)
        madePersonal = true
        val st = qApp.store(Mode.PERSONAL)
        // One collection in the month this case calls today, one in the previous month of the same year: the month's face must carry the
        // first alone and the year's face both. The dates are past dates for the app's own clock, so the store accepts them.
        val fixed = LocalDate.of(2026, 6, 15)
        val party = (st.addParty("عميل الإحصاء", null, true, false) as Result.Ok).value
        assertTrue("seed payment refused", st.addPayment(party, Side.RECEIVABLE, "YER", 500_000, null, fixed.toString()) is Result.Ok)
        assertTrue("seed payment refused", st.addPayment(party, Side.RECEIVABLE, "YER", 1_000_000, null, "2026-05-31") is Result.Ok)
        val snap = st.snapshot()
        val currency = snap.displayBase
        assertTrue("the seeded collections did not give the book a display currency, so the case proves nothing", currency.isNotBlank())
        // The collapsed face draws formatMinor with no currency mark (Screens.kt:834); the sheet's rows draw formatMoney with one
        // (Screens.kt:948). Everything this case reads is the face, so it is formatMinor - asserting formatMoney fails on correct code.
        val monthFig = app.qayyid.ui.formatMinor(500_000L, currency)
        val yearFig = app.qayyid.ui.formatMinor(1_500_000L, currency)
        rule.setContent {
            app.qayyid.ui.QayyidTheme {
                app.qayyid.ui.HomeScreen(
                    snap = snap, onNewDebt = {}, onNewPayment = {}, onAddFirst = {}, onEntry = {},
                    cashMode = Mode.PERSONAL, today = fixed,
                )
            }
        }
        rule.waitUntil(30_000) { runCatching { rule.onAllNodesWithTag("home_month").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
        rule.onNodeWithTag("home_month").performScrollTo()
        rule.waitForIdle()
        val monthFace = textsUnder("home_month")
        assertTrue("the month face does not carry this month's collection " + monthFig + ": " + monthFace, monthFace.contains(monthFig))
        assertTrue("the month face already carries the year's total, so the case proves nothing: " + monthFace, !monthFace.contains(yearFig))
        rule.onNodeWithTag("home_month").performClick()
        rule.waitUntil(30_000) { runCatching { rule.onAllNodesWithTag("stats_period_month").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
        rule.onNodeWithTag("stats_period_year").performClick()
        rule.waitForIdle()
        // The sheet is a dialog: back closes it and the face under it is what he sees.
        androidx.test.espresso.Espresso.pressBack()
        rule.waitForIdle()
        val yearFace = textsUnder("home_month")
        assertTrue("the face does not say «هذه السنة»: " + yearFace, yearFace.contains(app.qayyid.P.periodThisYear))
        assertTrue("«هذه السنة» sits over a figure that is not the year's " + yearFig + ": " + yearFace, yearFace.contains(yearFig))
        assertEquals("the case is about one currency and the book should hold one", 1, snap.currencies.size)
    }

    /** Every text drawn under [tag], with the bidi marks stripped the way the amount comparisons need them. */
    private fun textsUnder(tag: String): String {
        val out = StringBuilder()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            val k = androidx.compose.ui.semantics.SemanticsProperties.Text
            if (n.config.contains(k)) n.config[k].forEach { out.append(it.text).append(' ') }
            n.children.forEach { walk(it) }
        }
        walk(rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
        return out.toString().replace("\u200e", "").replace("\u200f", "").replace("\u061c", "")
    }
}
