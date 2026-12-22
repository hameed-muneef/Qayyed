package app.qayyid.data

import android.content.Context
import android.util.Base64
import app.qayyid.QayyidApp
import app.qayyid.backup.Kdf
import app.qayyid.domain.LockoutStore
import app.qayyid.domain.PinLockout
import java.security.MessageDigest
import java.security.SecureRandom

/** Small app settings. No financial data here. */
class Prefs(app: QayyidApp, private val scope: Mode) { // no default: every caller names the mode, so a background read can never land in the active one
    /**
     * A key that belongs to one mode's data (reminder state, WhatsApp dates, column presets, scheduled-backup state). Business keeps
     * its old names, so an existing install reads what it always wrote; personal gets the mode prefix. One mode's restore or
     * reminder run can never read, clear or overwrite the other's.
     */
    private fun k(name: String) = scope.prefPrefix + name
    val sp = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)
    var theme: String get() = sp.getString("theme", "system") ?: "system"; set(v) { sp.edit().putString("theme", v).apply() }
    /** Hide the app content in the recents list and block screenshots (SR-1). On by default. */
    var secureScreen: Boolean get() = sp.getBoolean("secure_screen", true); set(v) { sp.edit().putBoolean("secure_screen", v).apply() }
    /**
     * Display-only exchange rates (integer scaled 10^6) and the date they were set. Never touches the ledger.
     * Rates are "1 <cur> = x <base>", so they are stored together with the base they were set against (fx_rates_base):
     * a rate is returned only when that base is the one asked for. A mismatch reads as "no rate", never as a wrong number.
     */
    /**
     * The last ten failed writes of THIS book, newest first: kind, time, exception class and its stable code, one per line.
     * Kept so a failure can be looked at later without a network and without the merchant's data: no exception message and no
     * value ever reaches it ([WriteFailure.codeOf] says why), which is also why the file it lives in may stay unencrypted.
     * Per book (through [k]), because the two books fail apart and one book's diagnostics are not the other's.
     */
    val writeFailures: List<String>
        get() = sp.getString(k("write_failures"), "").orEmpty().split("\n").filter { it.isNotBlank() }
    fun recordWriteFailure(t: Throwable, at: Long = System.currentTimeMillis()) {
        val next = WriteFailure.appended(writeFailures, WriteFailure.logLine(t, at))
        sp.edit().putString(k("write_failures"), next.joinToString("\n")).apply()
    }

    /**
     * Forgotten once a write lands again. The ring is diagnostics and stays readable until then; the notice on Home is about the
     * present, and a sentence saying a save was refused when the last save worked is the same lie as a notice about a read that
     * now works.
     */
    fun clearWriteFailures() {
        sp.edit().remove(k("write_failures")).apply()
    }

    /**
     * A write that reached the book but whose screen may never hear the result: an activity recreation cancels the
     * coroutine after the row is committed inside the IO hop, before the success callback runs. The screen marks its own
     * draft id the moment the write returns, and reads it back on the next composition, so a restored form cannot save
     * the same amount a second time as a new entry. Process death clears nothing: the marker is durable on purpose.
     */
    /** Written synchronously: the mark has to be on disk before the process can die, and the result is checked. */
    fun markSaveLanded(id: String): Boolean = sp.edit().putString(k("save_landed_" + id), "1").commit()
    fun saveLanded(id: String): Boolean = sp.getString(k("save_landed_" + id), null) != null
    fun forgetSaveLanded(id: String) { sp.edit().remove(k("save_landed_" + id)).apply() }

    /** The last ten startup failures of THIS book (licence, reminders, nightly backup), newest first, same shape as [writeFailures], and a line that repeats the newest one apart from its time is not added. */
    val startupFailures: List<String>
        get() = sp.getString(k("startup_failures"), "").orEmpty().split("\n").filter { it.isNotBlank() }
    fun recordStartupFailure(line: String) {
        val next = WriteFailure.appended(startupFailures, line)
        sp.edit().putString(k("startup_failures"), next.joinToString("\n")).apply()
    }

    /**
     * A file this book owns could not be read at launch, tagged so it can be told apart from everything else the ring holds.
     *
     * The ring is not only startup reads: restores, exports, reminders, mode switches and scheduled backups all write into it, and
     * QayyidApp deliberately writes a Personal-book event into the Business ring. Rendering its newest line would tell a merchant
     * his file could not be read when what happened was an export (audit, 20 Dec 2026). The tag is the first word, before the time,
     * so WriteFailure.appended still recognises a repeat of the same failure across launches.
     */
    fun recordStartupReadFailure(kind: String) {
        recordStartupFailure(READ_TAG + System.currentTimeMillis() + " " + kind)
    }

    /** The newest startup READ failure this book recorded, or null. The kind is the word after the time. */
    val startupReadFailure: String?
        get() = startupFailures.firstOrNull { it.startsWith(READ_TAG) }

    /** Forgotten once the file reads again: a notice about a read that now works is a lie about the present. */
    fun clearStartupReadFailures() {
        val kept = startupFailures.filterNot { it.startsWith(READ_TAG) }
        sp.edit().putString(k("startup_failures"), kept.joinToString("\n")).apply()
    }

    private fun isFxKey(k: String) = k.startsWith("fx_") && k != "fx_base" && k != "fx_rates_base"
    fun fxRate(cur: String, base: String): Long? =
        if (sp.getString("fx_rates_base", null).let { it != null && it != base }) null else sp.getLong("fx_$cur", 0L).takeIf { it > 0 }
    /** The base currency the user picked, or null for the country default. */
    var chosenBase: String? get() = sp.getString("fx_base", null); set(v) { sp.edit().apply { if (v == null) remove("fx_base") else putString("fx_base", v) }.apply() }
    /** Changes the base and recomputes the stored rates (BaseCurrency.ratesAfterBaseChange). Rates that cannot be derived are removed. */
    fun changeBase(old: String, new: String, currencies: Collection<String>) {
        val rates = HashMap<String, Long>(); val dates = HashMap<String, String?>()
        for ((k, v) in sp.all) if (isFxKey(k) && !k.startsWith("fx_date_") && v is Long && v > 0) { val c = k.removePrefix("fx_"); rates[c] = v; dates[c] = fxDate(c) }
        val stored = sp.getString("fx_rates_base", null)
        val after = if (stored != null && stored != old) emptyMap() // rates belong to some other base: nothing can be derived safely
                    else app.qayyid.domain.BaseCurrency.ratesAfterBaseChange(old, new, rates)
        val e = sp.edit()
        sp.all.keys.filter(::isFxKey).forEach { e.remove(it) } // every stale fx_ and fx_date_ key, not only the listed currencies
        val today = java.time.LocalDate.now().toString()
        for ((c, r) in after) {
            // A derived rate is as old as the older of its two sources (the rate itself and the new base's rate).
            val d = listOfNotNull(dates[c], dates[new]).minOrNull() ?: today
            e.putLong("fx_$c", r); e.putString("fx_date_$c", d)
        }
        e.putString("fx_base", new).putString("fx_rates_base", new).apply()
    }
    fun fxDate(cur: String): String? = sp.getString("fx_date_$cur", null)
    /** Every rate still held in prefs, for the one-time move into the book. */
    fun allFxRates(): Map<String, Long> {
        val out = HashMap<String, Long>()
        for ((k, v) in sp.all) if (isFxKey(k) && !k.startsWith("fx_date_") && v is Long && v > 0L) out[k.removePrefix("fx_")] = v
        return out
    }
    fun allFxDates(): Map<String, String> = allFxRates().keys.associateWith { fxDate(it) ?: "" }
    /** The base those prefs rates belong to, or null when none was recorded. */
    val fxBaseRaw: String? get() = sp.getString("fx_rates_base", null) ?: sp.getString("fx_base", null)
    /**
     * Whether the old prefs rates have already been moved into the book. This flag lives in PREFS, never in the database:
     * a restore replaces the database, so a flag stored there would be wiped and stale prefs rates would be imported into
     * the restored book, possibly against a different base. That is exactly the defect this whole change exists to fix.
     */
    var fxImported: Boolean get() = sp.getBoolean("fx_imported_v1", false); set(v) { sp.edit().putBoolean("fx_imported_v1", v).apply() }
    /** Clears every fx rate key once the rates have been moved into the book (the import flag is not an fx_ rate key). */
    fun clearFx() { val e = sp.edit(); sp.all.keys.filter { it.startsWith("fx_") && it != "fx_imported_v1" }.forEach { e.remove(it) }; e.apply() }
    fun setFx(cur: String, scaled: Long, date: String, base: String) {
        val e = sp.edit()
        if (sp.getString("fx_rates_base", null).let { it != null && it != base }) sp.all.keys.filter(::isFxKey).forEach { e.remove(it) }
        e.putString("fx_rates_base", base).putLong("fx_$cur", scaled).putString("fx_date_$cur", date).apply()
    }
    /** Collection reminders on or off. Default on (assumption); on Android 13+ the system also asks for notification permission. */
    // The reminder switch, the days and the schedule failure are PER MODE: the two books are independent, and an owner
    // who wants no personal reminders must not have to turn off business ones. Business keeps its old names; personal defaults to OFF,
    // because a personal book that starts sending reminders the owner never asked for is worse than one that starts quiet.
    /**
     * ON in both modes. The owner's decision (Hameed, "خليها شغالة"), which overrides the recommendation that a personal
     * book starts quiet: a personal book that exists gets the same daily reminder the business book has, under its own switch and its own
     * notification, and the owner can turn it off in Settings like any other switch.
     */
    var remindersOn: Boolean get() = sp.getBoolean(k("reminders_on"), true); set(v) { sp.edit().putBoolean(k("reminders_on"), v).apply() }
    /** True when the last startup attempt to schedule the reminders failed; the next successful attempt clears it. */
    // INSTALL-LEVEL on purpose: Reminders.schedule arms ONE alarm for both modes, so failing to arm it is a property of that one alarm,
    // not of a book. The screen shows the warning in a mode only when that mode's reminders are on. Do not make this per mode again.
    var remindersScheduleFailed: Boolean get() = sp.getBoolean("reminders_schedule_failed", false); set(v) { sp.edit().putBoolean("reminders_schedule_failed", v).apply() }
    /**
     * The two keys the Settings reminder row reads: this mode's on/off, and the install-level scheduling result. A listener on the shared
     * prefs file uses it to ignore every other write, so a settings change elsewhere does not re-read this row.
     */
    fun isReminderRowKey(name: String) = name == "reminders_schedule_failed" || name == k("reminders_on")
    fun reminderState(key: String): app.qayyid.domain.CollectionReminders.ReminderState = app.qayyid.domain.CollectionReminders.ReminderState(
        lastRemindedAt = sp.getString(k("rem_last_$key"), null), snoozedUntil = sp.getString(k("rem_snooze_$key"), null),
        dismissed = sp.getBoolean(k("rem_dismiss_$key"), false), intervalDays = sp.getInt(k("rem_interval_$key"), 0).takeIf { it > 0 },
        dayOfWeek = sp.getInt(k("rem_day_$key"), 0).takeIf { it in 1..7 },
        timeOfDay = sp.getString(k("rem_time_$key"), null)?.takeIf { it.matches(Regex("\\d{2}:\\d{2}")) })
    /**
     * Stores several accounts' reminder states in one write. A run that reminded five accounts marks all five or none,
     * so a kill between two accounts can no longer leave the rest to be reminded again the same day.
     */
    fun saveReminderStates(states: Map<String, app.qayyid.domain.CollectionReminders.ReminderState>) {
        if (states.isEmpty()) return
        val e = sp.edit()
        for ((key, st) in states) putReminderState(e, key, st)
        e.apply()
    }

    /** Stores one account's whole reminder state (interval, snooze, dismissed, last reminded); null fields are removed. */
    fun saveReminderState(key: String, st: app.qayyid.domain.CollectionReminders.ReminderState) {
        val e = sp.edit()
        putReminderState(e, key, st)
        e.apply()
    }

    private fun putReminderState(e: android.content.SharedPreferences.Editor, key: String, st: app.qayyid.domain.CollectionReminders.ReminderState) {
        st.lastRemindedAt.let { v -> if (v != null) e.putString(k("rem_last_$key"), v) else e.remove(k("rem_last_$key")) }
        st.snoozedUntil.let { v -> if (v != null) e.putString(k("rem_snooze_$key"), v) else e.remove(k("rem_snooze_$key")) }
        if (st.dismissed) e.putBoolean(k("rem_dismiss_$key"), true) else e.remove(k("rem_dismiss_$key"))
        st.intervalDays.let { v -> if (v != null) e.putInt(k("rem_interval_$key"), v) else e.remove(k("rem_interval_$key")) }
        st.dayOfWeek.let { v -> if (v != null) e.putInt(k("rem_day_$key"), v) else e.remove(k("rem_day_$key")) }
        st.timeOfDay.let { v -> if (v != null) e.putString(k("rem_time_$key"), v) else e.remove(k("rem_time_$key")) }
    }

    /** The merchant's reminder day and time for one account; null day means any day, null time means the default. */
    fun setReminderSchedule(key: String, dayOfWeek: Int?, timeOfDay: String?) =
        saveReminderState(key, reminderState(key).copy(dayOfWeek = dayOfWeek, timeOfDay = timeOfDay))
    /** Saved collection filters, each "name|encoded filter", newest last. A preset is a shortcut, never data. */
    fun collectionPresets(): List<Pair<String, String>> =
        (sp.getString(k("col_presets"), "") ?: "").split('\n').filter { it.isNotBlank() }.mapNotNull { line ->
            val i = line.indexOf('|')
            if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
        }

    /** Saves a preset, replacing one of the same name; the list keeps at most 12 so the tile stays usable. */
    fun saveCollectionPreset(name: String, encoded: String) {
        val clean = name.trim().take(24)
        if (clean.isEmpty()) return
        val kept = collectionPresets().filterNot { it.first == clean } + (clean to encoded)
        sp.edit().putString(k("col_presets"), kept.takeLast(12).joinToString("\n") { it.first + "|" + it.second }).apply()
    }

    fun removeCollectionPreset(name: String) {
        val kept = collectionPresets().filterNot { it.first == name }
        sp.edit().putString(k("col_presets"), kept.joinToString("\n") { it.first + "|" + it.second }).apply()
    }

    /** Every time of day a reminder can fire at: the default plus each account's own time. Read from prefs, no database. */
    fun reminderTimes(): List<String> {
        val times = sp.all.keys.filter { it.startsWith(k("rem_time_")) }.mapNotNull { sp.getString(it, null) }
        return (times + app.qayyid.domain.CollectionReminders.FIRE_TIME_LOCAL).distinct().sorted()
    }
    /** The settings holder over the stored state of [keys] plus the master switch. */
    fun reminderSettings(keys: Collection<String>) = app.qayyid.domain.ReminderSettings(remindersOn, keys.associateWith(::reminderState))
    /** Forgets every per-account reminder state (snooze, dismissed, interval, last reminded). Used after a restore: the keys belong to the old data. */
    fun clearReminderStates() { val e = sp.edit(); sp.all.keys.filter { it.startsWith(k("rem_")) || it.startsWith(k("wa_last_")) }.forEach { e.remove(it) }; e.apply() }
    fun setLastReminded(key: String, date: String) { sp.edit().putString(k("rem_last_$key"), date).remove(k("rem_snooze_$key")).apply() }
    /** Days after which an open debt shows in "who do I remind today". Owner: 30 by default, changeable in settings. */
    var remindAfterDays: Int get() = app.qayyid.domain.RemindToday.clampDays(sp.getInt(k("remind_after_days"), app.qayyid.domain.RemindToday.DEFAULT_DAYS)); set(v) { sp.edit().putInt(k("remind_after_days"), app.qayyid.domain.RemindToday.clampDays(v)).apply() }
    /** The date WhatsApp was last opened for a reminder to this customer and currency. We cannot know whether the user pressed send. */
    fun lastWhatsappReminder(key: String): String? = sp.getString(k("wa_last_$key"), null)
    fun setLastWhatsappReminder(key: String, date: String) { sp.edit().putString(k("wa_last_$key"), date).apply() }
    fun markWhatsappReminderCurrencies(partyId: String, amounts: List<Pair<String, Long>>, date: String) {
        val edit = sp.edit()
        amounts.forEach { (currency, _) -> edit.putString(k("wa_last_${partyId}|$currency"), date) }
        edit.apply()
    }
    /** Fingerprint unlock on top of the PIN. Off by default; only the user's own switch turns it on. Not a key and not a secret. */
    var biometricOn: Boolean get() = sp.getBoolean("biometric_on", false); set(v) { sp.edit().putBoolean("biometric_on", v).apply() }
    /** Seconds in the background before the app locks again. Default 60 is my assumption, not an owner decision. */
    var autoLockSeconds: Int get() = sp.getInt("auto_lock", 60); set(v) { sp.edit().putInt("auto_lock", v).apply() }
    /**
     * The active mode. Absent means business (an install made before modes existed). Written LAST in a switch, after the target mode
     * opened (see the switch order in the design): a failed open never leaves this pointing at a mode that is not loaded.
     */
    var mode: Mode get() = Mode.fromKey(sp.getString("mode", null)); set(v) { sp.edit().putString("mode", v.key).commit() }
    /** Income & Expenses Cashbook module. Enabled by default and toggleable in Settings. */
    /**
     * ON by default, and PER BOOK (through [k]): the cashbook is one book's own screen, its own file and its own rows, so a
     * merchant who turns it off in one book must not lose the other book's tab. An older build wrote one value for the whole
     * install under the plain key; [moveLegacyCashbookSwitch] moves that value into the book that was active at the upgrade.
     */
    var cashbookEnabled: Boolean get() = sp.getBoolean(k("cashbook_enabled"), true); set(v) { sp.edit().putBoolean(k("cashbook_enabled"), v).apply() }

    /**
     * Moves the one install-wide cashbook switch an older build wrote into the book that is active at the upgrade, then drops it.
     *
     * The book that was active is the book whose Settings screen the merchant was looking at when he set it, so that is the book
     * the value belongs to; the other book keeps the default until he chooses there. The marker is install-level and is written in
     * the same edit as the value, so a second launch cannot move a stale value a second time - and a stale key that comes back (a
     * prefs backup, a downgrade) cannot overwrite a choice the merchant has made since.
     */
    fun moveLegacyCashbookSwitch(active: Mode) {
        if (sp.getBoolean(CASHBOOK_SWITCH_MOVED, false)) return
        val editor = sp.edit()
        if (sp.contains(LEGACY_CASHBOOK_ENABLED)) {
            editor.putBoolean(active.prefPrefix + LEGACY_CASHBOOK_ENABLED, sp.getBoolean(LEGACY_CASHBOOK_ENABLED, true))
        }
        editor.remove(LEGACY_CASHBOOK_ENABLED).putBoolean(CASHBOOK_SWITCH_MOVED, true)
        // The two failure buffers used to be install-wide and carried the exception's own message. A book that upgrades can still hold
        // those lines, so they go at the same moment the switch moves: the promise that the buffers hold no message text has to cover the
        // text an older build already wrote.
        editor.remove("write_failures").remove("startup_failures")
        editor.apply()
    }
    /**
     * Nightly automatic backup. Off by default: it writes copies of the whole book outside the app's own storage,
     * so only the user's own switch turns it on (my assumption, not an owner decision).
     */
    /**
     * True once the owner has answered THIS mode's first-entry backup prompt, either way. Per mode: each book asks once, and the words come
     * from the mode (the personal ones where they exist, the shared backupTitle/backupIntro/neverBackedUp otherwise). "لاحقًا" sets it too,
     * so the prompt never returns.
     */
    var backupPromptSeen: Boolean get() = sp.getBoolean(k("backup_prompt_seen"), false); set(v) { sp.edit().putBoolean(k("backup_prompt_seen"), v).apply() }

    var autoBackupOn: Boolean get() = sp.getBoolean(k("auto_backup_on"), false); set(v) { sp.edit().putBoolean(k("auto_backup_on"), v).apply() }
    /** The SAF folder the user picked once for automatic backups (permission persisted), or null for the app-private fallback. */
    var autoBackupTree: String? get() = sp.getString(k("auto_backup_tree"), null); set(v) { sp.edit().apply { if (v == null) remove(k("auto_backup_tree")) else putString(k("auto_backup_tree"), v) }.apply() }
    /** When the last automatic backup succeeded (epoch millis), 0 = never. */
    var autoBackupLastAt: Long get() = sp.getLong(k("auto_backup_last_at"), 0L); set(v) { sp.edit().putLong(k("auto_backup_last_at"), v).apply() }
    /** How the last automatic run ended: ScheduledBackup.STATUS_*. Null = never ran. */
    var autoBackupLastStatus: String? get() = sp.getString(k("auto_backup_last_status"), null); set(v) { sp.edit().apply { if (v == null) remove(k("auto_backup_last_status")) else putString(k("auto_backup_last_status"), v) }.apply() }
    /**
     * Sticky marker: when the copy to the user-picked shared folder FIRST failed (epoch millis), 0 = no outstanding
     * failure. Set when a picked folder cannot be written, kept while the failure stands (a fallback copy in app
     * storage never clears it), and cleared only by a successful shared-folder write - so a one-night folder problem
     * stays visible on the settings screen until it is actually fixed (peer's condition on the fallback).
     */
    var autoBackupSharedFailedAt: Long get() = sp.getLong(k("auto_backup_shared_failed_at"), 0L); set(v) { sp.edit().putLong(k("auto_backup_shared_failed_at"), v).apply() }
    /**
     * When the last automatic run carried the ledger and the cashbook but NOT the budgets, because the budgets file would not open
     * (epoch millis), 0 = the last run carried them or never ran. The run is a success: the missing part is said on the screen, not
     * turned into a failure that would hide the copy that was made.
     */
    var autoBackupBudgetsOmittedAt: Long get() = sp.getLong(k("auto_backup_budgets_omitted_at"), 0L); set(v) { sp.edit().putLong(k("auto_backup_budgets_omitted_at"), v).apply() }
    // ---- shared box: which box this book belongs to, and who this phone is inside it. Ids and names only. ----
    /** The box this book is in, or null when the book is on this phone alone. */
    // Written with commit(), not apply(): the box row is already in the book when this line runs, and a phone whose identity is
    // lost to a kill in between reads as "not in a box" while the row sits there. The write is tiny and happens only when a box is
    // created, joined or left.
    var boxId: String? get() = sp.getString("box_id", null)
        set(v) {
            val e = sp.edit()
            if (v == null) e.remove("box_id") else e.putString("box_id", v)
            // commit() says whether the value reached the disk. A false here is a storage failure, not a quiet nothing: the
            // session keeps the value in memory, so the box screen looks right, and the identity can be gone after a restart.
            if (!e.commit()) recordWriteFailure(WriteFailure.PrefsCommitFailed("box_id"))
        }
    var boxName: String get() = sp.getString("box_name", "") ?: ""
        set(v) { if (!sp.edit().putString("box_name", v).commit()) recordWriteFailure(WriteFailure.PrefsCommitFailed("box_name")) }
    /**
     * This phone's id inside the box, made once and kept. It is what breaks a tie when two phones changed the same row at
     * the same instant, so it must not change while the box exists: a new id would look like a third phone to everyone
     * else. It is also what the others know this phone by, so two readers at first use must not each make one: the id
     * that lost the write could already be in a file another phone had received. OnceId takes a lock and makes it once.
     */
    val boxDeviceId: String
        get() = OnceId.get(
            read = { sp.getString("box_device_id", null) },
            save = { v -> sp.edit().putString("box_device_id", v).apply() },
            generate = { java.util.UUID.randomUUID().toString().replace("-", "").take(12) },
        )
    /** What the other phones call this one. Defaults to the phone's own model name. */
    var boxDeviceName: String get() = sp.getString("box_device_name", "") ?: ""; set(v) { sp.edit().putString("box_device_name", v).apply() }
    /**
     * The last file this phone received from each member, device id to ISO date. Only what arrived here: the app cannot
     * know what another phone sent, and the members list must never suggest otherwise.
     */
    fun boxMemberSeen(deviceId: String, name: String, date: String) { sp.edit().putString("box_seen_$deviceId", name + "|" + date).apply() }
    /**
     * The days this phone handed to WhatsApp for [boxId], ISO dates. "Handed off" only: the app cannot know the other phone
     * received it. Keyed by the box so joining another box does not inherit the old one's days.
     */
    fun boxSentDays(boxId: String): Set<String> = sp.getStringSet("box_sent_$boxId", emptySet())?.toSet() ?: emptySet()

    /** Every box the settings still hold days for, from before the record moved into the book (schema 7). */
    fun boxSentDaysByBox(): Map<String, Set<String>> =
        sp.all.filterKeys { it.startsWith("box_sent_") }
            .mapNotNull { (k, v) -> @Suppress("UNCHECKED_CAST") (v as? Set<String>)?.let { k.removePrefix("box_sent_") to it } }
            .toMap()

    /** Drops one box's old setting once its days are safely in the book. */
    fun forgetBoxSentDays(boxId: String) { sp.edit().remove("box_sent_$boxId").apply() }
    fun boxDaySent(boxId: String, day: String) { sp.edit().putStringSet("box_sent_$boxId", boxSentDays(boxId) + day).apply() }
    fun boxMembersSeen(): Map<String, String> =
        sp.all.filterKeys { it.startsWith("box_seen_") }.mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("box_seen_") to it } }.toMap()

    private companion object {
        /** The first word of a startup READ failure, before its time, so a repeat across launches still dedupes. */
        const val READ_TAG = "READFILE "
        /** The install-wide cashbook key older builds wrote, and the marker that says it has been moved into a book. */
        const val LEGACY_CASHBOOK_ENABLED = "cashbook_enabled"
        const val CASHBOOK_SWITCH_MOVED = "cashbook_enabled_moved_v1"
    }
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val attemptsBeforeDelay: Int) : PinResult
    /** [remainingMs] is the wait left on a monotonic clock, not a wall-clock time. */
    data class Locked(val remainingMs: Long) : PinResult
}

