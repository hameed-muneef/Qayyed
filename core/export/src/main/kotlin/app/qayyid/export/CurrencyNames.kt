package app.qayyid.export

/**
 * Arabic currency names for the العملة column (the owner's all-Arabic rule: the merchant
 * reads Arabic only, so a statement never shows an ISO code).
 *
 * One map, one place: change a name here and every export and suggested file name follows.
 * A code with no name yet falls back to the code itself, so a currency enabled later still
 * exports its rows; naming it is one line here.
 */
object CurrencyNames {

    /** All approved by the owner. */
    private val arabicNames: Map<String, String> = mapOf(
        "YER" to "ريال يمني",
        "SAR" to "ريال سعودي",
        "EGP" to "جنيه مصري",
        "USD" to "دولار أمريكي",
        "AED" to "درهم إماراتي",
        "EUR" to "يورو",
    )

    /** Arabic name for [code], or the code itself when no name is known yet. */
    fun of(code: String): String = arabicNames[code] ?: code
}
