package app.qayyid.data

/**
 * Every local notification id in the app, from one place: one block per feature, one slot per book inside the block.
 *
 * Two constants chosen by hand is how the shop's budget warning came to share 4101 with the shop's collection reminder, so the warning
 * replaced the reminder that tells him who owes him and neither screen said anything (17 Dec 2026). A feature takes a block of [STRIDE],
 * a book takes the next slot in it, and a new feature cannot land on an id another one already uses.
 */
object NotificationIds {
    /** Room for [BOOKS] books inside one feature's block before it could reach the next feature's block. */
    private const val STRIDE = 100
    private const val BOOKS = 8

    enum class Feature(val base: Int) {
        BUDGET_WARNING(4100),
        COLLECTION_REMINDER(4200),
    }

    fun of(feature: Feature, mode: Mode): Int = feature.base + mode.ordinal.coerceIn(0, BOOKS - 1)
}
