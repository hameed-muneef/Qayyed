package app.qayyid.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.qayyid.QayyidApp
import app.qayyid.domain.RemindToday
import app.qayyid.ui.MainTab
import app.qayyid.ui.tabsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What one mode's settings may share with the other. Business keeps every pref name it always wrote (prefix ""), personal writes
 * under "p_", and the install-level settings (theme, PIN, box identity, rates, reminder switch) stay one value for the whole app.
 * [BUSINESS_KEYS] is the inventory of every pref name the app writes, taken from the source: the personal prefix must not be a
 * prefix of any of them, or a personal write would land on a business key.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ModeKeysTest {
    private lateinit var app: QayyidApp
    private lateinit var business: Prefs
    private lateinit var personal: Prefs

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        business = Prefs(app, Mode.BUSINESS)
        personal = Prefs(app, Mode.PERSONAL)
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun tearDown() {
        app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    companion object {
        /**
         * Every pref name the app writes without a mode prefix: the install-level settings plus the keys the old install already
         * has. Kept here by hand from Prefs.kt and BackupController.kt so the prefix proof is a test, not a promise.
         */
        val BUSINESS_KEYS = listOf(
            // install level: one PIN, one theme, one box identity, one set of rates, and the ONE reminder alarm's failure flag
            "mode", "theme", "secure_screen", "auto_lock", "biometric_on", "reminders_schedule_failed",
            "pin_hash", "pin_salt", "pin_len", "pin_fails", "pin_locked_until", "pin_wait_boot", "pin_wait_ms", "pin_wait_start",
            "box_id", "box_name", "box_device_id", "box_device_name", "box_seen_",
            "fx_base", "fx_rates_base", "fx_imported_v1", "fx_",
            // the marker that says the old install-wide cashbook switch has been moved into a book, once per install
            "cashbook_enabled_moved_v1",
            // per mode, written under the mode's prefix
            "rem_", "rem_time_", "wa_last_", "col_presets",
            // these three used to be install-level and are per book now: one book's diagnostics and one book's cashbook switch
            "write_failures", "startup_failures", "cashbook_enabled",
            "reminders_on", "remind_after_days", "auto_backup_on", "auto_backup_tree", "backup_prompt_seen", "auto_backup_last_at", "auto_backup_last_status", "auto_backup_shared_failed_at",
            "last_backup_at", "cashbook_staged_own", "cashbook_staged_kept", "cashbook_handoff_open",
            "cashbook_pending_unreadable", "cashbook_unreadable_told", "cashbook_pending_applied",
        )
    }

    @Test fun theCashbookSwitchBelongsToOneBookAndItsTabFollowsIt() {
        // The defect: the switch was one value for the install, so turning the cashbook off in the personal book hid the
        // business book's tab as well (and the other way round).
        business.cashbookEnabled = false
        assertFalse("the business book keeps the switch it was given", business.cashbookEnabled)
        assertTrue("the personal book still has its own cashbook", personal.cashbookEnabled)
        assertFalse("the business bar drops the tab", tabsFor(Mode.BUSINESS, business.cashbookEnabled).contains(MainTab.CASHBOOK))
        assertTrue("the personal bar keeps it", tabsFor(Mode.PERSONAL, personal.cashbookEnabled).contains(MainTab.CASHBOOK))
        // and the other way round, so neither book is the one that happens to work
        business.cashbookEnabled = true
        personal.cashbookEnabled = false
        assertTrue(tabsFor(Mode.BUSINESS, business.cashbookEnabled).contains(MainTab.CASHBOOK))
        assertFalse(tabsFor(Mode.PERSONAL, personal.cashbookEnabled).contains(MainTab.CASHBOOK))
        // switching books is what the merchant does next: the values survive the read the other book's bar makes
        assertEquals(true, business.cashbookEnabled)
        assertEquals(false, personal.cashbookEnabled)
    }

    @Test fun anOlderInstallsCashbookSwitchMovesIntoTheActiveBookOnce() {
        val sp = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)
        // What the previous build wrote: one value, for the whole install.
        sp.edit().putBoolean("cashbook_enabled", false).commit()
        personal.moveLegacyCashbookSwitch(Mode.PERSONAL)
        assertFalse("the book that was active at the upgrade inherits the value", personal.cashbookEnabled)
        assertTrue("the other book was never asked, so it keeps the default", business.cashbookEnabled)
        assertFalse("the install-wide key is gone", sp.contains("cashbook_enabled"))
        // A stale key that comes back (a prefs backup, a downgrade) must not overwrite a choice made since.
        sp.edit().putBoolean("cashbook_enabled", true).commit()
        personal.moveLegacyCashbookSwitch(Mode.PERSONAL)
        assertFalse("the switch is moved once, not on every launch", personal.cashbookEnabled)
        sp.edit().remove("cashbook_enabled").commit()
    }

    @Test fun oneWhatsappReminderMarksEveryCurrencyItNamedAndOnlyThose() {
        business.markWhatsappReminderCurrencies("party", listOf("YER" to 10_000L, "USD" to 2_000L), "2026-12-12")
        assertEquals("2026-12-12", business.lastWhatsappReminder("party|YER"))
        assertEquals("2026-12-12", business.lastWhatsappReminder("party|USD"))
        assertNull(business.lastWhatsappReminder("party|SAR"))
        assertNull(business.lastWhatsappReminder("another|USD"))
        assertNull(personal.lastWhatsappReminder("party|USD"))
    }

    @Test fun businessKeepsItsNamesAndPersonalIsPrefixed() {
        assertEquals("", Mode.BUSINESS.prefPrefix)
        assertEquals("p_", Mode.PERSONAL.prefPrefix)
        assertEquals("business", Mode.BUSINESS.key)
        assertEquals("personal", Mode.PERSONAL.key)
    }

    /**
     * The clash guard reads the SOURCE, not a hand-written list: every string literal the app passes to a SharedPreferences
     * get/put/remove is checked, so a key added tomorrow cannot slip past a list nobody updated.
     */
    @Test fun noPrefNameInTheSourceStartsWithThePersonalPrefix() {
        val files = java.io.File("src/main/kotlin").walkTopDown().filter { it.name.endsWith(".kt") }.toList()
        assertTrue("the source tree was not found from the test's working directory", files.size > 20)
        val call = Regex("""\b(?:get|put|remove)[A-Za-z]*\("([A-Za-z0-9_]+)"""")
        val names = files.flatMap { f -> call.findAll(f.readText()).map { it.groupValues[1] }.toList() }.toSet()
        // What this scan CANNOT see, and does not claim to: keys passed through k() or pk(), keys built by concatenation or interpolation,
        // anything in core:database or core:backup, and literals outside [A-Za-z0-9_]. It is a guard against a new hardcoded "p_" key, not
        // proof that every per-mode key goes through k().
        // "mode" is the one genuine direct literal a per-mode read uses (the mode pointer, read by QayyidApp.rawPrefs and by Prefs).
        assertTrue("the mode pointer must be visible to the scan", "mode" in names)
        // A canary, not a per-mode key: theme is install-level. It only proves the scan is reading real source and not an empty set.
        assertTrue("the canary literal 'theme' was not found; if it was renamed, pick another direct literal here (this proves the scan reads source, not an empty set)", "theme" in names)
        val clashing = names.filter { it.startsWith(Mode.PERSONAL.prefPrefix) }
        assertTrue("these pref names in the source start with the personal prefix: $clashing", clashing.isEmpty())
    }

    @Test fun thePersonalPrefixIsNotAPrefixOfAnyKeyTheAppWrites() {
        val clashing = BUSINESS_KEYS.filter { it.startsWith(Mode.PERSONAL.prefPrefix) }
        assertTrue("these business keys start with the personal prefix: $clashing", clashing.isEmpty())
        // every scoped key therefore lands on a different name in each mode: a business read can never see a personal value
        BUSINESS_KEYS.forEach { assertEquals(it, it, Mode.BUSINESS.prefPrefix + it) }
        BUSINESS_KEYS.forEach { assertTrue(it, Mode.PERSONAL.prefPrefix + it != Mode.BUSINESS.prefPrefix + it) }
    }

    @Test fun aPersonalSettingNeverWritesOrReadsTheBusinessKey() {
        business.autoBackupOn = true
        business.autoBackupTree = "content://business/tree"
        personal.autoBackupOn = false
        assertNull(personal.autoBackupTree)
        val all = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE).all
        assertEquals("true", all["auto_backup_on"].toString())
        assertEquals("content://business/tree", all["auto_backup_tree"])
        assertEquals("the personal switch was written under its own key", "false", all["p_auto_backup_on"].toString())
        assertNull(all["p_auto_backup_tree"]) // the personal mode has no folder of its own until the owner picks one
        // clearing one mode's reminder state leaves the other's alone
        business.setLastWhatsappReminder("party-1", "2026-12-01")
        personal.setLastWhatsappReminder("party-1", "2026-12-02")
        personal.clearReminderStates()
        assertEquals("2026-12-01", business.lastWhatsappReminder("party-1"))
        assertNull(personal.lastWhatsappReminder("party-1"))
    }

    // Changed by the owner's decision (Hameed, "خليها شغالة"): both modes default to reminders on. This test used to
    // assert the opposite for personal: a personal book starts quiet.
    @Test fun bothModesDefaultToRemindersOnAfterTheOwnersDecision() {
        assertEquals("business defaults to reminders on, as it always did", true, business.remindersOn)
        assertEquals("a personal book defaults to reminders on too, by the owner's decision", true, personal.remindersOn)
    }

    @Test fun aPersonalBookHasASaneReminderDayCountBeforeAnyoneSetsOne() {
        // The day count was unreachable while personal reminders were off; with them on it applies from the first personal reminder.
        assertEquals(RemindToday.DEFAULT_DAYS, personal.remindAfterDays)
        assertEquals(RemindToday.DEFAULT_DAYS, business.remindAfterDays)
        personal.remindAfterDays = -5
        assertEquals("a value below the clamp floor reads as the floor, not as a negative window", RemindToday.clampDays(-5), personal.remindAfterDays)
    }

    @Test fun installLevelSettingsAreOneValueForBothModes() {
        personal.theme = "dark"
        assertEquals("dark", business.theme)
        business.secureScreen = false
        assertFalse(personal.secureScreen)
        // the reminder switch is per mode now. A non-default pair both ways, so a setter that wrote nothing would fail this.
        business.remindersOn = false
        personal.remindersOn = true
        assertFalse(business.remindersOn)
        assertTrue(personal.remindersOn)
        personal.setFx("SAR", 2_000_000L, "2026-12-01", "YER")
        assertEquals(2_000_000L, business.fxRate("SAR", "YER"))
    }
}
