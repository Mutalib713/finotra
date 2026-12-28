package gh.mutalib.sika.ui.report

import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.LeftNow
import gh.mutalib.sika.ui.home.ACCRA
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.ThemeToggle
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.BalanceStyle
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate

// The top of the report: past reports, the arrows between periods, the mode switch and the two totals.

/** The way into every past report from here (R5). The same screen Settings opens. */
@Composable
internal fun PastReportsLink(onClick: () -> Unit) {
    Row(
        Modifier
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_clock),
            contentDescription = null,
            tint = Accent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text("Past reports", style = MaterialTheme.typography.bodyMedium, color = Accent)
    }
}

@Composable
internal fun PeriodHeader(
    label: String,
    steppable: Boolean,
    canStepForward: Boolean,
    onStep: (Long) -> Unit,
    custom: Boolean,
    onPickRange: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            // On a custom range the title IS the dates, so tapping it changes them.
            modifier = Modifier
                .weight(1f)
                .then(if (custom) Modifier.clickable(onClick = onPickRange) else Modifier),
        )
        ThemeToggle()
        // ⚠ Custom is a calendar here rather than a sixth segment below (R1). Six labels do
        // not fit one row at phone width without "Semester" being cut, and a range is a
        // different kind of choice anyway: you pick days, not a mode.
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .then(if (custom) Modifier.background(Accent) else Modifier)
                .clickable(onClick = onPickRange),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_calendar),
                contentDescription = "Pick your own dates",
                tint = if (custom) AccentContrast else TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        if (steppable) {
            Chevron(back = true, enabled = true) { onStep(-1) }
            Chevron(back = false, enabled = canStepForward) { onStep(1) }
        }
    }
}

@Composable
private fun Chevron(back: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.3f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_chevron_down),
            contentDescription = if (back) "Previous period" else "Next period",
            tint = TextMuted,
            modifier = Modifier.size(19.dp).rotate(if (back) 90f else -90f),
        )
    }
}

/**
 * Week / Month / Semester / All.
 *
 * Four options in a segmented row rather than a menu: all four are worth one tap, and a menu
 * would hide which one you are currently looking at.
 */
@Composable
internal fun ModeSwitch(mode: PeriodMode, semesters: Boolean, onMode: (PeriodMode) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp)).background(Surface),
    ) {
        // ⚠ **Semester is hidden for anyone with no use for it** (Terms.offered). Mutalib's
        // shape, 2026-09-01: a segment that means nothing to the person reading it is worse
        // than one less choice, and "Since 1 September" is not an answer to any question a
        // non-student is asking.
        val offered = listOf(
            PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.SEMESTER, PeriodMode.YEAR, PeriodMode.ALL,
        ).filter { semesters || it != PeriodMode.SEMESTER }
        offered.forEach { option ->
            val on = option == mode
            Box(
                Modifier
                    .weight(1f)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .then(if (on) Modifier.background(Accent) else Modifier)
                    .clickable { onMode(option) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when (option) {
                        PeriodMode.WEEK -> "Week"
                        PeriodMode.MONTH -> "Month"
                        PeriodMode.SEMESTER -> "Semester"
                        PeriodMode.ALL -> "All"
                        PeriodMode.YEAR -> "Year"
                        PeriodMode.CUSTOM -> "Custom"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (on) AccentContrast else TextMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun Headline(s: PeriodSummary) {
    Text("TOTAL SPENT", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(3.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(s.moneyOut.asCedis(), style = BalanceStyle, color = TextPrimary)
        s.biggestChange?.let { Spacer(Modifier.width(9.dp)) }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatBox("RECEIVED", s.moneyIn.asCedis(), Accent, Modifier.weight(1f))
        // ⚠ "BALANCE NOW" only while the period is still running. On a finished month it is the
        // balance the texts stated at the end of it, and calling that "now" was false (2026-12-06).
        val running = s.period.contains(java.time.LocalDate.now(ACCRA))
        // PLAN W2-6: the chosen account's balance — every account's on All — by Home's rule.
        val left = s.left ?: LeftNow(null, emptyList())
        StatBox(
            if (running) "BALANCE NOW" else "BALANCE AT END",
            left.total?.asCedis() ?: "Not available",
            if (left.total != null) TextPrimary else TextMuted,
            Modifier.weight(1f),
            note = left.missing.takeIf { it.isNotEmpty() && left.total != null }
                ?.joinToString(", ") { Accounts.label(it.choice) }
                ?.let { "Not available: $it" },
        )
    }
}

@Composable
private fun StatBox(label: String, value: String, color: Color, modifier: Modifier = Modifier, note: String? = null) {
    Column(
        modifier
            .clip(RoundedCornerShape(17.dp))
            .background(Surface)
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        Text(label, style = LabelStyle, color = TextMuted)
        Spacer(Modifier.height(4.dp))
        Text(value, style = StatMoneyStyle, color = color, maxLines = 1)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 2)
        }
    }
}
