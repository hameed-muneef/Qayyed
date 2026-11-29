package app.qayyid.data

import android.content.Context
import android.util.Base64
import app.qayyid.QayyidApp
import app.qayyid.backup.Kdf
import java.security.MessageDigest
import java.security.SecureRandom

/** Small app settings. No financial data here. */
class Prefs(app: QayyidApp) {
    val sp = app.getSharedPreferences("qayyid_prefs", Context.MODE_PRIVATE)
    var theme: String get() = sp.getString("theme", "system") ?: "system"; set(v) { sp.edit().putString("theme", v).apply() }
    /** Hide the app content in the recents list and block screenshots (SR-1). On by default. */
    var secureScreen: Boolean get() = sp.getBoolean("secure_screen", true); set(v) { sp.edit().putBoolean("secure_screen", v).apply() }
    /** Display-only exchange rates (integer scaled 10^6) and the date they were set. Never touches the ledger. */
    fun fxRate(cur: String): Long? = sp.getLong("fx_$cur", 0L).takeIf { it > 0 }
    /** The base currency the user picked, or null for the country default. */
    var chosenBase: String? get() = sp.getString("fx_base", null); set(v) { sp.edit().apply { if (v == null) remove("fx_base") else putString("fx_base", v) }.apply() }
    /** Changes the base and recomputes the stored rates (BaseCurrency.ratesAfterBaseChange). Rates that cannot be derived are removed. */
    fun changeBase(old: String, new: String, currencies: Collection<String>) {
        val rates = currencies.mapNotNull { c -> fxRate(c)?.let { c to it } }.toMap()
        val dates = currencies.associateWith { fxDate(it) }
        val after = app.qayyid.domain.BaseCurrency.ratesAfterBaseChange(old, new, rates)
        val e = sp.edit()
        for (c in (currencies + old + new).distinct()) { e.remove("fx_$c"); e.remove("fx_date_$c") }
        val today = java.time.LocalDate.now().toString()
        for ((c, r) in after) { e.putLong("fx_$c", r); e.putString("fx_date_$c", dates[c] ?: dates[new] ?: today) }
        e.putString("fx_base", new).apply()
    }
    fun fxDate(cur: String): String? = sp.getString("fx_date_$cur", null)
    fun setFx(cur: String, scaled: Long, date: String) { sp.edit().putLong("fx_$cur", scaled).putString("fx_date_$cur", date).apply() }
    /** Collection reminders on or off. Default on (assumption); on Android 13+ the system also asks for notification permission. */
    var remindersOn: Boolean get() = sp.getBoolean("reminders_on", true); set(v) { sp.edit().putBoolean("reminders_on", v).apply() }
    fun reminderState(key: String): app.qayyid.domain.CollectionReminders.ReminderState = app.qayyid.domain.CollectionReminders.ReminderState(
        lastRemindedAt = sp.getString("rem_last_$key", null), snoozedUntil = sp.getString("rem_snooze_$key", null),
        dismissed = sp.getBoolean("rem_dismiss_$key", false), intervalDays = sp.getInt("rem_interval_$key", 0).takeIf { it > 0 })
    /** Stores one account's whole reminder state (interval, snooze, dismissed, last reminded); null fields are removed. */
    fun saveReminderState(key: String, st: app.qayyid.domain.CollectionReminders.ReminderState) {
        val e = sp.edit()
        if (st.lastRemindedAt != null) e.putString("rem_last_$key", st.lastRemindedAt) else e.remove("rem_last_$key")
        if (st.snoozedUntil != null) e.putString("rem_snooze_$key", st.snoozedUntil) else e.remove("rem_snooze_$key")
        if (st.dismissed) e.putBoolean("rem_dismiss_$key", true) else e.remove("rem_dismiss_$key")
        if (st.intervalDays != null) e.putInt("rem_interval_$key", st.intervalDays) else e.remove("rem_interval_$key")
        e.apply()
    }
    /** The settings holder over the stored state of [keys] plus the master switch. */
    fun reminderSettings(keys: Collection<String>) = app.qayyid.domain.ReminderSettings(remindersOn, keys.associateWith(::reminderState))
    /** Forgets every per-account reminder state (snooze, dismissed, interval, last reminded). Used after a restore: the keys belong to the old data. */
    fun clearReminderStates() { val e = sp.edit(); sp.all.keys.filter { it.startsWith("rem_") }.forEach { e.remove(it) }; e.apply() }
    fun setLastReminded(key: String, date: String) { sp.edit().putString("rem_last_$key", date).remove("rem_snooze_$key").apply() }
    /** Seconds in the background before the app locks again. Default 60 is my assumption, not an owner decision. */
    var autoLockSeconds: Int get() = sp.getInt("auto_lock", 60); set(v) { sp.edit().putInt("auto_lock", v).apply() }
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val attemptsBeforeDelay: Int) : PinResult
    data class Locked(val untilMs: Long) : PinResult
}

/**
 * PIN lock (SR-1, SR-2 partly). The PIN is stored only as a salted PBKDF2 hash, never used as an encryption key,
 * compared in constant time. Not done yet: a Keystore pepper on top of the hash.
 * Throttling (my assumption, not an owner decision): 5 wrong tries, then a wait of 30 s that doubles with every further
 * wrong try, up to 15 minutes.
 */
class PinManager(private val prefs: Prefs, private val iterations: Int = 100_000, private val now: () -> Long = { System.currentTimeMillis() }) {
    private val sp = prefs.sp
    val hasPin: Boolean get() = sp.contains("pin_hash")
    val length: Int get() = sp.getInt("pin_len", 6)

    fun set(pin: String) {
        require(pin.length == 4 || pin.length == 6)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit().putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pin_hash", Base64.encodeToString(Kdf.pbkdf2(pin.toByteArray(), salt, iterations), Base64.NO_WRAP))
            .putInt("pin_len", pin.length).putInt("pin_fails", 0).putLong("pin_locked_until", 0).apply()
    }

    fun clear() { sp.edit().remove("pin_hash").remove("pin_salt").remove("pin_len").putInt("pin_fails", 0).putLong("pin_locked_until", 0).apply() }

    fun lockedUntil(): Long = sp.getLong("pin_locked_until", 0).takeIf { it > now() } ?: 0L

    fun verify(pin: String): PinResult {
        lockedUntil().let { if (it > 0) return PinResult.Locked(it) }
        val salt = Base64.decode(sp.getString("pin_salt", "") ?: "", Base64.NO_WRAP)
        val want = Base64.decode(sp.getString("pin_hash", "") ?: "", Base64.NO_WRAP)
        val got = Kdf.pbkdf2(pin.toByteArray(), salt, iterations)
        if (MessageDigest.isEqual(want, got)) { sp.edit().putInt("pin_fails", 0).putLong("pin_locked_until", 0).apply(); return PinResult.Ok }
        val fails = sp.getInt("pin_fails", 0) + 1
        val e = sp.edit().putInt("pin_fails", fails)
        if (fails >= 5) {
            val wait = minOf(30_000L shl (fails - 5).coerceAtMost(5), 900_000L)
            val until = now() + wait
            e.putLong("pin_locked_until", until).apply(); return PinResult.Locked(until)
        }
        e.apply(); return PinResult.Wrong(5 - fails)
    }
}
