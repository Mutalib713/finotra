package gh.mutalib.sika.ui.report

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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.asMoneyOut
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import gh.mutalib.sika.ui.TypedMark

// The cards under the report's chart: fees, sources, debts, and what the report cannot explain.

@Composable
internal fun SectionTitle(title: String, hint: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
    Text(hint, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    Spacer(Modifier.height(4.dp))
}

/**
 * Fees and tax (R3), every wallet's in this report. Each figure was printed by its sender and
 * summed — nothing estimated.
 *
 * ⚠ A "-" tax line is not a zero. When some messages did not state their tax, the card says
 * how many, so the total reads as "at least" rather than as complete.
 */
@Composable
internal fun FeesCard(s: PeriodSummary) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text("FEES AND TAX", style = LabelStyle, color = TextMuted)
        Spacer(Modifier.height(4.dp))
        Text((s.feesPaid + s.taxPaid).asCedis(), style = StatMoneyStyle, color = TextPrimary)
        Spacer(Modifier.height(2.dp))
        Text(
            "${s.feesPaid.asCedis()} in fees · ${s.taxPaid.asCedis()} in tax",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
        if (s.taxUnstated > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                "${s.taxUnstated} ${if (s.taxUnstated == 1) "payment" else "payments"} didn't " +
                    "state a tax, so ${if (s.taxUnstated == 1) "it isn't" else "they aren't"} in that figure.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }
}

/**
 * PLAN C1: one line per source of money, then both together.
 *
 * ⚠ **The lines add up to the headline.** summarise builds each pocket from the same rows as
 * Total spent and Received, and PocketTest checks it, so "Both together" is the headline again
 * rather than a second sum that could drift from it.
 */
@Composable
internal fun PocketsCard(s: PeriodSummary) {
    val running = s.period.contains(LocalDate.now(ACCRA))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .padding(horizontal = 15.dp, vertical = 6.dp),
    ) {
        s.pockets.forEach { p ->
            val left = p.left?.asCedis()
            PocketLine(
                name = p.pocket.title,
                typed = p.pocket.typed,
                moneyOut = p.moneyOut,
                // Two lines on purpose: on one, the second amount broke off from its "GHS".
                detail = "Received ${p.moneyIn.asCedis()}\n" + when {
                    p.pocket.typed && left != null -> "Cash left $left"
                    p.pocket.typed -> "Cash left not set"
                    left != null -> (if (running) "Balance now " else "Balance at end ") + left
                    else -> "No balance stated"
                },
            )
            HorizontalDivider(color = Border)
        }
        PocketLine(
            name = if (s.pockets.size > 2) "All together" else if (s.pockets.size == 2) "Both together" else "Counted",
            typed = false,
            moneyOut = s.moneyOut,
            detail = "Received ${s.moneyIn.asCedis()}",
        )
        // PLAN W2-5: money he moved between his own wallets, in neither total above.
        if (s.hasMoves) {
            HorizontalDivider(color = Border)
            PocketLine(
                name = gh.mutalib.sika.ledger.MOVED_LABEL,
                typed = false,
                moneyOut = s.moved,
                detail = "Not spending, not money in · fees still count",
            )
        }
        // PLAN W2-4: bank debits whose balance didn't move, listed greyed, in no total.
        if (s.notCountedRows > 0) {
            HorizontalDivider(color = Border)
            PocketLine(
                name = "Not counted",
                typed = false,
                moneyOut = s.notCounted,
                detail = "${s.notCountedRows} bank " + (if (s.notCountedRows == 1) "debit" else "debits") +
                    " where your balance didn't change",
            )
        }
        // PLAN D1: MoMo money that moved for debts, outside both totals above, so every cedi
        // that left MoMo is still on this card.
        if (!s.debts.isEmpty) {
            HorizontalDivider(color = Border)
            PocketLine(
                name = "Lent and borrowed",
                typed = false,
                moneyOut = s.debts.moneyOut,
                detail = "Received ${s.debts.moneyIn.asCedis()}\nNot spending, not money in",
            )
        }
    }
}

/**
 * PLAN D1: what this period's MoMo payments carried in loans and repayments. None of it is in
 * Total spent or Received; this card is where it is. Typed debts are counted, never added: no
 * MTN message stands behind them.
 */
@Composable
internal fun DebtsCard(s: PeriodSummary) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text("NOT SPENDING, NOT MONEY IN", style = LabelStyle, color = TextMuted)
        listOf(
            "You lent" to s.debts.lent,
            "You paid back" to s.debts.repaidByMe,
            "Paid back to you" to s.debts.repaidToMe,
            "You borrowed" to s.debts.borrowed,
        ).filter { it.second > 0L }.forEach { (label, amount) ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                Text(amount.asCedis(), style = StatMoneyStyle, color = TextPrimary)
            }
        }
        if (s.debts.isEmpty) {
            Spacer(Modifier.height(6.dp))
            Text("No payment this period was marked as a loan.", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        }
        if (s.typedDebts.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypedMark()
                Text(
                    " · ${s.typedDebts.size} typed ${if (s.typedDebts.size == 1) "debt" else "debts"} this period, in no total",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
    }
}

@Composable
private fun PocketLine(name: String, typed: Boolean, moneyOut: Long, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                if (typed) {
                    Spacer(Modifier.width(8.dp))
                    TypedMark()
                }
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Text(moneyOut.asMoneyOut(), style = StatMoneyStyle, color = TextPrimary)
    }
}
