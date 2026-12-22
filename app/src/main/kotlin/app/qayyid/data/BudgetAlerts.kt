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

    /** Its own block, from the one allocator: the shop's warning used to share 4101 with the shop's collection reminder. */
    fun notifId(mode: Mode): Int = NotificationIds.of(NotificationIds.Feature.BUDGET_WARNING, mode)

    /**
     * Posts one notification for every line of this book that is due, then records them. Returns how many lines were named; 0 means
     * nothing was posted and nothing was marked.
     */
    fun run(app: QayyidApp): Int {
        // Contained, and NOT load-bearing: the caller already wraps this in StartupTasks.attempt, which catches Exception and records it,
        // so no exception from here could ever have escaped into a launch. What this adds is that a book that cannot be read is answered
        // with nothing instead of writing a startup failure line for a benign state, and that Errors are contained too.
        //
        // Every book that exists gets its own warning, from its own rows and its own memory: the shop's budgets warn about the shop's
        // spending, and the personal ones about the personal spending. One notification per book, so two lines with the same category in
        // two books cannot overwrite each other's text.
        return runCatching { Mode.values().filter { app.modeExists(it) }.sumOf { postDue(app, it) } }.getOrDefault(0)
    }

    private fun postDue(app: QayyidApp, mode: Mode): Int {
        // The book owns its store, its rows and the warning arithmetic. A book whose file is there and unreadable says nothing here: the
        // screen is where he can be told that, and a notification is the wrong place for a fault.
        val book = BudgetBook.of(app, mode)
        if ((book.load() ?: emptyList()).isEmpty()) return 0
        val today = LocalClock.today().toString()
        val memory = BudgetWarningMemory(app, mode)
        val run = book.due(today, memory.load())
        // Re-armed before anything is posted: a line that fell back below its threshold is forgotten, so its next crossing is said
        // again. Forgetting is not "marking said", so the rule that a refused notification marks nothing is untouched (S7, 22 Dec 2026).
        for ((k, level) in run.levels) if (level == BudgetWarnings.Level.NONE) memory.forget(k)
        val due = run.due
        if (due.isEmpty()) return 0
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, S.budgetAlertChannel, NotificationManager.IMPORTANCE_DEFAULT))
        // Nothing can be shown: say nothing and mark nothing, so the warning is not spent on a notification the phone refused.
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return 0
        val open = PendingIntent.getActivity(app, 3, Intent(app, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val body = due.joinToString("\n") { d -> S.budgetAlertLine(d.line.category, d.spentMinor, d.line.budgetedMinor, d.budget.currency, d.level == BudgetWarnings.Level.PASSED) }
        // The book is in the title: two budgets, one per book, and the lock screen has to say which one is speaking. The shop's own name,
        // not «الوضع التجاري»: he named his shop, and the mode label says which book rather than whose (17 Dec 2026). A book whose name
        // cannot be read keeps the old label rather than an empty title.
        val shopName = if (mode == Mode.PERSONAL) "" else
            runCatching { app.store(mode, create = false).snapshot().business?.name.orEmpty() }.getOrDefault("")
        val title = if (mode == Mode.PERSONAL) S.budgetAlertTitle else S.budgetAlertTitle + " · " + shopName.ifBlank { S.modeBusiness }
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
