package app.qayyid.data

/**
 * The suite's fixed "today": 2030-01-01, comfortably after the latest date any fixture in this module uses.
 *
 * The repository refuses a movement dated after today (owner, 14 Dec 2026: «ارفض التاريخ المستقبلي»), and the fixtures in this suite are
 * dated 2026 by design - a December 2026 fixture is load-bearing for assertions about December 2026. So the tests hand the repository
 * [at] of their own small number: every date and every assertion stays exactly as it was written, and only what "today" means moves.
 * A stored row dated in the future is legitimate; it is the date a merchant TYPES that is refused.
 */
object TestClock {
    private val BASE: Long =
        java.time.LocalDate.of(2030, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun at(offset: Long = 0L): Long = BASE + offset

    /**
     * An absolute instant: the day a suite's own rows are dated, at [hour] o'clock local.
     *
     * A suite that hands the repository its own timestamps - statement periods, export windows, DAO writes - lives on one timeline,
     * and this is its start. What "today" means inside the repository is then the same day the suite's dates name, so the wallet and
     * the statement read the same clock the rows were written on. [at] stays for the suites that only pass small offsets.
     */
    fun day(iso: String, hour: Int = 9): Long =
        java.time.LocalDate.parse(iso).atTime(hour, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}
