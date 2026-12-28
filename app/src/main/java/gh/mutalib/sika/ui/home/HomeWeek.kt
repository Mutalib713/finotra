package gh.mutalib.sika.ui.home

import androidx.compose.ui.draw.alpha
import gh.mutalib.sika.ledger.noMessage
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.BudgetProgress
import gh.mutalib.sika.ledger.CategorySlice
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ledger.UNCATEGORISED
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.report.BucketBars
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import gh.mutalib.sika.ui.theme.categoryColor
import gh.mutalib.sika.ui.theme.categoryIcon

// Home's last seven days, the categories under them, and the monthly limits.

@Composable
internal fun WeekChart(week: PeriodSummary, picked: Int?, onPick: (Int?) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(15.dp),
    ) {
        val bar = picked?.let { week.buckets.getOrNull(it) }
        if (bar != null) {
            Text(bar.amount.asCedis(), style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            Text(
                if (bar.inProgress) "${bar.title} · so far" else bar.title,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        } else {
            Text(
                week.moneyOut.asCedis(),
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary,
            )
            Text(
                "spent this week · tap a bar",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
        Spacer(Modifier.height(13.dp))
        BucketBars(week.buckets, height = 92.dp, selected = picked, onSelect = onPick, markRunning = false)
    }
}

@Composable
internal fun CategoryRow(slice: CategorySlice) {
    val colour = categoryColor(slice.label.takeIf { it != UNCATEGORISED })
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(31.dp).clip(RoundedCornerShape(10.dp))
                    .background(colour.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(categoryIcon(slice.label)),
                    contentDescription = null,
                    tint = colour,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(slice.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                // ⚠ **The marking, and the condition Mutalib's decision came with.** He chose
                // to let remembered money into the totals only if the screen says so. This is
                // the sentence that keeps that promise: without it a figure part-measured and
                // part-recalled would look exactly like one MTN can prove.
                // ⚠ **"with no message from MTN", not "from your balance". Mutalib,
                // 2026-09-03: *"dont say 15 from balance say something like mtn ddint send
                // the 15"*.** "From your balance" describes where Sika got the number, which
                // is Sika's problem, not his — and it reads as though the money left the
                // balance, which every other figure on this screen also did. The fact worth
                // marking is the one that makes this figure weaker than its neighbours: no
                // message stands behind it. Same words as the gap card, deliberately.
                Text(
                    "${Math.round(slice.share * 100)}% of the week" +
                        (if (slice.hasRemembered) {
                            " · ${slice.fromBalance.asCedis()} with ${noMessage(slice.rememberedFrom)}"
                        } else {
                            ""
                        }) +
                        // PLAN C1: typed cash is marked inside a category's total too.
                        (if (slice.hasCash) " · ${slice.fromCash.asCedis()} typed cash" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (slice.hasRemembered) Warn else TextMuted,
                )
            }
            Text(slice.amount.asCedis(), style = StatMoneyStyle, color = TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.padding(start = 42.dp).fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(2.dp)).background(Border),
        ) {
            Box(
                Modifier.fillMaxWidth(slice.share.coerceIn(0f, 1f)).height(3.dp)
                    .clip(RoundedCornerShape(2.dp)).background(colour),
            )
        }
    }
}

/**
 * PLAN B1: each limited category this month — spent of limit, and what is left or over.
 *
 * ⚠ **Warn from 80%, and the same Warn past 100%.** No new colour enters the app (Sacred Rule
 * 9), and red is kept for what cannot be undone; the words already say "over". Under 80% the
 * bar wears the category's own colour, as every other category bar does.
 */
@Composable
internal fun LimitsCard(limits: List<BudgetProgress>) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(start = 15.dp, end = 15.dp, bottom = 15.dp, top = 3.dp),
    ) {
        limits.forEach { p ->
            val alerting = p.level != null
            val colour = if (alerting) Warn else categoryColor(p.category)
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(31.dp).clip(RoundedCornerShape(10.dp))
                            .background(categoryColor(p.category).copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(categoryIcon(p.category)),
                            contentDescription = null,
                            tint = categoryColor(p.category),
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.category, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            Budget.line(p),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (alerting) Warn else TextMuted,
                        )
                        // The marking remembered money always gets (2026-09-03).
                        if (p.remembered > 0L) {
                            Text(
                                "${p.remembered.asCedis()} with ${noMessage(p.rememberedFrom)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Warn,
                            )
                        }
                    }
                    Text(p.spent.asCedis(), style = StatMoneyStyle, color = TextPrimary)
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.padding(start = 42.dp).fillMaxWidth().height(3.dp)
                        .clip(RoundedCornerShape(2.dp)).background(Border),
                ) {
                    Box(
                        Modifier.fillMaxWidth(p.fraction.coerceIn(0f, 1f)).height(3.dp)
                            .clip(RoundedCornerShape(2.dp)).background(colour),
                    )
                }
            }
        }
    }
}

@Composable
internal fun NothingSpentThisWeek() {
    Text(
        "Nothing spent yet this week.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
        modifier = Modifier.padding(top = 14.dp),
    )
}
