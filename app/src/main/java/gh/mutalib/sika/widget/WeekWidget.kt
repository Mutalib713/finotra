package gh.mutalib.sika.widget

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.WidgetFigures.Content
import gh.mutalib.sika.ledger.WidgetFigures.Day
import gh.mutalib.sika.parser.asCedis

/** "Last 7 days" (PLAN W3): the month's spending, the newest payment, and a bar for each day. */
class WeekWidget : CardProvider() {

    /** The shorter the card, the shorter its bars, or they would run up into the total. */
    override fun sizes(context: Context, data: CardData) = mapOf(
        SizeF(250f, 125f) to card(context, data.content, tallest = 20f, withDetail = false),
        SizeF(250f, 165f) to card(context, data.content, tallest = 56f, withDetail = true),
        SizeF(250f, 195f) to card(context, data.content, tallest = 84f, withDetail = true),
    )

    private fun card(context: Context, content: Content, tallest: Float, withDetail: Boolean) =
        RemoteViews(context.packageName, R.layout.widget_week).apply {
            setTextViewText(R.id.widget_heading, content.heading)
            setTextViewText(R.id.widget_spent, content.spentText)
            val newest = content.newest
            textOrHide(R.id.widget_newest_name, newest?.name)
            textOrHide(R.id.widget_newest_amount, newest?.amountText)
            textOrHide(R.id.widget_newest_detail, newest?.takeIf { withDetail }?.let { it.lead ?: it.detail })
            // Cleared first: redrawing a card adds to what is there, so without this the second
            // redraw would show fourteen bars.
            removeAllViews(R.id.widget_days)
            content.days.forEachIndexed { index, day ->
                addView(R.id.widget_days, bar(context, day, today = index == content.days.lastIndex, tallest))
            }
            setContentDescription(R.id.widget_days, content.days.joinToString { "${it.title}: ${it.spent.asCedis()}" })
            opensSika(context)
        }

    private fun bar(context: Context, day: Day, today: Boolean, tallest: Float) =
        RemoteViews(context.packageName, R.layout.widget_week_day).apply {
            // A day with nothing spent still gets a sliver, so the week reads as seven days.
            val height = (day.share * tallest).coerceAtLeast(3f)
            setViewLayoutHeight(R.id.widget_day_bar, height, TypedValue.COMPLEX_UNIT_DIP)
            setInt(
                R.id.widget_day_bar, "setBackgroundResource",
                if (today) R.drawable.widget_day_today else R.drawable.widget_day,
            )
            setTextViewText(R.id.widget_day_letter, if (today) bold(day.letter) else day.letter)
            setColor(
                R.id.widget_day_letter, "setTextColor",
                if (today) R.color.widget_text else R.color.widget_text_muted,
            )
        }

    private fun bold(text: String) = SpannableString(text).apply {
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
