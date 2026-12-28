/*
 * The parts of the Home screen, top to bottom: greeting, this month, its notes, this week, recent.
 */
package gh.mutalib.sika.ui.home

import androidx.compose.ui.draw.alpha
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ui.accounts.AccountCardsRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.ui.cash.CashRow
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.ThemeToggle
import gh.mutalib.sika.ui.report.InsightsCard
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/** This month: the big card, money in and out, and a card per account when there are several. */
@Composable
internal fun MonthNow(
    month: PeriodSummary,
    state: HomeState,
    entrance: EntranceClock,
    onPickAccount: (AccountChoice) -> Unit,
    accountsCard: (@Composable () -> Unit)?,
) {
    // The card drops in from above; its contents rise into it; the money counts up last, because the
    // money is the point of the screen.
    Box(
        Modifier.graphicsLayer {
            translationY = (1f - entrance.capsuleDrop) * -320f
            alpha = entrance.capsuleFade
        },
    ) { HeroCard(month, entrance, state) }
    Spacer(Modifier.height(11.dp))
    Rising(entrance, 2) { StatPair(month, state) }
    if (accountsCard != null) {
        Spacer(Modifier.height(11.dp))
        Rising(entrance, 2) { accountsCard() }
    }
    if (state.cards.size > 1) {
        Spacer(Modifier.height(18.dp))
        Rising(entrance, 2) {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    SectionHeading("Your accounts", Modifier.weight(1f))
                    Text("Tap one to open it", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                Spacer(Modifier.height(9.dp))
                AccountCardsRow(state.cards, state.choice, onPickAccount)
            }
        }
    }
}

/**
 * The month's limits and insights, above "This week" so the two spans stay apart: everything below that
 * heading is the week (his instruction, 2026-09-01).
 */
internal fun LazyListScope.monthNotes(state: HomeState, entrance: EntranceClock) {
    // On All accounts only. A limit is about all his spending; measured against one wallet it would
    // look comfortably under while the whole was over.
    if (state.limits.isNotEmpty() && state.choice == AccountChoice.All) {
        item {
            Spacer(Modifier.height(20.dp))
            Rising(entrance, 3) {
                Column {
                    SectionHeading("Limits")
                    Spacer(Modifier.height(4.dp))
                    LimitsCard(state.limits)
                }
            }
        }
    }
    if (state.insights.isNotEmpty()) {
        item {
            Spacer(Modifier.height(20.dp))
            Rising(entrance, 3) {
                Column {
                    SectionHeading("Insights")
                    Spacer(Modifier.height(8.dp))
                    InsightsCard(state.insights)
                }
            }
        }
    }
}

internal fun LazyListScope.week(
    week: PeriodSummary?,
    pickedBar: Int?,
    onPickBar: (Int?) -> Unit,
    entrance: EntranceClock,
    onOpenReport: () -> Unit,
) {
    item {
        Spacer(Modifier.height(20.dp))
        Rising(entrance, 3) { SectionHeading("This week") }
    }
    item {
        if (week != null) {
            WeekChart(week, pickedBar, onPickBar)
            Spacer(Modifier.height(6.dp))
            // Categories for the SAME week as the chart above — his instruction.
            week.slices.take(3).forEach { CategoryRow(it) }
            if (week.slices.isEmpty()) NothingSpentThisWeek()
            // ⚠ A button at the FOOT of the section, not a link beside its heading — his correction,
            // 2026-09-01. Down here it sits where you arrive having read the section, which is the
            // moment you would want more of it.
            Spacer(Modifier.height(14.dp))
            FullReportButton(onOpenReport)
        }
    }
}

/** Payments and typed cash, newest first, five in all. Each kind keeps its own row, so cash is always marked. */
internal fun LazyListScope.recent(
    state: HomeState,
    onSeeAll: () -> Unit,
    onCashClick: (CashEntryEntity) -> Unit,
    onTransactionClick: (TransactionEntity) -> Unit,
) {
    item {
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            SectionHeading("Recent", Modifier.weight(1f))
            ViewAll(onSeeAll)
        }
    }
    val lines = (state.recent.map { it.occurredAt to (it as Any) } + state.cash.entries.take(RECENT).map { it.occurredAt to (it as Any) })
        .sortedByDescending { it.first }
        .take(RECENT)
        .map { it.second }
    items(lines, key = { if (it is CashEntryEntity) "cash-${it.id}" else (it as TransactionEntity).id }) { line ->
        when (line) {
            is CashEntryEntity -> CashRow(line) { onCashClick(line) }
            is TransactionEntity -> TransactionRow(line, showWallet = state.choice == AccountChoice.All) { onTransactionClick(line) }
        }
    }
}

/**
 * ⚠ **A chip, not bare text**: as accent-coloured words beside the heading, Mutalib could not see it
 * was tappable. "View all", never "See all 146": that count is stale the moment a message lands.
 */
@Composable
private fun ViewAll(onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Accent.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(start = 13.dp, end = 9.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("View all", style = MaterialTheme.typography.titleMedium, color = Accent)
        Spacer(Modifier.width(4.dp))
        Icon(painterResource(R.drawable.ic_forward_double), contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
    }
}

/**
 * One block of the entrance: rises from below into place, [index] slots behind the card.
 *
 * ⚠ Wrapped in a Box with a `graphicsLayer` rather than an offset modifier, because a
 * layer moves pixels that are already drawn while an offset re-measures the layout — and
 * re-measuring a LazyColumn item sixty times a second is how a smooth animation becomes a
 * stutter on a list.
 */
@Composable
internal fun Rising(entrance: EntranceClock, index: Int, content: @Composable () -> Unit) {
    val progress = entrance.content(index)
    Box(
        Modifier.graphicsLayer {
            translationY = (1f - progress) * 46f
            alpha = progress
        },
    ) {
        content()
    }
}

@Composable
internal fun Greeting(state: HomeState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                greetingLine(),
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary,
            )
            Text(
                subtitle(state),
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
            )
        }
        ThemeToggle()
    }
}

@Composable
private fun FullReportButton(onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("View transaction report", style = MaterialTheme.typography.titleMedium, color = Accent)
    }
}

@Composable
private fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        color = TextPrimary,
        modifier = modifier,
    )
}

/** Five is what fits without Home becoming the list it links to. */
private const val RECENT = 5
