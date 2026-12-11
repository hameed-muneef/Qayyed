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

    /**
     * Every name the export can print now lives in the currency table ([app.qayyid.domain.Currencies]), the same one the
     * screens read, so a statement and the screen above it cannot name the same code two different ways.
     */
    fun of(code: String): String = app.qayyid.domain.Currencies.nameAr(code)
}
