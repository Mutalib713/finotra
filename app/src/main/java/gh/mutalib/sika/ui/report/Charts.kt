package gh.mutalib.sika.ui.report

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import gh.mutalib.sika.ledger.BucketSpend
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted

// The bar charts: spending per day or week, and money in beside money out.

/**
 * The two charts, both drawn by hand — PLAN task 13, extended 2026-09-01.
 *
 * Mutalib asked to switch between them rather than choose one, which is the right call:
 * they answer different questions and neither can answer the other's. The bars say **when**
 * the money went, the ring says **what** it went on.
 */

/**
 * Spend per bucket, with the same bucket one period earlier drawn faintly behind it.
 *
 * ⚠ **The pale bar is data, not decoration**, and that is the whole point of it. Mutalib
 * sent a close-up of the reference chart on 2026-09-01 and said to trace it rather than
 * describe it. The detail that settles the design is that **the pale bars are different
 * heights from each other** — a plain track would be one constant height, so the pale bar
 * must be carrying a value. With the reference's own "Current" legend, that value is the
 * previous period.
 *
 * So this Wednesday's bar sits in front of last Wednesday's, and the chart answers a
 * question the ring cannot: *is this week worse than the last one, and on which day*.
 *
 * ⚠ It degrades honestly. On "All time" there is no previous period, so nothing pale is
 * drawn — rather than inventing a comparison against nothing.
 */
@Composable
fun BucketBars(
    buckets: List<BucketSpend>,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 118.dp,
    selected: Int? = null,
    onSelect: (Int?) -> Unit = {},
    /** Stripe the bar still running. Off where there is no key to explain the stripes. */
    markRunning: Boolean = true,
) {
    if (buckets.isEmpty()) return
    // Both series share one scale, or the comparison is a lie: a taller pale bar has to mean
    // more money, not a different axis.
    val tallest = buckets.maxOf { maxOf(it.amount, it.previous) }
    // ⚠ The axis tops out at a ROUND number, not at the tallest bar. Scaling to the data
    // means the top gridline reads "GHS 91.37", which is a number nobody can measure
    // against — and it makes every chart a different scale, so two weeks cannot be compared
    // by eye. A round ceiling is what turns bars into a graph.
    val ceiling = niceCeiling(tallest).coerceAtLeast(1L)
    val hasPrevious = buckets.any { it.previous > 0 }
    val busiest = buckets.indexOfFirst { it.amount == buckets.maxOf { b -> b.amount } }
    val accent = Accent
    val grid = Border
    // ⚠ Twelve months is "many" (R2 check 5). The gap and the type shrink a step so a Year
    // report's labels get the room they need; how much room they actually have is then
    // MEASURED below, not assumed.
    val many = buckets.size > 8
    val gap = if (many) 3.dp else 6.dp

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(height)) {
            // The value axis. Three labels only — top, middle, nothing at the floor beyond
            // a zero — because a money chart read at a glance needs a sense of scale, not a
            // readable value for every bar. The exact figures live in the list below.
            Column(
                Modifier.fillMaxHeight().width(AXIS_WIDTH),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                AxisLabel(ceiling)
                AxisLabel(ceiling / 2)
                AxisLabel(0)
            }
            Spacer(Modifier.width(AXIS_GAP))

            Box(Modifier.weight(1f).fillMaxHeight()) {
                // Gridlines sit behind the bars, at the same three heights as the labels.
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    repeat(3) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(grid.copy(alpha = if (it == 2) 0.9f else 0.45f)),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    buckets.forEachIndexed { index, bucket ->
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                // The whole column is the target, not the bar. A quiet day
                                // draws a 4dp stub, and asking anyone to hit that is asking
                                // them to stop trying.
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { onSelect(if (selected == index) null else index) },
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            // The taller of the two sets the column height; the solid bar is
                            // drawn over the pale one from the baseline up.
                            val tall = maxOf(bucket.amount, bucket.previous)
                            Box(
                                Modifier
                                    .fillMaxWidth(BAR_WIDTH)
                                    .fillMaxHeight(fraction(tall, ceiling)),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                // Everything except the chosen bar steps back, rather than
                                // the chosen one lighting up: dimming the rest keeps the
                                // scale readable, while a brighter single bar would change
                                // the only thing the eye uses to compare heights.
                                val dim = selected != null && selected != index
                                if (hasPrevious) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(
                                                accent.copy(alpha = if (dim) 0.09f else PALE_ALPHA),
                                            ),
                                    )
                                }
                                val solid = if (dim) accent.copy(alpha = 0.38f) else accent
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(
                                            if (tall > 0) bucket.amount.toFloat() / tall else 0f,
                                        )
                                        .clip(RoundedCornerShape(7.dp))
                                        // ⚠ The bar still running is STRIPED (R2 check 3): its
                                        // day, week or month is not over, so its height is
                                        // "so far". Same colour, so it is still plainly this
                                        // period's money; the stripes are what say unfinished.
                                        .then(
                                            if (markRunning && bucket.inProgress) Modifier.soFar(solid)
                                            else Modifier.background(solid),
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        AxisLabels(buckets, selected, busiest, gap, many)
    }
}

/**
 * Money in against money out, bar by bar (R4).
 *
 * ⚠ **Colours are Mutalib's pick, 2026-12-06: out is the pinned accent, in is the existing
 * muted grey ([TextMuted]). No new colour enters the app.** Out takes the accent because
 * spending is what this app exists to explain; money in is context beside it.
 *
 * Two bars per slot, side by side, on one shared round-numbered scale — stacked bars would
 * make "which was bigger" a question about lengths that do not start at the same line.
 */
@Composable
fun InOutBars(
    buckets: List<BucketSpend>,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 118.dp,
    selected: Int? = null,
    onSelect: (Int?) -> Unit = {},
) {
    if (buckets.isEmpty()) return
    val ceiling = niceCeiling(buckets.maxOf { maxOf(it.amount, it.moneyIn) }).coerceAtLeast(1L)
    val busiest = -1 // no default highlight: two series, so "busiest" has no single meaning
    val many = buckets.size > 8
    val gap = if (many) 3.dp else 6.dp
    val outColour = Accent
    val inColour = TextMuted
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(height)) {
            Column(
                Modifier.fillMaxHeight().width(AXIS_WIDTH),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                AxisLabel(ceiling)
                AxisLabel(ceiling / 2)
                AxisLabel(0)
            }
            Spacer(Modifier.width(AXIS_GAP))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Gridlines()
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    buckets.forEachIndexed { index, bucket ->
                        val dim = selected != null && selected != index
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { onSelect(if (selected == index) null else index) },
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Row(
                                Modifier.fillMaxWidth(0.84f).fillMaxHeight(),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                listOf(bucket.amount to outColour, bucket.moneyIn to inColour)
                                    .forEach { (value, colour) ->
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight(fraction(value, ceiling))
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(
                                                    if (dim) colour.copy(alpha = 0.35f) else colour,
                                                ),
                                        )
                                    }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        AxisLabels(buckets, selected, busiest, gap, many)
    }
}

/** How strongly the previous-period bar is drawn. Shared with the key, so the two match. */
const val PALE_ALPHA = 0.20f

/** The bar fills this much of its slot. Taken from the reference, which leaves real air. */
private const val BAR_WIDTH = 0.72f
