package gh.mutalib.sika.ui.report

import gh.mutalib.sika.ledger.noMessage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// What the report cannot explain, said at its foot, and the report with nothing in it.

@Composable
internal fun NothingLabelledYet(s: PeriodSummary) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Accent.copy(alpha = 0.10f))
            .padding(16.dp),
    ) {
        Text(
            "This report can't show how you spent your money yet.",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "${Math.round(s.uncategorisedShare * 100)}% has no category. Tap any transaction " +
                "to label it. Tick “Always” as you do, and every payment to that place is labelled from then on.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
    }
}

/**
 * **The closing statement, and the thing no competitor has.**
 *
 * Every other money app hides its uncategorised bucket. Sika ends on it. Deliberately not
 * warn-coloured and deliberately not phrased as a task: the moment it reads as a nag it gets
 * dismissed, and the report goes back to claiming a completeness it does not have.
 */
@Composable
internal fun HonestyNote(s: PeriodSummary, mode: PeriodMode) {
    HorizontalDivider(color = Border)
    Spacer(Modifier.height(15.dp))
    if (s.unlabelledCashOut > 0) {
        Text(
            "${s.unlabelledCashOut.asCedis()} was cashed out and never categorised.",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "That's money this report can't explain.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
    } else if (s.unlabelledOut > 0) {
        // ⚠ Not "every cedi is accounted for" (2026-12-06). That sentence used to appear
        // whenever no CASH-OUT was unlabelled, right under "73% has no category".
        Text(
            "${s.unlabelledOut.asCedis()} of spending has no category yet.",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Label it and this report can show how you spent it.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
    } else if (s.unexplainedGapOut == 0L) {
        Text(
            "Every cedi this ${mode.noun} is accounted for.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
    }
    // Money that left with no message and was never filed is in no total at all, so it has
    // to be said out loud or the note above overclaims.
    if (s.unexplainedGapOut > 0) {
        Spacer(Modifier.height(9.dp))
        Text(
            "${s.unexplainedGapOut.asCedis()} left with ${noMessage(s.unexplainedFrom)} and isn't in " +
                "these totals.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
    // PLAN C1: what typed cash means for these totals — the same sentences the PDF prints.
    ReportPdfContent.cashNotes(s).forEach { note ->
        Spacer(Modifier.height(9.dp))
        Text(note, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
    // PLAN D1: and what the totals leave out for debts — again the PDF's own sentences.
    ReportPdfContent.debtNotes(s).forEach { note ->
        Spacer(Modifier.height(9.dp))
        Text(note, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
    // PLAN W2-4 / W2-5: and between wallets.
    ReportPdfContent.walletNotes(s).forEach { note ->
        Spacer(Modifier.height(9.dp))
        Text(note, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
    // ⚠ Review M5: say WHICH days "vs last" means while the period is still running, because
    // it is not the whole previous period any more and a reader would assume it was.
    val window = s.comparedTo?.days
    if (!s.hasPrevious && mode != PeriodMode.ALL) {
        Spacer(Modifier.height(9.dp))
        Text(
            if (s.comparedPartly && window != null) {
                "Nothing on record for $window, so there is nothing to compare it against."
            } else {
                "Nothing on record before this ${mode.noun}, so there is nothing to compare it against."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    } else if (s.comparedPartly && window != null) {
        Spacer(Modifier.height(9.dp))
        Text(
            "Changes are against $window, the same days last ${mode.noun}.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}

@Composable
internal fun EmptyPeriod(mode: PeriodMode) {
    Column(
        Modifier.fillMaxWidth().padding(top = 54.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Nothing this ${mode.noun}",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "No money messages arrived in this stretch. Try the arrows, or another mode.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
    }
}
