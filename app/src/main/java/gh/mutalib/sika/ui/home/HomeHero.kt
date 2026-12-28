package gh.mutalib.sika.ui.home

import androidx.compose.ui.draw.alpha
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.BalanceStyle
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import kotlin.math.abs

// Home's big card: what is left now, with this month's money in and out.

/**
 * The headline card — a filled block in the accent, from the reference Mutalib sent.
 *
 * ⚠ **The progress row is NOT a budget.** In the reference it is a savings goal with a
 * target and a "$550 left" line. Sika has neither goals nor budgets, both deliberately out
 * of v1, so drawing that bar would mean inventing a target. It shows how much of the month
 * is categorised instead — a true number, and the one that decides whether the report can
 * explain anything. It puts the app's own honesty on the first screen rather than at the
 * bottom of the third.
 */
@Composable
internal fun HeroCard(month: PeriodSummary, entrance: EntranceClock, state: HomeState) {
    val labelled = 1f - month.uncategorisedShare
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Accent)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text(
            // PLAN W2-6: always says whose money it is, so one wallet is never read as the whole.
            "SPENT IN ${MONTH_FULL.format(month.period.start).uppercase()} · " +
                Accounts.label(state.choice).uppercase(),
            style = LabelStyle,
            // Dark ink on the aqua, never white — 1.49:1. docs/ui-guidelines.md.
            color = AccentContrast.copy(alpha = 0.68f),
        )
        Spacer(Modifier.height(3.dp))
        // ⚠ Counts up from zero, and lands on the real figure. The count is driven by the
        // entrance clock rather than its own animation so it cannot finish before the card
        // it sits on has arrived.
        Text(
            (month.moneyOut * entrance.count.toDouble()).toLong().asCedis(),
            style = BalanceStyle,
            color = AccentContrast,
        )
        // PLAN W2-6: on All, how many accounts are in it, and that moves between them are not.
        val walletCount = state.cards.count { it.tracked }
        if (state.choice == AccountChoice.All && walletCount > 1) {
            Text(
                "$walletCount accounts" + if (month.hasMoves) " · moves between your wallets not counted" else "",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast.copy(alpha = 0.75f),
            )
        }
        // PLAN C1: the total includes typed cash, so it says how much — the marking typed
        // figures always get.
        if (month.cashOut > 0) {
            Text(
                "${month.cashOut.asCedis()} of it is cash you typed",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast.copy(alpha = 0.75f),
            )
        }
        // PLAN D1: money he lent left MoMo but isn't in this figure; say so, so the gap between
        // this and his MoMo balance has a reason on screen.
        if (month.debts.moneyOut > 0) {
            Text(
                "Not counting ${month.debts.moneyOut.asCedis()} you lent or paid back",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast.copy(alpha = 0.75f),
            )
        }

        // ⚠ The name must be the CHANGE's own category. It used to be `slices.firstOrNull()` —
        // the biggest category — so on his Pixel, 2026-12-07, Home said "↓ GHS 120.40 on Food"
        // while the report said "Other went down GHS 120.40". The amount was Other's; only the
        // name was wrong, which made it look like Food had fallen.
        month.biggestChange?.let { moved ->
            val change = moved.change ?: return@let
            Spacer(Modifier.height(7.dp))
            Text(
                "${if (change > 0) "↑" else "↓"} ${abs(change).asCedis()} on ${moved.label}",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast,
                modifier = Modifier
                    .clip(RoundedCornerShape(13.dp))
                    .background(AccentContrast.copy(alpha = 0.13f))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }

        Spacer(Modifier.height(13.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(AccentContrast.copy(alpha = 0.16f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(labelled.coerceIn(0f, 1f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(AccentContrast),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "${Math.round(labelled * 100)}% categorised",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast.copy(alpha = 0.75f),
            )
            if (month.unlabelledCashOut > 0) {
                Text(
                    "${month.unlabelledCashOut.asCedis()} unexplained",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentContrast.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@Composable
internal fun StatPair(month: PeriodSummary, state: HomeState) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Stat("RECEIVED", month.moneyIn.asCedis(), Accent, Modifier.weight(1f))
        // PLAN W2-6: "left now" is every chosen account's newest printed balance added up (cash:
        // what he typed). An account with no balance in its texts adds nothing and is named, so
        // the figure is never passed off as the whole; with none known it says "Not available".
        val left = state.leftNow
        Stat(
            "LEFT NOW",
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
private fun Stat(
    label: String,
    value: String,
    colour: Color,
    modifier: Modifier = Modifier,
    /** A small line under the figure, e.g. which accounts it leaves out. */
    note: String? = null,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(17.dp))
            .background(Surface)
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        Text(label, style = LabelStyle, color = TextMuted)
        Spacer(Modifier.height(4.dp))
        Text(value, style = StatMoneyStyle, color = colour, maxLines = 1)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 2)
        }
    }
}
