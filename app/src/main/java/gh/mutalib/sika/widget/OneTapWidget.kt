package gh.mutalib.sika.widget

import android.app.PendingIntent
import android.content.Context
import android.util.SizeF
import android.widget.RemoteViews
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.OneTap
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.ui.theme.categoryIcon

/**
 * "One-tap category" (PLAN W3): asks what the newest unsorted payment was for, and files it from
 * the home screen. [OneTap] decides what it says; [OneTapReceiver] does what a button asks.
 */
class OneTapWidget : CardProvider() {

    override fun sizes(context: Context, data: CardData) = mapOf(SizeF(250f, 165f) to card(context, data))

    private fun card(context: Context, data: CardData) =
        RemoteViews(context.packageName, R.layout.widget_onetap).apply {
            setTextViewText(R.id.widget_heading, data.content.heading)
            setTextViewText(R.id.widget_spent, data.content.spentText)
            opensSika(context)
            // Cleared first: redrawing a card adds to the buttons already there.
            removeAllViews(R.id.widget_buttons)
            when (val state = data.oneTap) {
                is OneTap.State.Ask -> ask(context, state, data.choices)
                is OneTap.State.Done -> done(context, state)
                OneTap.State.Clear -> payment("All sorted", null, "No payment this month is waiting for a category.")
            }
        }

    private fun RemoteViews.payment(name: String, amount: String?, detail: String) {
        setTextViewText(R.id.widget_ask_name, name)
        textOrHide(R.id.widget_ask_amount, amount)
        setTextViewText(R.id.widget_ask_detail, detail)
    }

    private fun RemoteViews.ask(context: Context, state: OneTap.State.Ask, choices: List<String>) {
        payment(state.name, state.amountText, state.detail)
        choices.forEachIndexed { slot, category ->
            button(context, category, categoryIcon(category), OneTapReceiver.file(context, state.rowId, category, slot))
        }
        // Everything the buttons have no room for: Sika opens on this payment, with the full list.
        button(context, "More", R.drawable.ic_plus, CategoryPrompt.openSheetIntent(context, state.rowId))
    }

    private fun RemoteViews.done(context: Context, state: OneTap.State.Done) {
        val more = if (state.waiting > 0) " · ${state.waiting} more waiting" else ""
        payment(state.name, state.amountText, "Filed under ${state.label}$more")
        button(context, "Undo", R.drawable.ic_undo, OneTapReceiver.undo(context, state.rowId))
        if (state.waiting > 0) {
            button(context, "Next", R.drawable.ic_chevron_right, OneTapReceiver.next(context, state.rowId))
        }
    }

    private fun RemoteViews.button(context: Context, text: String, icon: Int, tap: PendingIntent) {
        val button = RemoteViews(context.packageName, R.layout.widget_onetap_button)
        button.setTextViewText(R.id.widget_button, text)
        // Not the "Relative" one: Android skips the layout's tint there, and the icon comes out white.
        button.setTextViewCompoundDrawables(R.id.widget_button, 0, icon, 0, 0)
        button.setOnClickPendingIntent(R.id.widget_button, tap)
        addView(R.id.widget_buttons, button)
    }
}
