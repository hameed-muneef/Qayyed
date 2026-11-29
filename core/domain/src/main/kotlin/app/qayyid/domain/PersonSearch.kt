package app.qayyid.domain

/** Live person search (owner request, Telegram 33044961): by name or by any part of the phone number. */
object PersonSearch {
    private val diacritics = Regex("[\u064B-\u0652\u0640\u0670]")

    /** Lower-case, no diacritics or tatweel, alef forms = ا, ى = ي, ة = ه, Arabic-Indic digits = Latin digits. */
    fun normalize(s: String): String {
        val b = StringBuilder()
        for (ch in diacritics.replace(s, "").trim().lowercase()) {
            b.append(when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                in '٠'..'٩' -> '0' + (ch - '٠')
                in '۰'..'۹' -> '0' + (ch - '۰')
                else -> ch
            })
        }
        return b.toString()
    }

    fun digits(s: String): String = normalize(s).filter { it in '0'..'9' }

    /** True when the query is empty, is contained in the name, or its digits are contained in the phone's digits. */
    fun matches(name: String, phone: String?, query: String): Boolean {
        val q = normalize(query)
        if (q.isEmpty()) return true
        if (normalize(name).contains(q)) return true
        val qd = digits(query)
        val onlyDigits = q.all { it in '0'..'9' || it == '+' || it == ' ' || it == '-' }
        return onlyDigits && qd.isNotEmpty() && phone != null && digits(phone).contains(qd)
    }
}
