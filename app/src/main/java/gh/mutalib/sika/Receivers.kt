package gh.mutalib.sika

import android.content.BroadcastReceiver
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Runs a receiver's work on a background thread and keeps the receiver alive until it ends.
 *
 * In plain words: Android gives a `BroadcastReceiver` a few seconds on the main thread and then
 * considers it finished. Anything slow — a database write, posting a notification built from
 * the ledger — has to move to another thread, and `goAsync()` is how a receiver says "I am not
 * done yet". Forgetting to call `finish()` afterwards leaves Android waiting until it gives up.
 *
 * ⚠ **Review C3: this was copied by hand into six receivers, and the copies had drifted.** Some
 * caught `Throwable`, one caught only `Exception`, two debug paths caught nothing, so a failure
 * there escaped the coroutine and could crash the app instead of being logged. One shape now:
 *   * [work] runs on `Dispatchers.IO`;
 *   * anything it throws is logged as [failure] and goes no further;
 *   * [always] runs whether it worked or not — the reschedule of a repeating alarm belongs
 *     here, so one bad night cannot end the series;
 *   * `finish()` is called last, every time.
 *
 * It cannot make the work longer-lived: `goAsync()` buys a short window, not a background
 * job, and Android still stops a receiver that holds its broadcast open too long.
 */
fun BroadcastReceiver.goAsyncIO(
    failure: String,
    always: () -> Unit = {},
    work: suspend CoroutineScope.() -> Unit,
) {
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            work()
        } catch (t: Throwable) {
            Log.e(TAG, failure, t)
        } finally {
            try {
                always()
            } finally {
                pending.finish()
            }
        }
    }
}
