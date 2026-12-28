/*
 * The report's sections, top to bottom, between the chart and the share button. ReportScreen decides
 * which of them show.
 */
package gh.mutalib.sika.ui.report

import gh.mutalib.sika.ui.home.ACCRA
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.data.LocalLimits
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ui.cash.CashRow
import gh.mutalib.sika.ui.home.TransactionRow
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate

/** A heading with one card under it. */
@Composable
internal fun CardSection(title: String, above: Dp = 20.dp, card: @Composable () -> Unit) {
    Column {
        Spacer(Modifier.height(above))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        card()
    }
}

@Composable
private fun TitleWithTotal(title: String, total: Long, above: Dp) {
    Column {
        Spacer(Modifier.height(above))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary, modifier = Modifier.weight(1f))
            Text("Total ${total.asCedis()}", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        }
    }
}

/**
 * The monthly limits, for the month in progress only. A limit is today's decision; holding last March up
 * against it would report a "limit" that did not exist then.
 */
@Composable
private fun limitsFor(period: Period): Map<String, Long> =
    if (period == Period.monthOf(LocalDate.now(ACCRA))) LocalLimits.current else emptyMap()

internal fun LazyListScope.breakdown(summary: PeriodSummary) {
    if (summary.tooLittleLabelledToBreakDown) {
        item { Spacer(Modifier.height(18.dp)); NothingLabelledYet(summary) }
        return
    }
    item { TitleWithTotal("Breakdown", summary.moneyOut, above = 20.dp) }
    items(summary.slices, key = { it.label }) { slice ->
        val limits = limitsFor(summary.period)
        SliceRow(slice, limit = limits.entries.firstOrNull { it.key.equals(slice.label, ignoreCase = true) }?.value)
    }
}

/** PLAN N1. Read from this summary only, so each sentence can be checked against the figures above it. */
@Composable
internal fun InsightsSection(summary: PeriodSummary) {
    val limits = limitsFor(summary.period)
    val insights = remember(summary, limits) {
        Insights.of(summary, LocalDate.now(ACCRA), Budget.progress(limits, summary.slices))
    }
    if (insights.isNotEmpty()) CardSection("Insights") { InsightsCard(insights) }
}

/** PLAN I1: where money in came from, only while the Settings switch is on. */
internal fun LazyListScope.moneyInSources(summary: PeriodSummary) {
    item { TitleWithTotal("Where it came from", summary.moneyIn, above = 24.dp) }
    items(summary.sources, key = { "in:" + it.label }) { SliceRow(it, incoming = true) }
}

internal fun LazyListScope.payees(summary: PeriodSummary, all: Boolean, onAll: () -> Unit, onOpen: (String) -> Unit) {
    item {
        Spacer(Modifier.height(24.dp))
        SectionTitle("People and shops", "Tap one for every payment")
    }
    items(if (all) summary.payees else summary.payees.take(TOP_PAYEES), key = { "payee:" + it.key }) { payee ->
        PayeeRow(payee) { onOpen(payee.key) }
    }
    if (summary.payees.size > TOP_PAYEES) {
        item {
            Text(
                if (all) "Show the top $TOP_PAYEES" else "Show all ${summary.payees.size}",
                style = MaterialTheme.typography.bodyMedium,
                color = Accent,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onAll)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * ⚠ The whole list, last (R3). A report you cannot check row by row asks to be taken on trust; every
 * figure above is the sum of something listed here. Typed cash joins in time order, in its marked row.
 */
internal fun LazyListScope.everyTransaction(
    summary: PeriodSummary,
    onShare: () -> Unit,
    onCashClick: (CashEntryEntity) -> Unit,
    onTransactionClick: (Long) -> Unit,
) {
    item {
        Spacer(Modifier.height(26.dp))
        SectionTitle(
            "Every transaction",
            "${summary.rows.size + summary.cashRows.size} in ${summary.period.label} · tap one to open it",
        )
    }
    item {
        Spacer(Modifier.height(6.dp))
        ShareButton(onClick = onShare)
        Spacer(Modifier.height(6.dp))
    }
    val lines = (summary.rows.map { it.occurredAt to (it as Any) } + summary.cashRows.map { it.occurredAt to (it as Any) })
        .sortedByDescending { it.first }
        .map { it.second }
    items(lines, key = { if (it is CashEntryEntity) "cash:" + it.id else "row:" + (it as TransactionEntity).id }) { line ->
        when (line) {
            is CashEntryEntity -> CashRow(line, showDate = true) { onCashClick(line) }
            is TransactionEntity -> TransactionRow(line, onClick = { onTransactionClick(line.id) }, showDate = true)
        }
    }
}
