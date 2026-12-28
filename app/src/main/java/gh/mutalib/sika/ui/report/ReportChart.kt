package gh.mutalib.sika.ui.report

import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ui.home.ACCRA
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.BalancePoint
import gh.mutalib.sika.ledger.BucketSpend
import java.time.Instant
import gh.mutalib.sika.ledger.BucketUnit
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import java.time.LocalDate
import kotlin.math.abs

// The card that holds the report's chart: which chart, what a tapped bar or point says, and its key.

/** Which chart is on screen. Mutalib's request, 2026-09-01: switch, do not choose. */
enum class ChartKind {
    BARS,

    /** Money in beside money out, bar by bar (R4). */
    IN_OUT,

    /** One account's printed balance over the period (R4). */
    BALANCE,
    RING,
}

/**
 * The chart, and the control that swaps it.
 *
 * The bars answer *when* the money went and the ring answers *what* it went on. Neither can
 * answer the other's question, which is exactly why this is a switch and not a decision.
 */
@Composable
internal fun ChartCard(
    s: PeriodSummary,
    chart: ChartKind,
    mode: PeriodMode,
    pickedBar: Int?,
    pickedSlice: Int?,
    pickedPoint: Int?,
    animated: Boolean,
    onChart: (ChartKind) -> Unit,
    onPickBar: (Int?) -> Unit,
    onPickSlice: (Int?) -> Unit,
    onPickPoint: (Int?) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(15.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            val bar = pickedBar?.let { s.buckets.getOrNull(it) }
            val point = pickedPoint?.let { s.balanceLine.getOrNull(it) }
            Column(Modifier.weight(1f)) {
                if ((chart == ChartKind.BARS || chart == ChartKind.IN_OUT) && bar != null) {
                    BarReadout(bar, s.period)
                } else if (chart == ChartKind.BALANCE && s.balanceLine.isNotEmpty()) {
                    BalanceHeader(s, point)
                } else {
                    Text(
                        when (chart) {
                            ChartKind.BARS -> when (s.period.bucketUnit) {
                                BucketUnit.DAY -> "Day by day"
                                BucketUnit.WEEK -> "Week by week"
                                BucketUnit.MONTH -> "Month by month"
                            }
                            ChartKind.IN_OUT -> "Received and spent"
                            ChartKind.BALANCE -> "Balance"
                            ChartKind.RING -> "How you spent your money"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )
                    val hint = when (chart) {
                        ChartKind.BARS, ChartKind.IN_OUT -> "Tap a bar for its figures"
                        ChartKind.BALANCE -> "As the messages print it"
                        ChartKind.RING -> null
                    }
                    if (hint != null) {
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted.copy(alpha = 0.75f),
                        )
                    }
                }
            }
            ChartToggle(chart, onChart)
        }
        when (chart) {
            ChartKind.BARS -> BarKey(s)
            ChartKind.IN_OUT -> InOutKey()
            ChartKind.BALANCE -> BalanceKey(s)
            ChartKind.RING -> Unit
        }
        Spacer(Modifier.height(14.dp))
        when (chart) {
            ChartKind.BARS -> BucketBars(
                buckets = s.buckets,
                selected = pickedBar,
                onSelect = onPickBar,
            )
            ChartKind.IN_OUT -> InOutBars(
                buckets = s.buckets,
                selected = pickedBar,
                onSelect = onPickBar,
            )
            ChartKind.BALANCE -> if (s.balanceLine.isEmpty()) {
                Text(
                    "Finotra found no balance in these messages, so there is no line to draw.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            } else {
                fun millis(d: LocalDate) = d.atStartOfDay(ACCRA).toInstant().toEpochMilli()
                val now = System.currentTimeMillis()
                // ⚠ **A period still running ends at NOW, at the right edge**, the way a price
                // chart does. Drawn to the end of the month, 6 days of December filled the
                // first fifth and left four empty weeks — a chart mostly about nothing. The
                // slots that have not started are dropped, and the last edge is this moment.
                val slots = s.period.buckets().filter { millis(it.start) < now }
                val ends = if (slots.isEmpty()) 0L else minOf(millis(slots.last().endExclusive), now)
                BalanceLine(
                    points = s.balanceLine,
                    buckets = s.buckets.take(slots.size),
                    edges = if (slots.isEmpty()) emptyList() else slots.map { millis(it.start) } + ends,
                    nowMillis = now,
                    animated = animated,
                    selected = pickedPoint,
                    onSelect = onPickPoint,
                )
                // ⚠ One account's line, never several added up: their balances move at different
                // moments and a sum of them would be a figure no message printed. So it is named.
                val whose = s.balanceOf
                if (whose != null && s.balanceLines.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "This line is ${Accounts.label(whose)} only. Choose another account at the " +
                            "top to see its line.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
            ChartKind.RING -> {
                CategoryRing(
                    slices = s.slices,
                    total = s.moneyOut,
                    selected = pickedSlice,
                    onSelect = onPickSlice,
                )
                RingLegend(s.slices, selected = pickedSlice, onSelect = onPickSlice)
            }
        }
    }
}

/**
 * What a tapped bar says (R2 check 2): its days, money out, money in, and the change.
 *
 * ⚠ The figure sits where the title was, not in a floating bubble over the chart. A tooltip
 * pinned to a bar covers its neighbours — the ones you are comparing it against — which is
 * the only reason to tap it.
 */
@Composable
private fun BarReadout(bar: BucketSpend, period: Period) {
    Text(
        if (bar.inProgress) "${bar.title} · so far" else bar.title,
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
    )
    Spacer(Modifier.height(2.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(bar.amount.asCedis(), style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.width(6.dp))
        Text("spent", style = MaterialTheme.typography.bodyMedium, color = TextMuted,
            modifier = Modifier.padding(bottom = 3.dp))
    }
    Text(
        "${bar.moneyIn.asCedis()} received",
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    val change = bar.change
    Text(
        when {
            change == null -> "Nothing on record before it to compare with"
            change == 0L -> "Same as ${bar.compareTitle}"
            else -> "${if (change > 0) "+" else "−"}${abs(change).asCedis()} on ${bar.compareTitle}" +
                // The days are named either way; "the same days" says why they are not
                // the whole slot while this one is still running.
                if (bar.comparePartly) ", the same days" else ""
        },
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
    )
}

/**
 * The figure above the balance line, the way a price chart does it: the balance large, and how
 * far it has moved since the start of the line. With a finger on the line it follows the
 * finger; with none, it shows the latest balance.
 *
 * ⚠ **Always four lines tall.** The warning line is drawn empty rather than left out, so the
 * chart does not jump up and down under a sliding finger as it crosses a flagged point.
 */
@Composable
private fun BalanceHeader(s: PeriodSummary, picked: BalancePoint?) {
    val first = s.balanceLine.first()
    val p = picked ?: s.balanceLine.last()
    val running = s.period.contains(LocalDate.now(ACCRA))
    val time = POINT_TIME.format(Instant.ofEpochMilli(p.at).atZone(ACCRA))
    Text(
        when {
            picked == null && running -> "Latest balance · slide along the line"
            picked == null -> "Balance at the end · slide along the line"
            p.opening -> "Carried in from before"
            p.who != null -> "$time · after ${p.who}"
            else -> time
        },
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(2.dp))
    Text(p.balance.asCedis(), style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
    val change = p.balance - first.balance
    val since = DAY_SHORT.format(Instant.ofEpochMilli(first.at).atZone(ACCRA))
    Text(
        when {
            s.balanceLine.size == 1 -> "The only balance printed here"
            p === first -> "Where the line starts"
            change == 0L -> "No change since $since"
            else -> {
                // A percentage only when there was something to take it of.
                val pct = if (first.balance > 0) " (${abs(change) * 100 / first.balance}%)" else ""
                "${if (change > 0) "Up" else "Down"} ${abs(change).asCedis()}$pct since $since"
            }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
        maxLines = 1,
    )
    Text(
        if (p.jump) "Moved before this with no message" else "",
        style = MaterialTheme.typography.bodySmall,
        color = Warn,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private val DAY_SHORT = java.time.format.DateTimeFormatter.ofPattern("d MMM")

private val POINT_TIME = java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mma")
