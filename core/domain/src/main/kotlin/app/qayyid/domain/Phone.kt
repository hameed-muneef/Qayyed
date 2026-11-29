package app.qayyid.domain

/** Turns a number typed by a shopkeeper into digits for a call or a WhatsApp link. Pure, no Android. */
object Phone {
    val dialCodes = mapOf("YE" to "967", "EG" to "20", "SA" to "966", "AE" to "971")

    /** Digits only, Arabic-Indic digits accepted. Null when there is nothing usable. */
    private fun digits(s: String): String = buildString {
        for (c in s) when (c) { in '0'..'9' -> append(c); in '\u0660'..'\u0669' -> append('0' + (c - '\u0660')); in '\u06F0'..'\u06F9' -> append('0' + (c - '\u06F0')) }
    }

    /**
     * International digits without "+", for wa.me. "+967 771234567" and "00967771234567" keep their code;
     * a local number gets the shop country's code, dropping one leading 0. Returns null if too short or too long to be a number.
     */
    fun international(raw: String, country: String?): String? {
        val t = raw.trim(); val d = digits(t)
        val out = when {
            d.isEmpty() -> return null
            t.startsWith("+") -> d
            d.startsWith("00") -> d.drop(2)
            else -> { val code = dialCodes[country] ?: return null; code + d.removePrefix("0") }
        }
        return out.takeIf { it.length in 8..15 }
    }

    /** A wa.me link for [international] digits with a prefilled text. Only opens the chat: the user presses send. */
    fun whatsappLink(international: String, text: String? = null): String {
        val base = "https://wa.me/" + international
        if (text.isNullOrEmpty()) return base
        val enc = java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return "$base?text=$enc"
    }

    /** What to dial: as typed (digits and a leading +), so the phone's own dialer handles local rules. */
    fun dialable(raw: String): String? {
        val t = raw.trim(); val d = digits(t)
        return if (d.length < 5) null else (if (t.startsWith("+")) "+" else "") + d
    }
}
