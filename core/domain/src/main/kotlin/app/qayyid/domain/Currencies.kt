package app.qayyid.domain

/**
 * The currencies the app knows, and the number of decimal places each one's smallest unit sits at.
 *
 * This is the one place the minor unit is defined. Every amount in the app is an integer count of a currency's own minor
 * unit ([Minor]), so the same integer means different things in different currencies: 12345 is 123.45 in a two-decimal
 * currency, 12.345 in a three-decimal one and 12345 in a zero-decimal one. Everything that turns an amount into text or
 * text into an amount asks this table for the exponent; nothing else may assume two.
 *
 * The owner's decision (11 Dec 2026) replaced the earlier D-1 rule that fixed every currency at two decimals: the
 * three-decimal Arab currencies (KWD, BHD, OMR, JOD, TND, IQD, LYD) are the point of the table, and the zero-decimal ones
 * (JPY, KRW, and others) must never grow a decimals part.
 *
 * A code this table does not know is treated as two decimals, which is what every amount in every book written before this
 * table meant. [isKnown] answers the question separately so a wire format can refuse a code it cannot scale.
 *
 * Names are the standard Arabic ISO 4217 names, not marketing words; the owner reviews them. [short] is the narrow form the
 * cards use where the full name does not fit.
 */
class Currency(val code: String, val nameAr: String, val short: String, val exponent: Int)

object Currencies {

    /** What an amount means when its currency is not in this table: hundredths, the rule every earlier build stored by. */
    const val DEFAULT_EXPONENT = 2

    /** Widest exponent this app can carry. A currency with more places than this cannot be added without changing [Minor]. */
    const val MAX_EXPONENT = 4

    private fun c(code: String, nameAr: String, short: String, exponent: Int) = Currency(code, nameAr, short, exponent)

    /**
     * The table. Arab and Gulf currencies first (the merchant's own region and his customers'), then the world currencies
     * a Yemeni or Egyptian shop is paid in or quotes.
     */
    val all: List<Currency> = listOf(
        // Yemen, Egypt and the Gulf: the book's own currencies first.
        c("YER", "ريال يمني", "ر.ي", 2),
        c("EGP", "جنيه مصري", "ج.م", 2),
        c("SAR", "ريال سعودي", "ر.س", 2),
        c("AED", "درهم إماراتي", "د.إ", 2),
        c("QAR", "ريال قطري", "ر.ق", 2),
        c("KWD", "دينار كويتي", "د.ك", 3),
        c("BHD", "دينار بحريني", "د.ب", 3),
        c("OMR", "ريال عماني", "ر.ع", 3),
        // The rest of the Arab world. The three-decimal ones are the reason this table exists.
        c("JOD", "دينار أردني", "د.أ", 3),
        c("IQD", "دينار عراقي", "د.ع", 3),
        c("LYD", "دينار ليبي", "د.ل", 3),
        c("TND", "دينار تونسي", "د.ت", 3),
        c("DZD", "دينار جزائري", "د.ج", 2),
        c("MAD", "درهم مغربي", "د.م", 2),
        c("SDG", "جنيه سوداني", "ج.س", 2),
        c("SYP", "ليرة سورية", "ل.س", 2),
        c("LBP", "ليرة لبنانية", "ل.ل", 2),
        c("MRU", "أوقية موريتانية", "أ.م", 2),
        c("SOS", "شلن صومالي", "ش.ص", 2),
        c("DJF", "فرنك جيبوتي", "ف.ج", 0),
        c("KMF", "فرنك قمري", "ف.ق", 0),
        // Neighbours the merchant trades and receives transfers in.
        c("TRY", "ليرة تركية", "ل.ت", 2),
        c("IRR", "ريال إيراني", "ر.إ", 2),
        c("PKR", "روبية باكستانية", "ر.ب", 2),
        c("INR", "روبية هندية", "₹", 2),
        c("BDT", "تاكا بنغلاديشي", "৳", 2),
        c("LKR", "روبية سريلانكية", "LKR", 2),
        c("NPR", "روبية نيبالية", "NPR", 2),
        c("AFN", "أفغاني", "؋", 2),
        // The world currencies: what a shop is paid in, quotes in, or holds for a customer abroad.
        c("USD", "دولار أمريكي", "$", 2),
        c("EUR", "يورو", "€", 2),
        c("GBP", "جنيه إسترليني", "£", 2),
        c("JPY", "ين ياباني", "¥", 0),
        c("CNY", "يوان صيني", "يوان", 2),
        c("KRW", "وون كوري جنوبي", "₩", 0),
        c("CAD", "دولار كندي", "C$", 2),
        c("AUD", "دولار أسترالي", "A$", 2),
        c("NZD", "دولار نيوزيلندي", "NZ$", 2),
        c("CHF", "فرنك سويسري", "CHF", 2),
        c("SEK", "كرونة سويدية", "SEK", 2),
        c("NOK", "كرونة نرويجية", "NOK", 2),
        c("DKK", "كرونة دنماركية", "DKK", 2),
        c("RUB", "روبل روسي", "₽", 2),
        c("PLN", "زلوتي بولندي", "zł", 2),
        c("CZK", "كرونة تشيكية", "Kč", 2),
        c("HUF", "فورنت هنغاري", "Ft", 2),
        c("RON", "ليو روماني", "lei", 2),
        c("UAH", "هريفنيا أوكرانية", "₴", 2),
        c("SGD", "دولار سنغافوري", "S$", 2),
        c("HKD", "دولار هونغ كونغ", "HK$", 2),
        c("THB", "بات تايلندي", "฿", 2),
        c("MYR", "رينغيت ماليزي", "RM", 2),
        c("IDR", "روبية إندونيسية", "Rp", 2),
        c("PHP", "بيزو فلبيني", "₱", 2),
        c("VND", "دونغ فيتنامي", "₫", 0),
        c("BRL", "ريال برازيلي", "R$", 2),
        c("MXN", "بيزو مكسيكي", "MX$", 2),
        c("ARS", "بيزو أرجنتيني", "ARS", 2),
        c("CLP", "بيزو تشيلي", "CLP", 0),
        c("PEN", "سول بيروفي", "S/", 2),
        c("COP", "بيزو كولومبي", "COL$", 2),
        c("ZAR", "راند جنوب أفريقي", "R", 2),
        c("NGN", "نيرة نيجيرية", "₦", 2),
        c("KES", "شلن كيني", "KSh", 2),
        c("ETB", "بر إثيوبي", "Br", 2),
        c("GHS", "سيدي غاني", "GH₵", 2),
        c("TZS", "شلن تنزاني", "TSh", 2),
        c("UGX", "شلن أوغندي", "USh", 0),
        c("XOF", "فرنك غرب أفريقي", "CFA", 0),
        c("XAF", "فرنك وسط أفريقي", "FCFA", 0),
        c("ISK", "كرونة آيسلندية", "ISK", 0),
    )

