package gh.mutalib.sika.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import gh.mutalib.sika.MainActivity
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.WidgetFigures.Limit
import gh.mutalib.sika.ledger.WidgetFigures.Newest
import gh.mutalib.sika.ui.theme.categoryIcon
import gh.mutalib.sika.ui.theme.incomingIcon

/*
 * Small steps the home-screen cards share (PLAN W3).
 *
 * ⚠ Colours are always set by resource id, never as a resolved number. The launcher looks the id
 * up in ITS context, so a card follows the phone's light or dark setting at the moment it is
 * drawn. A number worked out here would be frozen at whatever theme Sika happened to be in.
 */

/**
 * The request code of the "open Sika" tap. Its own number, because Android treats two
 * PendingIntents for MainActivity with the same code as the SAME one, and FLAG_UPDATE_CURRENT
 * would then overwrite a notification's extras (the monthly report's month, say) with this one's.
 */
private const val OPEN_REQUEST = 20_261_215

/**
 * Makes the whole card open Sika. The root carries `android:id/background`, the id Android 12+
 * looks for to round the card and to animate it into the app.
 */
internal fun RemoteViews.opensSika(context: Context) {
    val open = PendingIntent.getActivity(
        context,
        OPEN_REQUEST,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    setOnClickPendingIntent(android.R.id.background, open)
}

internal fun RemoteViews.textOrHide(id: Int, text: String?) {
    setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
    if (text != null) setTextViewText(id, text)
}

internal fun RemoteViews.tint(id: Int, colour: Int) = setColorStateList(id, "setImageTintList", colour)

/** Fills a bar or a ring. In Warn from 80%, as on Home's Limits card; past 100% it stays full. */
internal fun RemoteViews.limitProgress(id: Int, limit: Limit) {
    setProgressBar(id, 100, limit.percent.coerceIn(0, 100), false)
    setColorStateList(
        id, "setProgressTintList",
        if (limit.alerting) R.color.widget_warn else R.color.widget_accent,
    )
    setContentDescription(id, "${limit.percent}% of your ${limit.category} limit used")
}

/** The newest payment's icon: the question mark while it waits, then whatever it turned out to be. */
internal fun newestIcon(newest: Newest): Int = when {
    newest.needsCategory -> categoryIcon(null)
    newest.moved -> R.drawable.ic_wallet
    newest.incoming -> incomingIcon()
    // No category and none needed: all of it was lent or paid back.
    newest.category == null -> R.drawable.ic_people
    else -> categoryIcon(newest.category)
}
