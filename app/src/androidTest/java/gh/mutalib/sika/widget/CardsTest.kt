package gh.mutalib.sika.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.drawable.toBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.OneTap
import gh.mutalib.sika.ledger.WidgetFigures
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PLAN W3 — builds each home-screen card the way a launcher does.
 *
 * A widget may only use some of Android's views and setters. A forbidden one compiles, passes
 * every laptop test, and shows "Can't load widget" on the phone. `apply` throws on it here instead.
 */
@RunWith(AndroidJUnit4::class)
class CardsTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private val cards = listOf(SikaWidget(), WeekWidget(), OneTapWidget(), SquareWidget())

    private val newest = WidgetFigures.Newest(
        name = "TEST SHOP", amountText = "−GHS 35.00", lead = "Needs a category", detail = "MTN · 4:40PM",
        needsCategory = true, guessed = false, incoming = false, moved = false, category = null,
    )
    private val content = WidgetFigures.Content(
        month = "DECEMBER", spent = 12_575, spentText = "GHS 125.75", caption = "Spent this month", notes = null,
        newest = newest,
        limit = WidgetFigures.Limit("Food", "GHS 24.25 left", percent = 82, alerting = true),
        days = List(7) { WidgetFigures.Day("M", "Mon", it * 100L, it / 6f) },
    )
    private val empty = content.copy(newest = null, limit = null)

    private fun data(content: WidgetFigures.Content = this.content, oneTap: OneTap.State = OneTap.State.Clear) =
        CardData(content, oneTap, listOf("Food", "Transport", "Data"))

    /** Drawn, then redrawn over itself, which is what happens after every save. */
    private fun drawnTwice(card: CardProvider, data: CardData): View {
        val parent = FrameLayout(context)
        val view = card.views(context, data).apply(context, parent)
        card.views(context, data).reapply(context, view)
        return view
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()

    @Test
    fun everyCardDrawsFullAndEmpty() {
        cards.forEach { card ->
            listOf(content, empty).forEach { drawnTwice(card, data(it)) }
        }
        assertEquals("GHS 125.75", drawnTwice(SikaWidget(), data()).text(R.id.widget_spent))
    }

    @Test
    fun aRedrawnWeekStillHasSevenBars() {
        val days = drawnTwice(WeekWidget(), data()).findViewById<ViewGroup>(R.id.widget_days)
        assertEquals(7, days.childCount)
    }

    @Test
    fun theOneTapCardShowsTheButtonsOfItsState() {
        val ask = OneTap.State.Ask(1, "TEST SHOP", "−GHS 35.00", "4:40PM · What was it for?")
        assertEquals(listOf("Food", "Transport", "Data", "More"), buttons(ask))
        assertEquals(listOf("Undo", "Next"), buttons(OneTap.State.Done(1, "TEST SHOP", "−GHS 35.00", "Food", waiting = 2)))
        assertEquals(listOf("Undo"), buttons(OneTap.State.Done(1, "TEST SHOP", "−GHS 35.00", "Food", waiting = 0)))
        assertEquals(emptyList<String>(), buttons(OneTap.State.Clear))
    }

    /** The icon files are white. Seen on the emulator, 2026-12-22: untinted, they vanish on the button. */
    @Test
    fun theOneTapIconsTakeTheAccentColour() {
        val ask = OneTap.State.Ask(1, "TEST SHOP", "−GHS 35.00", "4:40PM · What was it for?")
        val icons = buttonViews(ask).map { it.compoundDrawables[1].toBitmap() }
        val accent = context.getColor(R.color.widget_accent)
        icons.forEach { icon ->
            val solid = IntArray(icon.width * icon.height)
                .also { icon.getPixels(it, 0, icon.width, 0, 0, icon.width, icon.height) }
                .filter { Color.alpha(it) == 255 }
            assertEquals(setOf(accent), solid.toSet())
        }
    }

    /**
     * Each version of each card, in the smallest space it is meant for: every line of text is whole
     * and on the card, and nothing covers it.
     */
    @Test
    fun nothingIsCutOrCoveredAtAnySizeACardIsDrawnFor() {
        val density = context.resources.displayMetrics.density
        val longest = OneTap.State.Ask(1, "TEST SHOP", "−GHS 35.00", "Guessed — not checked · TESTPAY · 21 Dec, 4:12PM · What was it for?")
        val problems = cards.flatMap { card ->
            card.sizes(context, data(oneTap = longest)).flatMap { (size, version) ->
                val view = version.apply(context, FrameLayout(context)) as ViewGroup
                view.measure(exactly(size.width * density), exactly(size.height * density))
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                squeezed(view).map { "${card.javaClass.simpleName} at $size: $it" }
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    /** A launcher can't be allowed to give a card less room than its smallest version needs. */
    @Test
    fun noCardCanBeShrunkBelowItsSmallestVersion() {
        val density = context.resources.displayMetrics.density
        val infos = AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(context.packageName, null)
        cards.forEach { card ->
            val info = infos.single { it.provider.className == card.javaClass.name }
            val smallest = card.sizes(context, data()).keys.minBy { it.height }
            assertEquals(card.javaClass.simpleName, smallest.height, info.minResizeHeight / density, 0.5f)
            assertEquals(card.javaClass.simpleName, smallest.width, info.minResizeWidth / density, 0.5f)
        }
    }

    private fun squeezed(card: ViewGroup): List<String> {
        val whole = Rect(0, 0, card.width, card.height)
        val seen = card.shownParts().map { part ->
            val box = Rect(0, 0, part.width, part.height).also { card.offsetDescendantRectToMyCoords(part, it) }
            Triple((part as? TextView)?.text?.toString() ?: "a bar", box, part)
        }
        return seen.flatMapIndexed { i, (name, box, part) ->
            val cut = part is TextView && part.height < part.layout.height
            val covered = seen.drop(i + 1).filter { Rect.intersects(box, it.second) }.map { "$name meets ${it.first}" }
            covered + listOfNotNull("$name is cut".takeIf { cut }, "$name is off the card".takeIf { !whole.contains(box) })
        }
    }

    private fun exactly(pixels: Float) = View.MeasureSpec.makeMeasureSpec(pixels.toInt(), View.MeasureSpec.EXACTLY)

    /** The lines of text, and the week's bars. */
    private fun ViewGroup.shownParts(): List<View> =
        (0 until childCount).map { getChildAt(it) }.filter { it.visibility == View.VISIBLE }.flatMap { child ->
            when {
                child is ViewGroup -> child.shownParts()
                child is TextView && child.text.isNotEmpty() || child.id == R.id.widget_day_bar -> listOf(child)
                else -> emptyList()
            }
        }

    private fun buttons(state: OneTap.State) = buttonViews(state).map { it.text.toString() }

    private fun buttonViews(state: OneTap.State): List<TextView> {
        val row = drawnTwice(OneTapWidget(), data(oneTap = state)).findViewById<ViewGroup>(R.id.widget_buttons)
        return (0 until row.childCount).map { row.getChildAt(it).findViewById(R.id.widget_button) }
    }
}
