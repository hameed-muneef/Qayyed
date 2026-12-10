package app.qayyid.domain

/** Live person search (owner request): by name or by any part of the phone number. */
object PersonSearch {
    private val diacritics = Regex("[\u064B-\u0652\u0640\u0670]")

    /**
     * Lower-case, no diacritics or tatweel, alef forms = ا, ى = ي, ة = ه, Arabic-Indic digits = Latin digits, and no spaces.
     *
     * Spaces go with the other shapes of the same letter: a merchant writes «عبدالله» and another record of the same person
     * says «عبد الله», so a search for one has to find the other, and the duplicate check that asks this function has to see
     * them as one name. Dropping them here rather than in the two callers is what keeps the search and that check agreeing.
     */
    fun normalize(s: String): String {
        val b = StringBuilder()
        for (ch in diacritics.replace(s, "").trim().lowercase()) {
            // Whitespace inside a name is not a letter: «عبد الله» and «عبدالله» are the same name.
            if (ch.isWhitespace() || ch == '\u00A0') continue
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

    /**
     * Whether two typed names are the same name, by the same rule the search uses: the duplicate check on the new-transaction
     * screen asks this, so a person typed as «عبد الله» is recognised as the «عبدالله» already in the book instead of being
     * recorded twice.
     */
    fun sameName(a: String, b: String): Boolean = normalize(a) == normalize(b)

    /**
     * The names held by more than one person, each once, as first spelled. Two phones that each added the same customer
     * before they met end up with two people of one name after a sync; nothing merges them (that is the merchant's call),
     * so the shared box screen names them.
     */
    fun duplicateNames(names: List<String>): List<String> {
        val groups = LinkedHashMap<String, MutableList<String>>()
        for (n in names) groups.getOrPut(normalize(n)) { ArrayList() }.add(n)
        return groups.values.filter { it.size > 1 }.map { it.first() }
    }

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
