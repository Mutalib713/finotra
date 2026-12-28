package gh.mutalib.sika.ui.report

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.drawText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gh.mutalib.sika.ledger.BalancePoint
import gh.mutalib.sika.ledger.BucketSpend
import gh.mutalib.sika.ui.theme.Warn
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextMuted

// The line chart of one account's balance over the period.

/**
 * The balance over time (R4), drawn ONLY from balances MTN printed.
 *
 * ⚠ **A step line, not a slope.** The balance does not drift between messages; it sits still
 * and then changes in one go when money moves. Joining the points with diagonals would draw
 * spending that happened gradually, which never happened. Each step is one message.
 *
 * ⚠ **A gap shows as the jump it is** (Mutalib's rule): where reconciliation found the balance
 * moved with no message, the step is drawn like any other and its point is marked in the
 * warning colour the gap card already uses. Nothing is smoothed over or filled in.
 */
@Composable
fun BalanceLine(
    points: List<BalancePoint>,
    buckets: List<BucketSpend>,
    edges: List<Long>,
    nowMillis: Long,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 190.dp,
    animated: Boolean = true,
    selected: Int? = null,
    onSelect: (Int?) -> Unit = {},
) {
    if (points.isEmpty() || edges.size < 2) return
    val line = Accent
    val warn = Warn
    val muted = TextMuted
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    // ⚠ bodySmall, not labelSmall: label styles here carry chip-wide letter-spacing.
    val tagStyle = MaterialTheme.typography.bodySmall.copy(color = muted, fontSize = 11.sp)

    // Where the finger is, while it is on the line. Cleared whenever what is drawn changes.
    var scrubX by remember(points) { mutableStateOf<Float?>(null) }

    // ⚠ The line draws itself in from the left, as a price chart does — once per period, and
    // not at all when Mutalib has turned motion off (`animated`).
    val reveal = remember(points) { Animatable(if (animated) 0f else 1f) }
    LaunchedEffect(points) {
        if (animated) reveal.animateTo(1f, tween(durationMillis = 650))
    }

    // The balance at a moment is the last one MTN printed AT OR BEFORE it — the step rule.
    fun indexAt(x: Float, width: Float): Int {
        val i = points.indexOfLast { xOf(it.at, edges, width) <= x + 0.5f }
        return if (i < 0) 0 else i
    }

    Column(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                // A tap reads one moment; tapping it again puts the latest balance back.
                .pointerInput(points, selected) {
                    detectTapGestures { tap ->
                        val i = indexAt(tap.x, size.width.toFloat())
                        if (i == selected) {
                            onSelect(null)
                        } else {
                            scrubX = tap.x
                            onSelect(i)
                        }
                    }
                }
                // ⚠ **Horizontal drags only.** The chart sits in a scrolling page, and a
                // sideways-only detector leaves an up-or-down swipe to the page, so the
                // report still scrolls when the swipe starts on the line.
                .pointerInput(points) {
                    var last: Int? = null
                    fun scrub(x: Float) {
                        val clamped = x.coerceIn(0f, size.width.toFloat())
                        scrubX = clamped
                        val i = indexAt(clamped, size.width.toFloat())
                        if (i != last) {
                            // One small tick per payment crossed, the way price charts do.
                            if (last != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            last = i
                            onSelect(i)
                        }
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { last = null; scrub(it.x) },
                        onDragEnd = { last = null },
                        onDragCancel = { last = null },
                    ) { change, _ ->
                        change.consume()
                        scrub(change.position.x)
                    }
                },
        ) {
            val tagRoom = 22.dp.toPx() // room above the high and below the low for their tags
            val low = points.minOf { it.balance }
            val high = points.maxOf { it.balance }
            val range = (high - low).coerceAtLeast(1L).toFloat()
            fun x(at: Long) = xOf(at, edges, size.width)
            // ⚠ **Scaled from the lowest balance to the highest, not from zero** — the price
            // chart's way, so a GHS 20 change on a GHS 900 balance is visible at all. The High
            // and Low tags carry the real figures, so nothing is hidden by not starting at 0.
            fun y(balance: Long) = if (high == low) {
                size.height / 2f
            } else {
                tagRoom + (size.height - 2 * tagRoom) * (1f - (balance - low) / range)
            }
            val end = x(nowMillis).coerceAtLeast(x(points.last().at))

            fun Path.trace() {
                points.forEachIndexed { i, p ->
                    if (i == 0) {
                        moveTo(x(p.at), y(p.balance))
                    } else {
                        // Flat to the moment of this message, then straight up or down.
                        lineTo(x(p.at), y(points[i - 1].balance))
                        lineTo(x(p.at), y(p.balance))
                    }
                }
                // The last balance holds until now, and no further: the rest of the period
                // has not happened, so the line stops rather than predicting it.
                lineTo(end, y(points.last().balance))
            }
            val path = Path().apply { trace() }
            val fill = Path().apply {
                trace()
                lineTo(end, size.height)
                lineTo(x(points.first().at), size.height)
                close()
            }

            clipRect(right = size.width * reveal.value) {
                // Where the period began — the dotted line a price chart draws at yesterday's
                // close, so above it reads as "more than I started with".
                val startY = y(points.first().balance)
                drawLine(
                    muted.copy(alpha = 0.45f),
                    start = Offset(0f, startY),
                    end = Offset(size.width, startY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
                // The same accent, fading to nothing — no colour the theme does not already have.
                drawPath(
                    fill,
                    Brush.verticalGradient(
                        listOf(line.copy(alpha = 0.34f), line.copy(alpha = 0f)),
                        startY = tagRoom,
                        endY = size.height,
                    ),
                )
                drawPath(
                    path,
                    line,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                points.forEach { p ->
                    if (p.jump) drawCircle(warn, radius = 4.dp.toPx(), center = Offset(x(p.at), y(p.balance)))
                }
            }

            // High and low, as figures, beside the points that reached them.
            fun tag(text: String, at: Offset, above: Boolean) {
                val laid = measurer.measure(text, tagStyle)
                val left = (at.x - laid.size.width / 2f).coerceIn(0f, size.width - laid.size.width)
                val top = if (above) at.y - laid.size.height - 5.dp.toPx() else at.y + 5.dp.toPx()
                drawText(laid, topLeft = Offset(left, top))
            }
            if (selected == null && reveal.value >= 1f && high != low) {
                val hi = points.first { it.balance == high }
                val lo = points.first { it.balance == low }
                tag("High ${high.asCedis()}", Offset(x(hi.at), y(high)), above = true)
                tag("Low ${low.asCedis()}", Offset(x(lo.at), y(low)), above = false)
            }

            // The finger's moment: a hairline down the chart and a dot riding the line.
            val point = selected?.let { points.getOrNull(it) }
            if (point != null) {
                val sx = scrubX ?: x(point.at)
                drawLine(
                    muted.copy(alpha = 0.6f),
                    start = Offset(sx, 0f),
                    end = Offset(sx, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
                val dot = Offset(sx, y(point.balance))
                drawCircle(line.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = dot)
                drawCircle(line, radius = 5.5.dp.toPx(), center = dot)
            }
        }
        Spacer(Modifier.height(8.dp))
        // The same slots and the same labels as the bars, so "Sep" sits under September.
        AxisLabels(buckets, selected = null, busiest = -1, gap = 0.dp, many = buckets.size > 8, gutter = false)
    }
}

/**
 * Where [at] falls across the width, with every bucket given an equal slot — the bars' slots —
 * and time running evenly inside each one. A plain time axis would put a 3-day "29–31" week
 * under a label drawn as wide as a 7-day one, and the two would disagree about where it is.
 */
private fun xOf(at: Long, edges: List<Long>, width: Float): Float {
    val slots = edges.size - 1
    if (at <= edges.first()) return 0f
    if (at >= edges.last()) return width
    val i = (0 until slots).first { at < edges[it + 1] }
    val inside = (at - edges[i]).toFloat() / (edges[i + 1] - edges[i]).coerceAtLeast(1L)
    return width * (i + inside) / slots
}

/**
 * Diagonal stripes in [colour] over a lighter wash of it — the "so far" bar (R2 check 3), and
 * the matching swatch in the key. Drawn rather than an image so it follows the theme.
 */
fun Modifier.soFar(colour: Color): Modifier = this.drawBehind {
    drawRect(colour.copy(alpha = colour.alpha * 0.45f))
    val step = 5.dp.toPx()
    val stroke = 1.6.dp.toPx()
    var x = -size.height
    while (x < size.width) {
        drawLine(
            colour,
            start = Offset(x, size.height),
            end = Offset(x + size.height, 0f),
            strokeWidth = stroke,
        )
        x += step
    }
}
