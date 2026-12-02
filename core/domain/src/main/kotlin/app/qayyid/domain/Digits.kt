package app.qayyid.domain

/**
 * The one mapping from Arabic-Indic (٠-٩) and Persian (۰-۹) digits and the Arabic decimal separator (٫) to ASCII, so every
 * numeric field accepts what an Arabic keyboard produces.
 *
 * It lives here because it was in one place only: the cash amount field mapped these digits and the exchange-rate field two
 * rows above refused them, so a merchant typing ٥٣٠ into a rate was told it was not a number. One mapping, used by both.
 */
object Digits {
    fun toAscii(s: String): String {
        if (s.none { it in '\u0660'..'\u0669' || it in '\u06F0'..'\u06F9' || it == '\u066B' }) return s
        val sb = StringBuilder(s.length)
        for (ch in s) sb.append(when (ch) {
            in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
            in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
            '\u066B' -> '.'
            else -> ch
        })
        return sb.toString()
    }
}
