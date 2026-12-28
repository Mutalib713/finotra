package gh.mutalib.sika.ui.report

import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.noMessage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.Warn

// What the marks on each chart mean, and the switch between the charts.

/**
 * The key (R2 check 4): what the pale bars are, and what the stripes mean. Only the entries
 * the chart is actually drawing — a key for marks that are not there is one more thing to read.
 */
@Composable
internal fun BarKey(s: PeriodSummary) {
    val pale = s.buckets.any { it.previous > 0 }
    val running = s.buckets.any { it.inProgress }
    if (!pale && !running) return
    Spacer(Modifier.height(9.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (pale) {
            LegendDot(Accent.copy(alpha = PALE_ALPHA))
            Text(
                paleName(s.period),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
            Spacer(Modifier.width(14.dp))
        }
        LegendDot(Accent)
        Text(
            if (s.period.mode == PeriodMode.ALL) "Spent" else "This ${s.period.mode.noun}",
            style = MaterialTheme.typography.bodySmall, color = TextMuted)
        if (running) {
            Spacer(Modifier.width(14.dp))
            Box(
                Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .soFar(Accent),
            )
            Spacer(Modifier.width(6.dp))
            Text("So far", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

/** Spent is the pinned accent, received is the muted grey — Mutalib's pick, 2026-12-06 (R4). */
@Composable
internal fun InOutKey() {
    Spacer(Modifier.height(9.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        LegendDot(Accent)
        Text("Spent", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Spacer(Modifier.width(14.dp))
        LegendDot(TextMuted)
        Text("Received", style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

@Composable
internal fun BalanceKey(s: PeriodSummary) {
    if (s.balanceLine.none { it.jump }) return
    Spacer(Modifier.height(9.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Warn))
        Spacer(Modifier.width(6.dp))
        Text(
            "Moved with ${noMessage(s.balanceOf?.let(Accounts::sentBy))}",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}

/** What the pale bars are, in words a reader can check against a calendar. */
private fun paleName(period: Period): String = when (period.mode) {
    PeriodMode.WEEK -> "Last week"
    PeriodMode.MONTH -> "Last month"
    PeriodMode.YEAR -> "Last year"
    PeriodMode.SEMESTER -> "Semester before"
    PeriodMode.CUSTOM -> "The ${period.length} days before"
    PeriodMode.ALL -> "Before"
}

@Composable
private fun LegendDot(colour: Color) {
    Box(
        Modifier
            .size(9.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(colour),
    )
    Spacer(Modifier.width(6.dp))
}

@Composable
internal fun ChartToggle(chart: ChartKind, onChart: (ChartKind) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(15.dp)).background(Border.copy(alpha = 0.5f)).padding(2.dp),
    ) {
        listOf(
            ChartKind.BARS to R.drawable.ic_chart_bars,
            ChartKind.IN_OUT to R.drawable.ic_chart_in_out,
            ChartKind.BALANCE to R.drawable.ic_chart_line,
            ChartKind.RING to R.drawable.ic_chart_donut,
        ).forEach { (kind, icon) ->
            val on = kind == chart
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .then(if (on) Modifier.background(Accent) else Modifier)
                    .clickable { onChart(kind) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = when (kind) {
                        ChartKind.BARS -> "Show spending bars"
                        ChartKind.IN_OUT -> "Show received and spent"
                        ChartKind.BALANCE -> "Show the balance over time"
                        ChartKind.RING -> "Show the ring"
                    },
                    tint = if (on) AccentContrast else TextMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
