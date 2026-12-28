package gh.mutalib.sika.ui.report

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.PastReport
import gh.mutalib.sika.ledger.PastReports
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.settings.SubScreenHeader
import gh.mutalib.sika.ui.settings.ValueAndChevron
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * Every past report, in one list — R5, 2026-12-06.
 *
 * Mutalib chose "both": the same list is reached from Settings and from the Report tab, so
 * this one screen serves the two. [backLabel] is the only thing that differs, because the
 * back button says where it goes.
 *
 * ⚠ **Only stretches with a transaction in them**, worked out by [gh.mutalib.sika.ledger.pastReports],
 * and each total is the report's own "Total spent" — the list and the report it opens can
 * never show two different numbers for the same month.
 */
@Composable
fun PastReportsScreen(
    /** Null while they are being worked out. */
    reports: PastReports?,
    animated: Boolean,
    backLabel: String,
    onBack: () -> Unit,
    onOpen: (Period) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader("Past reports", onBack, backLabel = backLabel)
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        reports == null -> "Adding them up…"
                        reports.isEmpty -> "Nothing yet. A report appears here once Finotra has read a money text."
                        else -> "Every year, semester and month with a transaction in it. Tap one to " +
                            "open its report."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
            if (reports == null) return@LazyColumn
            group("YEARS", reports.years, onOpen)
            group("SEMESTERS", reports.semesters, onOpen)
            group("MONTHS", reports.months, onOpen)
            if (!reports.isEmpty) {
                item {
                    Footnote(
                        "Totals are money out, fees and tax included, as each report shows " +
                            "them. A stretch still running says so far.",
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.group(
    title: String,
    list: List<PastReport>,
    onOpen: (Period) -> Unit,
) {
    // A group with nothing in it is left out, not shown empty: no named semesters means no
    // "SEMESTERS" heading at all, rather than a heading over a blank card.
    if (list.isEmpty()) return
    item {
        Spacer(Modifier.height(14.dp))
        SectionLabel(title)
        SettingsCard {
            list.forEachIndexed { i, report ->
                if (i > 0) RowDivider()
                ReportRow(report) { onOpen(report.period) }
            }
        }
    }
}

@Composable
private fun ReportRow(report: PastReport, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(report.period.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(details(report), style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.width(10.dp))
        ValueAndChevron(report.moneyOut.asCedis())
    }
}

/** "34 transactions · so far", with the dates first for a semester, whose name hides them. */
private fun details(report: PastReport): String = buildList {
    if (report.period.mode == PeriodMode.SEMESTER) add(report.period.days)
    add(if (report.transactions == 1) "1 transaction" else "${report.transactions} transactions")
    if (report.running) add("so far")
}.joinToString(" · ")
