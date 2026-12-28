package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.BackupIo
import gh.mutalib.sika.ui.DialogButton
import gh.mutalib.sika.ui.DialogCard
import gh.mutalib.sika.ui.agree
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * What an import actually did, when part of it could not be read.
 *
 * ⚠ **Leads with what worked, then names what did not.** A restore that skipped three rows out
 * of 144 is a success with a footnote, and opening on the failure would read as a broken
 * import. But the footnote has to be specific: line numbers can be found in the file, where
 * "3 rows could not be read" can only be worried about.
 *
 * ⚠ **Says explicitly that nothing was replaced.** Import only ever adds — see
 * `TransactionDao.restoreLabel` — and the moment worth saying so is the moment someone is
 * looking at a list of things that went wrong and wondering what else it touched.
 */
@Composable
fun ImportReportDialog(report: BackupIo.Import, onDismiss: () -> Unit) {
    DialogCard(onDismiss, corner = 20.dp, inside = 17.dp) {
        Text(
            headline(report),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            skipped(report.problems.size) +
                " Nothing already on this phone was changed or replaced.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )

        Spacer(Modifier.height(13.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Border))
        Column(
            Modifier
                .heightIn(max = 190.dp)
                .verticalScroll(rememberScrollState())
                .padding(top = 10.dp),
        ) {
            report.problems.forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        DialogButton("Done", filled = true, modifier = Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

/**
 * What a restore put back, zeroes left out.
 *
 * ⚠ **Internal, not private, because the toast says the same thing.** A restore that goes
 * cleanly is reported in a toast by `SettingsViewModel`; one that skipped rows gets this
 * dialog. Those were two copies of this sentence until 2026-09-02, and the copies had already
 * drifted — the dialog guarded "1 row", the toast did not. One function, both callers.
 */
internal fun headline(r: BackupIo.Import): String {
    val parts = buildList {
        if (r.added > 0) add(count(r.added, "transaction"))
        if (r.labels > 0) add(count(r.labels, "label"))
        if (r.notes > 0) add(count(r.notes, "note"))
        if (r.categories > 0) add(count(r.categories, "category", "categories"))
        if (r.rules > 0) add(count(r.rules, "rule"))
        // PLAN S1: payments that came back split into their items.
        if (r.splits > 0) add(count(r.splits, "split payment"))
        // PLAN B1.
        if (r.limits > 0) add(count(r.limits, "monthly limit"))
        // PLAN C1.
        if (r.cash > 0) add(count(r.cash, "cash entry", "cash entries"))
        if (r.cashStart) add("your starting cash")
        // PLAN G1.
        if (r.goals > 0) add(count(r.goals, "savings goal"))
        if (r.goalMoves > 0) add(count(r.goalMoves, "amount for a goal", "amounts for goals"))
        // PLAN D1.
        if (r.debts > 0) add(count(r.debts, "debt line"))
        // PLAN A2-6: several accounts from one sender, with their names.
        if (r.accounts > 0) add(count(r.accounts, "account"))
    }
    return if (parts.isEmpty()) "Nothing new was restored."
    else "Restored " + parts.joinToString(", ") + "."
}

internal fun skipped(n: Int): String =
    count(n, "row") + " could not be read and " + agree(n, "was", "were") + " left out."
