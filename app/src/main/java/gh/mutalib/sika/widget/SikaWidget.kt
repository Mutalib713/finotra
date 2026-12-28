package gh.mutalib.sika.widget

import android.content.Context
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import gh.mutalib.sika.R
import gh.mutalib.sika.TAG
import gh.mutalib.sika.ledger.WidgetFigures.Content
import gh.mutalib.sika.ui.theme.categoryIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The main home-screen card (PLAN W1, 2026-12-15; redrawn as "Icon rows", his pick, in PLAN W3,
 * 2026-12-22): this month's spending, the newest payment and whether it still needs a category,
 * and the category closest to its limit. Tapping it opens Sika.
 *
 * What a widget is and how a card gets onto the screen is explained in [CardProvider].
 *
 * ### When the cards change
 *
 *  * [refresh] is called from every place that saves something a card shows: a new money text
 *    (live receiver and inbox sweep), a category chosen (sheet, notification or the one-tap
 *    card), a split, remembered gap money, typed cash, a payment marked lent, a limit set or a
 *    category put away or deleted, and a backup restored.
 *  * Android also asks once an hour (`updatePeriodMillis` in `res/xml/widget_*_info.xml`), which
 *    is what turns DECEMBER into JANUARY on the 1st when nothing else happened. Android never
 *    asks more often than every 30 minutes, which is why the pushes above exist.
 */
class SikaWidget : CardProvider() {

    /** Two versions: a short card has no room for the limit. */
    override fun sizes(context: Context, data: CardData) = mapOf(
        SizeF(180f, 125f) to card(context, data.content, withLimit = false),
        SizeF(180f, 165f) to card(context, data.content, withLimit = true),
    )

    private fun card(context: Context, content: Content, withLimit: Boolean) =
        RemoteViews(context.packageName, R.layout.widget_sika).apply {
            setTextViewText(R.id.widget_spent, content.spentText)
            setTextViewText(R.id.widget_month, content.month)
            setTextViewText(R.id.widget_caption, content.caption)
            newestRow(content)
            limitRow(content, withLimit)
            opensSika(context)
        }

    private fun RemoteViews.newestRow(content: Content) {
        val newest = content.newest
        setViewVisibility(R.id.widget_newest, if (newest == null) View.GONE else View.VISIBLE)
        if (newest == null) return
        // The Warn colour marks a row that is waiting for him, as it does on Home.
        val waiting = newest.needsCategory || newest.guessed
        setImageViewResource(R.id.widget_newest_icon, newestIcon(newest))
        tint(R.id.widget_newest_icon, if (waiting) R.color.widget_warn else R.color.widget_accent)
        setInt(
            R.id.widget_newest_icon, "setBackgroundResource",
            if (waiting) R.drawable.widget_tile_warn else R.drawable.widget_tile,
        )
        setTextViewText(R.id.widget_newest_name, newest.name)
        setTextViewText(R.id.widget_newest_amount, newest.amountText)
        textOrHide(R.id.widget_newest_lead, newest.lead)
        setColor(
            R.id.widget_newest_lead, "setTextColor",
            if (newest.guessed) R.color.widget_warn else R.color.widget_text,
        )
        setTextViewText(R.id.widget_newest_detail, if (newest.lead == null) newest.detail else " · ${newest.detail}")
    }

    private fun RemoteViews.limitRow(content: Content, wanted: Boolean) {
        val limit = content.limit.takeIf { wanted }
        setViewVisibility(R.id.widget_limit, if (limit == null) View.GONE else View.VISIBLE)
        if (limit == null) return
        setImageViewResource(R.id.widget_limit_icon, categoryIcon(limit.category))
        setTextViewText(R.id.widget_limit_name, "${limit.category} limit")
        setTextViewText(R.id.widget_limit_left, limit.leftText)
        limitProgress(R.id.widget_limit_bar, limit)
    }

    companion object {

        /** Every card Sika offers. */
        private val CARDS = listOf(SikaWidget(), WeekWidget(), OneTapWidget(), SquareWidget())

        /**
         * Redraws every Sika card on the home screen from the database. Call after saving
         * anything a card shows.
         *
         * Cheap when none is placed: it asks Android first and reads nothing. Never throws: the
         * save that called it has already happened, and a card that failed to redraw must not
         * undo or hide that.
         */
        suspend fun refresh(context: Context) {
            val app = context.applicationContext
            withContext(Dispatchers.IO) {
                runCatching {
                    val placed = CARDS.map { it to it.placedIds(app) }.filter { (_, ids) -> ids.isNotEmpty() }
                    if (placed.isNotEmpty()) {
                        val data = CardData.read(app)
                        placed.forEach { (card, ids) -> card.draw(app, ids, data) }
                    }
                }.onFailure { Log.e(TAG, "widget: refresh failed", it) }
            }
        }
    }
}
