package gh.mutalib.sika.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.NOTE_LIMIT
import gh.mutalib.sika.data.RuleEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.goAsyncIO
import gh.mutalib.sika.logPrivate
import gh.mutalib.sika.widget.SikaWidget

/**
 * Handles the category prompt's buttons.
 *
 * **Two taps, because picking is not the same as deciding.** Tapping a category only
 * proposes it; the notification then asks again, and only the second tap writes anything.
 * Mutalib asked for this on 2026-08-31, and the reason is stronger than convenience: these
 * buttons live in the notification shade, where a thumb is already swiping past, and a
 * mis-tap used to relabel a transaction silently with no undo.
 *
 * That second tap is [CategoryPrompt.STEP_SAVE] for this row alone, or
 * [CategoryPrompt.STEP_ALWAYS] to teach the shop as well — his choice, 2026-09-06, over
 * the app learning quietly from a tap he was never shown a switch for.
 *
 * The proposed category rides on the PendingIntent rather than being stored, so dismissing
 * the shade without saving leaves the ledger untouched.
 *
 * Never exported: the only thing allowed to send this is the PendingIntent this app handed
 * to the system. An exported receiver here would let any app on the phone relabel the
 * ledger, silently.
 */
class CategoryReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val rowId = intent.getLongExtra(CategoryPrompt.EXTRA_ROW_ID, -1L)
        val label = intent.getStringExtra(CategoryPrompt.EXTRA_LABEL)
        val step = intent.getStringExtra(CategoryPrompt.EXTRA_STEP) ?: CategoryPrompt.STEP_SAVE
        if (rowId <= 0L || label.isNullOrBlank()) {
            Log.w(TAG, "category reply ignored: rowId=$rowId label=$label step=$step")
            return
        }

        val app = context.applicationContext
        goAsyncIO("category reply failed for row $rowId at step $step") {
            val db = SikaDatabase.get(app)
            val row = db.transactions().byId(rowId)
            if (row == null) {
                Log.w(TAG, "category reply: row $rowId is gone")
                CategoryPrompt.cancel(app, rowId)
                return@goAsyncIO
            }

            // The other two steps only re-show the question, so they change nothing.
            val wrote = when (step) {
                CategoryPrompt.STEP_PICK -> {
                    CategoryPrompt.showConfirm(app, rowId, row.amount, row.shape, row.counterparty, category = label)
                    false
                }
                // Back to the category list, worded for the row's OWN shape: "Change" returns to where
                // he was, not to a slightly different question.
                CategoryPrompt.STEP_CHANGE -> {
                    val names = db.categories().visible().map { it.name }
                    CategoryPrompt.show(app, rowId, row.amount, row.shape, row.counterparty, names)
                    false
                }
                CategoryPrompt.STEP_NOTE -> {
                    saveNote(db, rowId, label, RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CategoryPrompt.KEY_NOTE))
                    true
                }
                CategoryPrompt.STEP_ALWAYS -> {
                    saveAndTeach(db, row, label)
                    true
                }
                // ⚠ This one row, and no rule. For a cash-out that is the only choice offered: its
                // counterparty is the AGENT, not the purchase, so "the agent by the junction = Food"
                // would quietly mislabel every later cash-out from him.
                CategoryPrompt.STEP_SAVE -> {
                    db.transactions().setLabel(rowId, label, LabelSource.PROMPT)
                    Log.i(TAG, "row $rowId saved from the shade")
                    logPrivate { "row $rowId saved as '$label'" }
                    true
                }
                else -> false
            }
            if (wrote) {
                CategoryPrompt.cancel(app, rowId)
                // A category can push its month past a limit, and the widget shows the newest payment's.
                BudgetAlert.check(app)
                SikaWidget.refresh(app)
            }
        }
    }

    /** Typed in the shade: the words AND the proposed category, since whoever described it has decided. */
    private suspend fun saveNote(db: SikaDatabase, rowId: Long, label: String, typed: CharSequence?) {
        db.transactions().setNote(rowId, typed?.toString()?.trim()?.take(NOTE_LIMIT)?.takeIf { it.isNotEmpty() })
        db.transactions().setLabel(rowId, label, LabelSource.PROMPT)
        Log.i(TAG, "row $rowId noted from the shade")
    }

    /**
     * Saves it and teaches the shop, the same as the payment sheet's "Always" box.
     *
     * ⚠ The row is labelled first, as PROMPT: `applyRule` skips those, so the rule can't overwrite the
     * very answer that made it. It then covers every earlier payment to this name that nobody labelled.
     */
    private suspend fun saveAndTeach(db: SikaDatabase, row: TransactionEntity, label: String) {
        db.transactions().setLabel(row.id, label, LabelSource.PROMPT)
        if (row.counterparty.isBlank()) {
            // Should be unreachable, since the button is only drawn when there is a name. But a rule for
            // "" would claim every unread row in the review queue at once.
            Log.w(TAG, "row ${row.id}: no counterparty, saved without a rule")
            return
        }
        db.rules().put(RuleEntity(row.counterparty, label, System.currentTimeMillis(), row.direction))
        val touched = db.transactions().applyRule(row.counterparty, label, row.direction)
        Log.i(TAG, "a rule learned from the shade covered $touched rows")
        logPrivate { "shade rule '${row.counterparty}' -> '$label'" }
    }
}