/**
 * PIN lock (SR-1, SR-2 partly). The PIN is stored only as a salted PBKDF2 hash, never used as an encryption key,
 * compared in constant time. Not done yet: a Keystore pepper on top of the hash.
 * Throttling (my assumption, not an owner decision): 5 wrong tries, then a wait of 30 s that doubles with every further
 * wrong try, up to 15 minutes. The wait is counted on the monotonic clock (see [PinLockout]); the wall clock is not used.
 * The hash, salt and length keys are unchanged.
 */
class PinManager(
    private val prefs: Prefs, private val iterations: Int = 100_000,
    elapsed: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    // No default on purpose: a PinManager built without the boot count loses the reboot protection silently, so every
    // construction site has to say where the count comes from.
    bootId: () -> Long,
    private val wallNow: () -> Long = { System.currentTimeMillis() },
) : app.qayyid.domain.PinReset.Pin {
    private val sp = prefs.sp
    private val lockout = PinLockout(object : LockoutStore {
        override var fails: Int get() = sp.getInt("pin_fails", 0); set(v) { sp.edit().putInt("pin_fails", v).apply() }
        override var waitMs: Long get() = sp.getLong("pin_wait_ms", 0L); set(v) { sp.edit().putLong("pin_wait_ms", v).apply() }
        override var startedAt: Long get() = sp.getLong("pin_wait_start", 0L); set(v) { sp.edit().putLong("pin_wait_start", v).apply() }
        override var bootId: Long get() = sp.getLong("pin_wait_boot", 0L); set(v) { sp.edit().putLong("pin_wait_boot", v).apply() }
    }, elapsed, bootId).also { lo ->
        // old builds kept a wall-clock "locked until"; carry a running wait over once, then drop that field
        val legacy = sp.getLong("pin_locked_until", 0L)
        if (legacy != 0L) { lo.migrateLegacy(legacy, wallNow()); sp.edit().remove("pin_locked_until").apply() }
    }
    override val hasPin: Boolean get() = sp.contains("pin_hash")
    val length: Int get() = sp.getInt("pin_len", 6)

    fun set(pin: String) {
        require(pin.length == 4 || pin.length == 6)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit().putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", Base64.encodeToString(Kdf.pbkdf2(pin.toByteArray(), salt, iterations), Base64.NO_WRAP))
            .putInt("pin_len", pin.length).apply()
        lockout.reset()
    }

    /**
     * Removes the PIN and the wait that belonged to it. This is the only thing the forgotten-PIN reset does to the app:
     * see [app.qayyid.domain.PinReset], which reaches nothing else.
     */
    override fun clear() { sp.edit().remove("pin_hash").remove("pin_salt").remove("pin_len").apply(); lockout.reset() }

    /** Milliseconds the user still has to wait, 0 when a try is allowed. */
    fun lockRemainingMs(): Long = lockout.remainingMs()

    fun verify(pin: String): PinResult {
        lockout.remainingMs().let { if (it > 0) return PinResult.Locked(it) }
        val salt = Base64.decode(sp.getString("pin_salt", "") ?: "", Base64.NO_WRAP)
        val want = Base64.decode(sp.getString("pin_hash", "") ?: "", Base64.NO_WRAP)
        val got = Kdf.pbkdf2(pin.toByteArray(), salt, iterations)
        if (MessageDigest.isEqual(want, got)) { lockout.reset(); return PinResult.Ok }
        return when (val o = lockout.recordWrong()) {
            is PinLockout.Outcome.Wrong -> PinResult.Wrong(o.triesLeft)
            is PinLockout.Outcome.Locked -> PinResult.Locked(o.remainingMs)
        }
    }
}
