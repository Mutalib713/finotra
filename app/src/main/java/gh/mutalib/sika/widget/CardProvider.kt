package gh.mutalib.sika.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.util.SizeF
import android.widget.RemoteViews
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.goAsyncIO
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.OneTap
import gh.mutalib.sika.ledger.WidgetFigures
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.ui.home.ACCRA

/**
 * What Sika's home-screen cards have in common (PLAN W3). Each card is one small class that says
 * how it looks; this one does the asking, the reading and the handing over.
 *
 * ### In plain words
 *
 * A widget is a small card Sika leaves on the phone's home screen. The home screen (the
 * "launcher") is a different app, so Sika cannot draw on it directly. Instead Sika hands it a
 * finished description of the card — a [RemoteViews]: "this text here, that text there, open
 * Sika when tapped" — and the launcher draws that. Sika is not running while the card is on
 * screen; the card only changes when Sika hands over a new description.
 *
 * ### Built with Android's own AppWidgetProvider, not Jetpack Glance
 *
 * [AppWidgetProvider] and [RemoteViews] are part of Android itself, so the cards add no library
 * (PLAN W1 records what Glance would cost and gain). The price is that a card is an XML layout
 * (`res/layout/widget_*.xml`), not Compose, and can only use the handful of view types Android
 * allows in a widget.
 *
 * ⚠ **Reads the local database only.** No network, no permission of its own.
 */
abstract class CardProvider : AppWidgetProvider() {

    /** This card, filled in, once for each size it is drawn for. The size is the smallest space that version fits. */
    abstract fun sizes(context: Context, data: CardData): Map<SizeF, RemoteViews>

    /** All of them together; the launcher shows the largest that fits the space he gave the card. */
    fun views(context: Context, data: CardData) = RemoteViews(sizes(context, data))

    /**
     * Android asking for a fresh card: when it is first placed, once an hour, and after the
     * phone restarts. Runs on the MAIN thread with a few seconds' allowance, so the database
     * read goes to an IO thread through [goAsyncIO], which keeps the broadcast open until done.
     */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        goAsyncIO("widget: update failed") {
            if (appWidgetIds.isNotEmpty()) draw(app, appWidgetIds, CardData.read(app))
        }
    }

    /** The copies of this card on the home screen; empty when he hasn't placed one. */
    fun placedIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, javaClass))

    fun draw(context: Context, ids: IntArray, data: CardData) {
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views(context, data))
        Log.i(TAG, "widget: redrew ${ids.size} ${javaClass.simpleName}")
    }
}

/** Everything the cards are drawn from, read once for all of them. */
class CardData(
    val content: WidgetFigures.Content,
    val oneTap: OneTap.State,
    /** The categories on the one-tap card's buttons. */
    val choices: List<String>,
) {
    companion object {

        /** The same reads Home combines (HomeViewModel.state), one-shot instead of live. */
        suspend fun read(context: Context): CardData {
            val db = SikaDatabase.get(context)
            AccountNames.set(db.senders().all(), db.lines().all())
            val all = db.transactions().allChronological()
            val items = db.items().all().groupBy { it.transactionId }
            val categories = db.categories().all()
            val debts = DebtBook(db.debts().all())
            val today = today(ACCRA)
            return CardData(
                content = WidgetFigures.build(
                    all, items, categories, CashBook(db.cash().all(), db.cash().start()), debts, today, ACCRA,
                ),
                oneTap = OneTap.state(
                    all, items, debts, OneTapMemory.last(context), System.currentTimeMillis(), today, ACCRA,
                ),
                choices = OneTap.choices(categories, CategoryPrompt.MAX_QUICK_CATEGORIES),
            )
        }
    }
}
