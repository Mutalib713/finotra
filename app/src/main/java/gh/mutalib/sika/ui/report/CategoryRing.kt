package gh.mutalib.sika.ui.report

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.hypot
import gh.mutalib.sika.ledger.CategorySlice
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.categoryColor

// The ring of spending by category, and the names beside it.

/**
 * The category ring.
 *
 * ⚠ **Capped at five slices plus a merged remainder**, and that cap is why this is defensible
 * at all. I argued against a ring twice, on two grounds: past five or six slices the angles
 * stop resolving, and a single-hue palette cannot supply distinguishable colours. Moving to
 * the nine measured hues removed the second objection outright and this cap removes the
 * first. The full list below still carries every category, so the cap hides nothing.
 *
 * Gaps between segments are deliberate: touching arcs of similar lightness read as one shape,
 * and the gap is what makes the boundary a boundary.
 *
 * **Tap a slice for its figure**, the same gesture as the bars. A ring is good at "roughly
 * what share" and bad at "exactly how much", so the tap is not a nicety — it supplies the one
 * thing the shape genuinely cannot.
 */
@Composable
fun CategoryRing(
    slices: List<CategorySlice>,
    total: Long,
    modifier: Modifier = Modifier,
    selected: Int? = null,
    onSelect: (Int?) -> Unit = {},
) {
    if (slices.isEmpty() || total <= 0) return
    val parts = ringParts(slices)
    val colors = parts.map { categoryColor(it.first) }
    val track = Border
    val thickness = 30.dp

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .size(196.dp)
                .pointerInput(parts, selected) {
                    detectTapGestures { tap ->
                        val hit = sliceAt(tap, size.width.toFloat(), thickness.toPx(), parts, total)
                        // ⚠ **Dismiss first.** Mutalib's rule, 2026-09-01: while a figure is
                        // showing, ANY tap clears it — the same slice, a different slice, or
                        // the middle. Only a tap on a clean ring picks something.
                        //
                        // It costs a tap to move between slices, and that is the trade he
                        // asked for: on a ring the segments are wedges that meet at a point,
                        // so a thumb aiming at one regularly lands on its neighbour. Under
                        // select-on-tap that mis-hit silently swaps the figure for a
                        // different category's and looks like the right answer. Under
                        // dismiss-first the worst a mis-hit does is close the readout.
                        onSelect(if (selected == null) hit else null)
                    }
                },
        ) {
            val t = thickness.toPx()
            val arcSize = Size(size.width - t, size.height - t)
            val topLeft = Offset(t / 2, t / 2)
            drawArc(
                color = track.copy(alpha = 0.5f),
                startAngle = 0f, sweepAngle = 360f, useCenter = false,
                topLeft = topLeft, size = arcSize, style = Stroke(width = t),
            )
            val gap = 2.2f
            var angle = -90f
            parts.forEachIndexed { index, (_, amount) ->
                val sweep = 360f * (amount.toFloat() / total)
                if (sweep > gap) {
                    // Everything except the chosen slice steps back, matching the bars.
                    val dim = selected != null && selected != index
                    drawArc(
                        color = if (dim) colors[index].copy(alpha = 0.30f) else colors[index],
                        startAngle = angle + gap / 2,
                        sweepAngle = sweep - gap,
                        useCenter = false,
                        topLeft = topLeft, size = arcSize,
                        // The chosen slice is drawn thicker, so it reads as picked even in a
                        // photograph, where opacity alone is hard to judge.
                        style = Stroke(width = if (selected == index) t * 1.16f else t),
                    )
                }
                angle += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val pick = selected?.let { parts.getOrNull(it) }
            Text(
                pick?.first?.uppercase() ?: "TOTAL SPENT",
                style = LabelStyle,
                color = if (pick != null) categoryColor(pick.first) else TextMuted,
            )
            Spacer(Modifier.height(3.dp))
            Text((pick?.second ?: total).asCedis(), style = StatMoneyStyle, color = TextPrimary)
            if (pick != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "${Math.round(pick.second * 100.0 / total)}% of total",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
    }
}

/** The ring's slices: the top five, plus everything else merged into one. */
fun ringParts(slices: List<CategorySlice>): List<Pair<String, Long>> {
    // "Other" is also a category of its own. It always goes in with the rest, or a ring could show
    // two slices called "Other".
    val (other, named) = slices.partition { it.label == OTHER_SLICE }
    val rest = named.drop(RING_SLICES).sumOf { it.amount } + other.sumOf { it.amount }
    val shown = named.take(RING_SLICES).map { it.label to it.amount }
    return if (rest > 0) shown + (OTHER_SLICE to rest) else shown
}

private const val OTHER_SLICE = "Other"

/**
 * Which slice a tap landed on, or null.
 *
 * ⚠ Taps inside the hole and outside the ring return null on purpose. The middle of a donut
 * is the one place a finger lands by accident, and treating that as "you chose the first
 * slice" would be a silent lie about what was picked.
 *
 * Angles are measured from twelve o'clock, because that is where the first segment starts.
 * `atan2` measures from three o'clock, hence the 90 degree shift.
 */
private fun sliceAt(
    tap: Offset,
    widthPx: Float,
    thicknessPx: Float,
    parts: List<Pair<String, Long>>,
    total: Long,
): Int? {
    val centre = widthPx / 2f
    val dx = tap.x - centre
    val dy = tap.y - centre
    val radius = hypot(dx, dy)
    val inner = centre - thicknessPx
    if (radius < inner || radius > centre) return null

    var degrees = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
    if (degrees < 0f) degrees += 360f

    var walked = 0f
    parts.forEachIndexed { index, (_, amount) ->
        val sweep = 360f * (amount.toFloat() / total)
        if (degrees >= walked && degrees < walked + sweep) return index
        walked += sweep
    }
    return null
}

/** The ring's legend — the three biggest, named and measured. Tappable, like the ring. */
@Composable
fun RingLegend(
    slices: List<CategorySlice>,
    modifier: Modifier = Modifier,
    selected: Int? = null,
    onSelect: (Int?) -> Unit = {},
) {
    val parts = ringParts(slices)
    Row(
        modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        parts.take(3).forEachIndexed { index, pair ->
            Row(
                Modifier
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(9.dp))
                    // Same rule as the ring itself, or the two would disagree about what a
                    // tap means while a figure is on screen.
                    .clickable { onSelect(if (selected == null) index else null) }
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(categoryColor(pair.first)),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    pair.first,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected == index) TextPrimary else TextMuted,
                )
            }
        }
    }
}

private const val RING_SLICES = 5
