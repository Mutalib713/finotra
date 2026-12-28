package gh.mutalib.sika.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import gh.mutalib.sika.MainActivity
import gh.mutalib.sika.R
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.BudgetAlertEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.logPrivate
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.home.ACCRA
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * "Food is at 82% of its limit" — the budget alert (PLAN B1, 2026-12-07).
 *
 * PROFILE §4 item 11: a notification when a category's spending crosses 80% of its monthly
 * limit. The brief added a second and last one at 100%, and that neither may ever repeat for the
 * same category in the same month.
 *
 * ### When it checks
 *
 * [check] is cheap and holds no state of its own, so it runs after anything that can move a
 * category's total: a new MoMo text (live receiver and inbox sweep), a category chosen in the
 * transaction sheet or from the notification shade, a split saved, a gap filed under a category,
 * and (PLAN C1) a cash entry typed, changed or deleted.
 * Whether to post is decided entirely by the `budget_alerts` table, so checking too often costs
 * nothing and can never post twice.
 *
 * ### When it stays quiet on purpose
 *
 * With `notify = false` it writes down what is already crossed and posts nothing. That is used
 * when the limit itself is set or changed (he is looking at the figure on the screen at that
 * moment) and after a backup is restored (the spending in it is history, not news).
 */
object BudgetAlert {

    const val CHANNEL_ID = "budget_limit"

    /** Below the cash-out prompt's ids, the gap alert's (+5,000,000) and the fixed report ids. */
    private const val ID_BASE = 30_000_000

    /** One check at a time in this process: the receiver and a sweep can land together. */
    private val lock = Mutex()

    private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM")

    // ------------------------------------------------------------------ the words

    /**
     * The headline. Names the category and the level, and nothing about what to do about it:
     * Sika's tone is "a calm ledger, not a finance dashboard… it does not nag" (PROFILE §7).
     */
    fun title(due: Budget.Due): String {
        val p = due.progress
        return when {
            due.level < Budget.FULL -> "${p.category} is at ${p.percent}% of its limit"
            p.spent == p.limit -> "${p.category} has reached its limit"
            else -> "${p.category} is over its limit"
        }
    }

    /**
     * The second line: the two figures, what is left or over, and how much of the month is.
     *
     * "GHS 246.00 of GHS 300.00 spent in December. GHS 54.00 left, and December ends in 24 days."
     */
    fun body(due: Budget.Due, today: LocalDate): String {
        val p = due.progress
        val month = MONTH.format(today)
        val figures = "${p.spent.asCedis()} of ${p.limit.asCedis()} spent in $month"
        val standing = when {
            p.left > 0L -> ". ${p.left.asCedis()} left"
            p.left == 0L -> ""
            else -> ", ${(-p.left).asCedis()} over"
        }
        val lastDay = YearMonth.from(today).atEndOfMonth()
        val daysAfterToday = ChronoUnit.DAYS.between(today, lastDay).toInt()
        val calendar = if (daysAfterToday == 0) {
            "Today is the last day of $month."
        } else {
            "$month ends in ${count(daysAfterToday, "day")}."
        }
        // ⚠ The same marking every screen gives remembered money (2026-09-03): part of this
        // figure has no message behind it, and the alert must not pass it off as measured.
        val remembered = if (p.remembered > 0L) {
            " ${p.remembered.asCedis()} of it had ${gh.mutalib.sika.ledger.noMessage(p.rememberedFrom)}."
        } else {
            ""
        }
        // PLAN C1: cash he typed is his spending, and counts; it is named so the figure is not
        // read as one MTN reported.
        val typed = if (p.cash > 0L) " ${p.cash.asCedis()} of it is cash you typed." else ""
        return "$figures$standing. $calendar$remembered$typed"
    }

    /** One id per category per month, so the 100% alert replaces the 80% one in the shade. */
    fun notificationId(month: String, category: String): Int =
        ID_BASE + ((month + ":" + category.lowercase()).hashCode() and 0xFFFFF)

