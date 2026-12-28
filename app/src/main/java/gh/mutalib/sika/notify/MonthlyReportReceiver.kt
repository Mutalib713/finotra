package gh.mutalib.sika.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import gh.mutalib.sika.TAG
import gh.mutalib.sika.goAsyncIO
import gh.mutalib.sika.ui.home.ACCRA
import java.time.YearMonth

/**
 * Fires the monthly summary, then books next month's.
 *
 * Also handles `BOOT_COMPLETED`: Android discards every alarm when the phone restarts, so
 * without this the summary would work until the first reboot and then stop — silently, since
 * a notification that does not arrive looks exactly like a month with nothing to say.
 */
class MonthlyReportReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext

        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            MonthlyReport.schedule(app, ACCRA)
            Log.i(TAG, "monthly report re-scheduled after boot")
            // ⚠ A phone that was off at 9am on the 1st missed the alarm, and the line above
            // has just booked NEXT month. Without this the month that ended was never told.
            goAsyncIO("monthly report catch-up failed") {
                MonthlyReport.catchUp(app, ACCRA)
            }
            return
        }
        if (intent.action != MonthlyReport.ACTION_FIRE) return

        goAsyncIO(
            failure = "monthly report failed",
            // ⚠ Booked in `always`, so a failure this month cannot end the series. An
            // alarm rescheduled only on success stops for good the first time anything
            // throws, and does it without a word.
            always = { MonthlyReport.schedule(app, ACCRA) },
        ) {
            // ⚠ **The month that just ENDED, not the one the alarm fired in.** The alarm
            // goes off on the 1st, so "this month" is a few hours old and empty; the
            // report is about the one before it. Getting this backwards would produce a
            // monthly summary of nothing, every month, and look like a bug in the totals
            // rather than a bug in the date.
            MonthlyReport.post(app, YearMonth.now(ACCRA).minusMonths(1), ACCRA)
        }
    }
}
