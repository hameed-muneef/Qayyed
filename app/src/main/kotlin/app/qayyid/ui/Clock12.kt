package app.qayyid.ui

import java.time.LocalTime

/**
 * The one place a time is turned into words for the merchant: 12-hour with ص/م, never "14:30".
 *
 * Forced, not left to the phone's locale. A merchant's phone set to English would otherwise show "3:05 PM" beside Arabic
 * text, and a phone set to a 24-hour locale would show "15:05": the app decides this, so every screen reads the same way
 * on every phone.
 *
 * Stored times stay as they are ("HH:mm" in prefs and the database). This is display only, plus reading back what the
 * merchant types.
 */
object Clock12 {
    const val AM = "ص"
    const val PM = "م"

    /** "3:05 م", "12:00 ص", "12:30 م". No leading zero on the hour, always two digits on the minute. */
    fun format(time: LocalTime): String = format(time.hour, time.minute)

    fun format(hour: Int, minute: Int): String {
        require(hour in 0..23 && minute in 0..59) { "not a time: $hour:$minute" }
        val suffix = if (hour < 12) AM else PM
        val h = if (hour % 12 == 0) 12 else hour % 12
        return h.toString() + ":" + minute.toString().padStart(2, '0') + " " + suffix
    }

    /**
     * Reads a time the merchant typed: "3:05 م", "3:05 م" with or without the space, "3:05 pm", or a plain "14:30".
     *
     * A time with no suffix is read as 24-hour, because that is how every time was read before this existed: nothing the
     * merchant could type yesterday means something different today. A suffix makes it 12-hour, so "12:00 ص" is midnight.
     * Returns null rather than guessing when the text is not a time.
     */
    fun parse(text: String): LocalTime? {
        var t = text.trim()
        val lower = t.lowercase()
        val pm = t.endsWith(PM) || lower.endsWith("pm")
        val am = t.endsWith(AM) || lower.endsWith("am")
        if (t.endsWith(PM) || t.endsWith(AM)) t = t.dropLast(1).trim()
        else if (lower.endsWith("pm") || lower.endsWith("am")) t = t.dropLast(2).trim()
        val parts = t.split(":")
        if (parts.size != 2) return null
        val h = parts[0].trim().toIntOrNull() ?: return null
        val m = parts[1].trim().toIntOrNull() ?: return null
        if (m !in 0..59) return null
        if (pm || am) {
            if (h !in 1..12) return null
            val hour24 = when {
                pm && h == 12 -> 12
                pm -> h + 12
                h == 12 -> 0
                else -> h
            }
            return LocalTime.of(hour24, m)
        }
        if (h !in 0..23) return null
        return LocalTime.of(h, m)
    }

    /** A stored time ("HH:mm", or anything unreadable) as the merchant reads it; unreadable text is shown as it is. */
    fun formatStored(stored: String): String = parse(stored)?.let { format(it) } ?: stored
}
