package gh.mutalib.sika.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.goAsyncIO
import gh.mutalib.sika.ledger.OneTap
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.notify.CategoryPrompt

/**
 * The one-tap card's buttons (PLAN W3): file the payment, undo that, or go on to the next one.
 *
 * Filing here is the notification's "Just once": it names this payment and teaches no rule.
 * Never exported: only the card Sika handed to the home screen can call it.
 */
class OneTapReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val rowId = intent.getLongExtra(CategoryPrompt.EXTRA_ROW_ID, -1L)
        val label = intent.getStringExtra(CategoryPrompt.EXTRA_LABEL)
        val app = context.applicationContext
        goAsyncIO("one-tap: $action failed for row $rowId") {
            when (action) {
                FILE -> if (!label.isNullOrBlank()) fileUnder(app, rowId, label)
                UNDO -> undoFiling(app, rowId)
                NEXT -> OneTapMemory.forget(app)
                else -> Log.w(TAG, "one-tap: unknown action $action")
            }
            // Whatever happened, the card must stop showing what he just tapped.
            SikaWidget.refresh(app)
        }
    }

    private suspend fun fileUnder(app: Context, rowId: Long, label: String) {
        // Only while it has no category. The card can be out of date, and a payment he sorted
        // inside Sika a second ago must not be changed by a tap on an old question.
        val filed = SikaDatabase.get(app).transactions().setLabelIfUnset(rowId, label, LabelSource.PROMPT)
        if (filed == 0) {
            Log.i(TAG, "one-tap: row $rowId already has a category, left alone")
            return
        }
        OneTapMemory.remember(app, OneTap.Filed(rowId, label, System.currentTimeMillis()))
        CategoryPrompt.cancel(app, rowId)
        BudgetAlert.check(app)
        Log.i(TAG, "one-tap: row $rowId filed")
    }

    private suspend fun undoFiling(app: Context, rowId: Long) {
        val db = SikaDatabase.get(app)
        val filed = OneTapMemory.last(app)
        val row = db.transactions().byId(rowId)
        if (filed != null && row != null && OneTap.canUndo(row, db.items().forTransaction(rowId), filed)) {
            db.transactions().setLabel(rowId, null, LabelSource.NONE)
            Log.i(TAG, "one-tap: row $rowId put back")
        }
        OneTapMemory.forget(app)
    }

    companion object {
        private const val FILE = "gh.mutalib.sika.ONETAP_FILE"
        private const val UNDO = "gh.mutalib.sika.ONETAP_UNDO"
        private const val NEXT = "gh.mutalib.sika.ONETAP_NEXT"

        /** [slot] is the button's place, 0 to 2: three buttons for one payment are three intents. */
        fun file(context: Context, rowId: Long, category: String, slot: Int): PendingIntent =
            tap(context, FILE, rowId, slot, category)

        fun undo(context: Context, rowId: Long): PendingIntent = tap(context, UNDO, rowId)

        fun next(context: Context, rowId: Long): PendingIntent = tap(context, NEXT, rowId)

        /**
         * ⚠ Android compares two PendingIntents by action and request code and ignores what they
         * carry. With one code for all, every button would file the last category drawn.
         */
        private fun tap(context: Context, action: String, rowId: Long, slot: Int = 0, category: String? = null) =
            PendingIntent.getBroadcast(
                context,
                CategoryPrompt.requestCode(rowId, slot),
                Intent(context, OneTapReceiver::class.java)
                    .setAction(action)
                    .putExtra(CategoryPrompt.EXTRA_ROW_ID, rowId)
                    .putExtra(CategoryPrompt.EXTRA_LABEL, category),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