    private val byCode: Map<String, Currency> = all.associateBy { it.code }

    /** Every code in the table, in table order. Not what the picker offers: see [pickable]. */
    val codes: List<String> = all.map { it.code }

    /**
     * What the picker offers, in the order the owner asked for (17 Dec 2026): the dollar, the euro, then the Saudi riyal, then the rest
     * of the Gulf, then the rest of the Arab currencies, then the rest of the world. It is one list so that adding or dropping a
     * currency is a one-line change here, and one order, so no two pickers in the app can offer two of them.
     *
     * The table above stays whole on purpose. A book can hold a currency this list does not offer - a backup, an import, a
     * file from another phone - and it must still store, scale and display at the right exponent, so [codes] remains the full
     * set and [exponent], [nameAr] and [short] answer for every one of them. This list only decides what he is offered.
     */
    val pickable: List<String> = listOf(
        // The three he named first, and the ones a Yemeni or Egyptian shop is paid in and quotes in most often.
        "USD", "EUR", "SAR",
        // The rest of the Gulf.
        "AED", "QAR", "KWD", "BHD", "OMR",
        // The rest of the Arab world, the book's own currencies among them. The three-decimal ones are the reason this table exists.
        "YER", "EGP", "JOD", "IQD", "LYD", "TND", "DZD", "MAD", "SDG", "SYP",
        "LBP", "MRU", "SOS", "DJF", "KMF",
        // Everything else: the currencies a supplier or a customer abroad may be paid in.
        "GBP", "TRY", "RUB", "CNY", "JPY", "CHF", "SEK", "NOK", "DKK", "ISK",
    )

    /**
     * The one list every currency picker in the app offers, in the order the owner asked for (17 Dec 2026): the currency of the book he is
     * working in first, then the ones this build offers in their own order, then every other code the table knows. One definition, so no
     * screen invents its own subset again - the budget dialog offering only the currencies the book already had rows in is exactly what
     * this replaces.
     */
    fun offeredFor(bookCurrency: String?): List<String> {
        val first = key(bookCurrency.orEmpty())
        val rest = pickable.filter { key(it) != first }
        val tail = all.map { it.code }.filter { key(it) != first && it !in rest }
        return (if (first.isNotEmpty() && byCode.containsKey(first)) listOf(byCode.getValue(first).code) else emptyList()) + rest + tail
    }

    // There is one definition of the full Arabic name and it is [nameAr], below: a second copy here answered the same question and
    // was called by nothing, which is how two spellings of «ريال يمني» start (audit, 17 Dec 2026).

    private fun key(code: String): String = code.trim().uppercase()

    fun of(code: String): Currency? = byCode[key(code)]

    /** Whether this build knows the currency. An unknown code still has an exponent ([exponent]), but a wire format may refuse it. */
    fun isKnown(code: String): Boolean = byCode.containsKey(key(code))

    /**
     * The currency's decimal places, or [DEFAULT_EXPONENT] for a code this table does not know: an amount stored under an
     * unknown code was written by a build whose only rule was hundredths.
     */
    fun exponent(code: String): Int = byCode[key(code)]?.exponent ?: DEFAULT_EXPONENT

    /** The Arabic name, or the code itself when the table does not know it (the export's own rule, kept in one place). */
    fun nameAr(code: String): String = byCode[key(code)]?.nameAr ?: key(code)

    /** The narrow form for cards, or the code when the table does not know it. */
    fun short(code: String): String = byCode[key(code)]?.short ?: key(code)

    /** 10^exponent, the number of minor units in one whole unit. */
    fun scale(exponent: Int): Long {
        var s = 1L
        repeat(exponent.coerceIn(0, MAX_EXPONENT)) { s *= 10L }
        return s
    }
}