    // ------------------------------------------------------------------ the check

    /**
     * Measures this month against every limit, records each newly reached level, and posts an
     * alert for each category that reached one — unless [notify] is false.
     *
     * @param only limit the check to one category (setting its limit), or null for all.
     *
     * Runs on `Dispatchers.IO`. Never throws: a failed budget check must not take a transaction
     * down with it, because the row is already saved by the time this runs.
     */
    suspend fun check(context: Context, notify: Boolean = true, only: String? = null) {
        val app = context.applicationContext
        withContext(Dispatchers.IO) {
            runCatching {
                lock.withLock { checkLocked(app, notify, only) }
            }.onFailure { Log.e(TAG, "budget check failed", it) }
        }
    }

    private suspend fun checkLocked(context: Context, notify: Boolean, only: String?) {
        val db = SikaDatabase.get(context)
        val categories = db.categories().all()
            .filter { only == null || it.name.equals(only, ignoreCase = true) }
        if (categories.none { (it.monthlyLimit ?: 0L) > 0L }) return

        val today = today(ACCRA)
        val month = Budget.monthKey(today)
        val progress = Budget.thisMonth(
            all = db.transactions().allChronological(),
            categories = categories,
            today = today,
            zone = ACCRA,
            items = db.items().all().groupBy { it.transactionId },
            // PLAN C1: typed cash under a category counts toward its limit, as in the report.
            cash = gh.mutalib.sika.ledger.CashBook(db.cash().all(), db.cash().start()),
            // PLAN D1: money he lent is not spending, so it never pushes a limit.
            debts = gh.mutalib.sika.ledger.DebtBook(db.debts().all()),
        )
        val told = db.budgetAlerts().forMonth(month).map { it.category to it.level }.toSet()

        for (due in Budget.due(progress, told)) {
            // ⚠ Recorded BEFORE posting, and the post depends on the record being new. IGNORE
            // returns -1 when another check got there first, which is the guarantee that two
            // checks racing each other cannot both post.
            val fresh = due.record.map { level ->
                level to db.budgetAlerts().record(BudgetAlertEntity(month, due.progress.category, level))
            }
            val ownLevelIsNew = fresh.any { (level, id) -> level == due.level && id != -1L }
            if (notify && ownLevelIsNew) show(context, due, month, today)
        }
    }

    // ------------------------------------------------------------------ the plumbing

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Spending limits",
            // DEFAULT, not HIGH. Nothing here needs answering the way the cash-out prompt does,
            // and a limit crossed is worth reading, not worth a heads-up over whatever is open.
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "When a category reaches 80% of its monthly limit, and again at 100%."
        }
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.createNotificationChannel(channel)
    }

    private fun show(context: Context, due: Budget.Due, month: String, today: LocalDate) {
        if (!NotificationPrefs.budget(context)) {
            Log.i(TAG, "budget alert: switched off in Settings")
            return
        }
        if (!CategoryPrompt.canPost(context)) {
            Log.w(TAG, "budget alert suppressed: notifications not permitted")
            return
        }
        ensureChannel(context)

        val body = body(due, today)
        val id = notificationId(month, due.progress.category)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title(due))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openReport(context, id, YearMonth.from(today)))
            .build()

        // Same guard as every other notification here: the permission can be revoked between
        // the check above and this call, and the SMS receiver must not crash over an alert.
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
            Log.i(TAG, "budget alert posted at ${due.level}%")
            logPrivate { "budget alert: " + title(due) }
        } catch (e: SecurityException) {
            Log.w(TAG, "budget alert refused by the system", e)
        }
    }

    /** Opens the report on this month, where the Breakdown shows every limit. */
    private fun openReport(context: Context, id: Int, month: YearMonth): PendingIntent = PendingIntent.getActivity(
        context,
        id,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MonthlyReport.EXTRA_MONTH, month.toString()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
