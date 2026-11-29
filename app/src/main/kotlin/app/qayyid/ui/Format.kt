package app.qayyid.ui

private const val LRI = "\u2066"
private const val PDI = "\u2069"

/** Two decimals everywhere (D-1), Latin digits (OD-19), isolated so Arabic text cannot reorder it. */
fun formatMinor(minor: Long): String {
    val neg = minor < 0
    val a = if (neg) -minor else minor
    val whole = (a / 100).toString().reversed().chunked(3).joinToString(",").reversed()
    val s = "$whole.${(a % 100).toString().padStart(2, '0')}"
    return LRI + (if (neg) "-" else "") + s + PDI
}

fun isolate(text: String) = LRI + text + PDI

/** Digits typed on the pad ("12.5") to minor units, or null when empty or not a number. */
fun parseAmount(text: String): Long? {
    if (text.isEmpty() || text == ".") return null
    val parts = text.split('.')
    if (parts.size > 2) return null
    val whole = parts[0].ifEmpty { "0" }
    if (whole.length > 11) return null
    val frac = (parts.getOrElse(1) { "" } + "00").take(2)
    return whole.toLong() * 100 + frac.toLong()
}
