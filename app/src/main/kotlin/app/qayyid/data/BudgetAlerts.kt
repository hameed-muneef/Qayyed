package app.qayyid.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.qayyid.MainActivity
import app.qayyid.QayyidApp
import app.qayyid.S
import app.qayyid.database.AndroidKeyWrapper
import app.qayyid.domain.Budgets
import app.qayyid.domain.BudgetWarnings

/**
 * The budget warning, actually shown: a local notification for each line that has something new to say, once per line per period.
 *
 * Why a notification and not only a badge on the card: a merchant does not open the budget screen to be told he overspent, so a
 * warning that only lives there is a warning he never reads. The decision itself is [BudgetWarnings]; this only carries it to the
 * system, and the memory in [BudgetWarningMemory] is what keeps it from saying the same thing twice.
 *
 * It uses the app's own notification path - the same NotificationManager, the same channel-per-purpose pattern, the same
 * private-by-default visibility as the collection reminder - and it posts only when the system will actually show it: notifications
 * disabled for the app, or the channel muted, means nothing is posted AND nothing is marked as said, so the warning is not lost.
 *
 * Budgets are the personal book's (the owner's call), so this runs for that book only.
 */
object BudgetAlerts {
    const val CHANNEL = "budgets"
    private const val NOTIF_ID = 4100

    /** One line with something to say: what it is called, its figures, and the level to say. */
    class Due(val budget: Budgets.Budget, val line: Budgets.Line, val level: BudgetWarnings.Level, val spentMinor: Long)

    /**
     * Which lines are due, from the budgets, the cashbook rows and what has already been said. Pure apart from the cashbook read,
     * which the caller does: every decision here is [BudgetWarnings]' own.
     */
    fun due(budgets: List<Budgets.Budget>, items: List<CashItem>, today: String, warned: Map<String, BudgetWarnings.Level>): List<Due> {
        val out = ArrayList<Due>()
        for (b in budgets) {
            for (line in b.lines) {
                // The same function the card draws its figure from, not a second copy of the rule: the phone and the screen
                // cannot disagree about what counts as spending if there is only one of them.
                val spent = spentInCategory(items, b.currency, b.period, line.category)
                val key = BudgetWarnings.key(b.id, line.category, b.period)
                val level = BudgetWarnings.due(b.id, line.category, b.period, spent, line.budgetedMinor, warned[key]) ?: continue
                out.add(Due(b, line, level, spent))
            }
        }
        return out
    }

    fun notifId(mode: Mode): Int = if (mode == Mode.PERSONAL) NOTIF_ID else NOTIF_ID + 1

    /**
     * Posts one notification for every line of this book that is due, then records them. Returns how many lines were named; 0 means
     * nothing was posted and nothing was marked.
     */
    fun run(app: QayyidApp): Int {
        // Contained, and NOT load-bearing: the caller already wraps this in StartupTasks.attempt, which catches Exception and records
        // it, so no exception from here could ever have escaped into a launch. What this adds is that a book that cannot be read is
        // answered with nothing instead of writing a startup failure line for a benign state, and that Errors are contained too.
        // It is kept as belt and braces, and it is deliberately not presented as a defence - no case can make it go red, because the
        // launch behaved the same before it. The cost of this path is handled where it belongs: the alert runs after the first screen
        // rather than in front of it (MainActivity's startup effect).
        return runCatching { postDue(app) }.getOrDefault(0)
    }

    private fun postDue(app: QayyidApp): Int {
        val mode = Mode.PERSONAL
        // modeExists reads the database file (or a swap marker left by an interrupted restore), so a book deleted under a budget is
        // caught here. It cannot promise the store OPENS - a key this phone will not unlock, a file that is there and unreadable -
        // which is why the read below is contained on its own as well as the whole call being contained by run().
        if (!app.modeExists(mode)) return 0
        val budgets = BudgetStore(app, mode, AndroidKeyWrapper("qayyid_budget_wrap")).load()
        if (budgets.isEmpty()) return 0
        val today = LocalClock.today().toString()
        val book = runCatching { app.store(mode, create = false).snapshot() }.getOrNull() ?: return 0
        val items = app.cashbookOf(mode).snapshot().let { cash ->
            CashbookAggregator.unifiedItems(book, cash)
        }
        val memory = BudgetWarningMemory(app, mode)
        val due = due(budgets, items, today, memory.load())
        if (due.isEmpty()) return 0
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, S.budgetAlertChannel, NotificationManager.IMPORTANCE_DEFAULT))
        // Nothing can be shown: say nothing and mark nothing, so the warning is not spent on a notification the phone refused.
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return 0
        val open = PendingIntent.getActivity(app, 3, Intent(app, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val body = due.joinToString("\n") { d -> S.budgetAlertLine(d.line.category, d.spentMinor, d.line.budgetedMinor, d.budget.currency, d.level == BudgetWarnings.Level.PASSED) }
        val title = S.budgetAlertTitle
        // Private by default like the collection reminder: a line's name and money stay off the lock screen.
        val publicVersion = Notification.Builder(app, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).build()
        val n = Notification.Builder(app, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
            .setContentIntent(open).setAutoCancel(true).build()
        try { nm.notify(notifId(mode), n) } catch (_: SecurityException) { return 0 }
        // Marked only after the post, the same order the collection reminder uses: a refused notification must mark nothing.
        for (d in due) memory.record(BudgetWarnings.key(d.budget.id, d.line.category, d.budget.period), d.level)
        return due.size
    }
}
