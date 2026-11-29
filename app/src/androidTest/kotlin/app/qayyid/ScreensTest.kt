package app.qayyid

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.qayyid.backup.RecoveryKey
import app.qayyid.backup.Secret
import app.qayyid.data.BackupController
import app.qayyid.domain.Side
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Drives the real app on an emulator through the main flows and saves a screenshot of each step
 * (pulled out by CI as an artifact). Starts from an empty database.
 */
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(ctx.getExternalFilesDir(null), "screens").also { it.mkdirs() }
    private var n = 0

    private fun shot(name: String) {
        rule.waitForIdle(); Thread.sleep(700)
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val fname = "%02d_%s.png".format(++n, name)
        File(dir, fname).writeBytes(bytes)
        // The app is uninstalled when the run ends, so also hand the file to a shell-owned folder that CI pulls from.
        sh("mkdir -p /data/local/tmp/qscreens")
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val pfds = ua.executeShellCommandRw("dd of=/data/local/tmp/qscreens/$fname")
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfds[1]).use { it.write(bytes) }
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfds[0]).use { it.readBytes() }
    }

    private fun sh(cmd: String) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        android.os.ParcelFileDescriptor.AutoCloseInputStream(ua.executeShellCommand(cmd)).use { android.util.Log.i("qscreens", "$cmd -> ${String(it.readBytes())}") }
    }

    private fun waitTag(tag: String, ms: Long = 30_000) =
        rule.waitUntil(ms) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun click(tag: String) { waitTag(tag); rule.onNodeWithTag(tag).performClick() }
    private fun type(tag: String, text: String) { waitTag(tag); rule.onNodeWithTag(tag).performTextInput(text) }
    private fun pad(digits: String) = digits.forEach { click("key_$it") }

    @Test fun mainFlows() {
        try { flows() } catch (e: Throwable) {
            try { shot("FAILED"); rule.onRoot().printToLog("qscreens") } catch (_: Throwable) {}
            throw e
        }
    }

    private fun flows() {
        dir.listFiles()?.forEach { it.delete() }
        ctx.deleteDatabase(QayyidApp.DB_NAME)
        // clean settings; screenshots must be allowed or the emulator returns a blank picture
        (ctx as QayyidApp).prefs.sp.edit().clear().putBoolean("secure_screen", false).commit()
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        waitTag("start"); shot("welcome"); click("start")
        waitTag("shop_name"); type("shop_name", "بقالة الأمل"); shot("business_profile"); click("continue")
        waitTag("add_first"); shot("home_empty")
        click("add_first")
        type("party_name", "علي محمد"); type("party_phone", "771234567"); shot("add_customer"); click("save")

        waitTag("profile_debt"); shot("customer_profile_new")
        click("profile_debt"); pad("1250"); shot("add_debt"); click("save")
        waitTag("saved_title"); shot("debt_saved"); click("done")
        waitTag("profile_payment"); click("profile_payment"); pad("500"); shot("add_payment"); click("save")
        waitTag("saved_title"); shot("payment_saved"); click("done")
        waitTag("profile_balance"); rule.onNodeWithTag("profile_balance").assertTextContains("750.00", substring = true)
        shot("customer_profile")

        click("entry_P-000001"); waitTag("cancel_entry"); shot("transaction_details")
        click("cancel_entry"); shot("cancel_dialog"); click("confirm_cancel")
        Thread.sleep(1500); shot("payment_cancelled"); click("back")
        waitTag("profile_balance"); rule.onNodeWithTag("profile_balance").assertTextContains("1,250.00", substring = true)
        shot("profile_after_cancel")

        click("back"); waitTag("card_receivable"); shot("home")
        click("tab_1"); waitTag("party_علي محمد"); shot("customer_list")
        click("tab_2"); waitTag("add_party"); shot("supplier_list_empty")

        // ---- backup screens (the system file picker cannot be driven here, so the file step is tested below) ----
        click("tab_4"); waitTag("menu_backup"); shot("more_menu"); click("menu_backup")
        waitTag("backup_now"); shot("backup_home"); click("backup_now")
        type("bk_pw", "كلمة-سر-قوية-1"); type("bk_pw2", "كلمة-سر-قوية-1"); shot("backup_password"); click("bk_next")
        waitTag("recovery_key"); shot("backup_recovery_key"); click("key_saved"); shot("backup_ready_to_save")
        click("back"); click("back")

        // ---- settings ----
        waitTag("menu_settings"); click("menu_settings"); waitTag("country_change"); shot("settings")
        click("country_change"); click("pick_country_SA"); shot("country_dialog"); click("country_confirm")
        Thread.sleep(1500); rule.onNodeWithTag("country_now").assertTextContains("السعودية", substring = true)
        click("theme_dark"); Thread.sleep(500); shot("settings_dark")
        click("theme_light"); click("back")

        // ---- security: turn the PIN on ----
        waitTag("menu_security"); click("menu_security"); waitTag("pin_enable"); shot("security_off")
        click("pin_enable"); click("len_4"); shot("pin_length"); click("len_next")
        waitTag("pin_title"); pad("1234"); shot("pin_confirm_step"); Thread.sleep(300); pad("1234")
        waitTag("pin_saved"); shot("security_on")
        click("back")

        backupAndRestoreRoundTrip()

        // ---- lock screen: a fresh start asks for the PIN ----
        scenario.close()
        ActivityScenario.launch(MainActivity::class.java)
        waitTag("pin_title"); shot("lock_screen")
        pad("0000"); Thread.sleep(800); shot("lock_wrong")
        pad("1234"); waitTag("card_receivable"); shot("home_after_unlock")
    }

    /** Same code the screens call: back up, change data, restore on top, and compare. */
    private fun backupAndRestoreRoundTrip() {
        val app = ctx as QayyidApp
        val ctl = BackupController(app)
        val store = app.store()
        val before = store.snapshot()
        val pw = "كلمة-سر-قوية-1".toCharArray()
        val rk = ctl.newRecoveryKey()
        val buf = java.io.ByteArrayOutputStream()
        val (sum, ok) = ctl.export({ buf }, pw, rk, { buf.toByteArray() })
        check(ok) { "backup did not verify" }
        check(sum.counts["ledger_entry"] == before.entries.size.toLong())
        // damage after the backup: one more debt
        val p = before.parties.first()
        store.addDebt(p.id, Side.RECEIVABLE, "YER", 99_900, null)
        check(app.store().snapshot().entries.size == before.entries.size + 1)
        // wrong secret is refused and changes nothing
        try { ctl.stage(buf.toByteArray(), Secret.Password("wrong-password".toCharArray())); error("accepted a wrong password") } catch (_: app.qayyid.backup.WrongSecretException) {}
        check(app.store().snapshot().entries.size == before.entries.size + 1)
        // restore with the recovery key
        val s = ctl.stage(buf.toByteArray(), Secret.Recovery(RecoveryKey.format(rk)))
        check(s.counts["ledger_entry"] == before.entries.size.toLong())
        ctl.commit()
        val after = app.store().snapshot()
        check(after.entries.size == before.entries.size) { "restore did not bring the old state back" }
        check(after.balance(p.id, Side.RECEIVABLE, "YER") == before.balance(p.id, Side.RECEIVABLE, "YER"))
    }
}
