package gh.mutalib.sika.widget

import android.content.Context
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import gh.mutalib.sika.R

/** "Small square" (PLAN W3): the closest limit as a ring, and the month's spending. */
class SquareWidget : CardProvider() {

    override fun sizes(context: Context, data: CardData) = mapOf(SizeF(130f, 150f) to card(context, data))

    private fun card(context: Context, data: CardData) =
        RemoteViews(context.packageName, R.layout.widget_square).apply {
            val limit = data.content.limit
            val newest = data.content.newest
            // With no limit set there is no ring, so the newest payment takes that corner.
            textOrHide(R.id.widget_top_name, limit?.category ?: newest?.name)
            // Without "GHS ": beside the ring there is only room for the number.
            textOrHide(R.id.widget_top_detail, limit?.leftText?.removePrefix("GHS ") ?: newest?.amountText)
            setViewVisibility(R.id.widget_ring_box, if (limit == null) View.GONE else View.VISIBLE)
            if (limit != null) {
                limitProgress(R.id.widget_ring, limit)
                setTextViewText(R.id.widget_ring_percent, "${limit.percent}%")
            }
            setTextViewText(R.id.widget_heading, data.content.heading)
            setTextViewText(R.id.widget_spent, data.content.spentText)
            opensSika(context)
        }
}
