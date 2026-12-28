package gh.mutalib.sika.ui.report

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import gh.mutalib.sika.ledger.BucketSpend
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted

// What every chart on the report shares: the scale up the side, the grid and the labels underneath.

/**
 * The labels under the bars (R2 checks 1 and 5).
 *
 * ⚠ **Measured, not hoped.** Twelve month names at phone width leave each bar about 21dp, and
 * whether "May" fits in that depends on the font, the phone and the text-size setting. So each
 * label is measured against its real slot: the full label if every one fits, the one-letter
 * [BucketSpend.tiny] if not, and every other label if even that does not. Text never runs into
 * its neighbour, which is the failure the "Ma Se No" axis of the first Year build showed.
 */
@Composable
internal fun AxisLabels(
    buckets: List<BucketSpend>,
    selected: Int?,
    busiest: Int,
    gap: androidx.compose.ui.unit.Dp,
    many: Boolean,
    // False under a chart with no value axis, which starts at the card's edge.
    gutter: Boolean = true,
) {
    val gutterWidth = if (gutter) AXIS_WIDTH + AXIS_GAP else 0.dp
    val style = MaterialTheme.typography.bodySmall.let {
        if (many) it.copy(fontSize = 11.sp) else it
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val slotPx = with(density) {
            ((maxWidth - gutterWidth - gap * (buckets.size - 1)) / buckets.size).toPx()
        }
        val fit = remember(buckets, slotPx, style) {
            fun fits(texts: List<String?>) = texts.all { t ->
                t == null || measurer.measure(t, style).size.width <= slotPx
            }
            when {
                fits(buckets.map { it.label } + buckets.map { it.sub }) -> LabelFit.FULL
                fits(buckets.map { it.tiny }) -> LabelFit.TINY
                else -> LabelFit.ALTERNATE
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(gutterWidth)) // clears the axis gutter, when there is one
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                buckets.forEachIndexed { index, bucket ->
                    // A selected bar always keeps its label, even when the others are thinned —
                    // otherwise you can tap a bar and be shown a figure with no idea which day
                    // it belongs to.
                    val shown = when (fit) {
                        LabelFit.FULL -> bucket.label
                        LabelFit.TINY -> bucket.tiny
                        LabelFit.ALTERNATE ->
                            if (index % 2 == 1 && index != selected) "" else bucket.tiny
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            shown,
                            style = style,
                            // ⚠ Only ONE label is ever accent. The busiest bucket is
                            // highlighted by default, but the moment something is picked that
                            // highlight steps back — two accent labels at once and you cannot
                            // tell which one you chose. Caught on the device: Mon was busiest,
                            // Sun was selected, and both looked chosen.
                            color = when {
                                index == selected -> Accent
                                selected == null && index == busiest && bucket.amount > 0 -> Accent
                                else -> TextMuted
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (fit == LabelFit.FULL && buckets.any { it.sub != null }) {
                            Text(
                                bucket.sub ?: "",
                                style = style,
                                color = TextMuted.copy(alpha = 0.7f),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class LabelFit { FULL, TINY, ALTERNATE }

/** Three gridlines at the axis's three labels, as the bars use. */
@Composable
internal fun Gridlines() {
    val grid = Border
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        repeat(3) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(grid.copy(alpha = if (it == 2) 0.9f else 0.45f)),
            )
        }
    }
}

internal val AXIS_WIDTH = 34.dp
internal val AXIS_GAP = 7.dp

/** One rung of the value axis, in whole cedis — pesewas on an axis are noise. */
@Composable
internal fun AxisLabel(pesewas: Long) {
    Text(
        (pesewas / 100).toString(),
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted.copy(alpha = 0.75f),
        maxLines = 1,
    )
}

/**
 * Rounds up to the next 1, 2 or 5 times a power of ten — 9137 becomes 10000, 3400 becomes
 * 5000, 620 becomes 1000.
 *
 * This is what makes the gridlines land on numbers a person can hold: "100 / 50 / 0" rather
 * than "91.37 / 45.69 / 0". It also keeps the scale stable between neighbouring periods, so
 * two weeks of similar spending draw at the same size and can be compared by eye.
 */
internal fun niceCeiling(value: Long): Long {
    if (value <= 0) return 100
    val magnitude = Math.pow(10.0, floor(log10(value.toDouble()))).toLong().coerceAtLeast(1)
    val steps = ceil(value.toDouble() / magnitude)
    val rounded = when {
        steps <= 1 -> 1
        steps <= 2 -> 2
        steps <= 5 -> 5
        else -> 10
    }
    return rounded * magnitude
}

/** A bucket with real money in it never renders as nothing — a hairline is still a fact. */
internal fun fraction(value: Long, ceiling: Long): Float =
    if (value <= 0) 0f else (value.toFloat() / ceiling).coerceIn(0.035f, 1f)
