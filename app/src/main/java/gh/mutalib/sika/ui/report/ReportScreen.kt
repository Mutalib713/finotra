package gh.mutalib.sika.ui.report

import android.widget.Toast
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ui.accounts.AccountPill
import gh.mutalib.sika.ui.home.ACCRA
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.payeeKey
import gh.mutalib.sika.data.LocalLabelMoneyIn
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate

/**
 * Screen 3 — the report. PLAN task 13.
 *
 * **Direction:** *a quiet auditor, not a coach.* It states what happened and admits what it
 * does not know. Its sentences (PLAN N1, "Insights") are arithmetic on the figures shown above
 * them; the biggest-change sentence, once the only one, is now the first about categories.
 */
@Composable
fun ReportScreen(
    summary: PeriodSummary?,
    mode: PeriodMode,
    /** Whether Semester is one of the choices. */
    semesters: Boolean,
    canStepForward: Boolean,
    animated: Boolean,
    onStep: (Long) -> Unit,
    onMode: (PeriodMode) -> Unit,
    onCustom: (LocalDate, LocalDate) -> Unit,
    onTransactionClick: (Long) -> Unit,
    onPastReports: () -> Unit,
    modifier: Modifier = Modifier,
    /** PLAN C1: a typed cash entry in the list was tapped. */
    onCashClick: (CashEntryEntity) -> Unit = {},
    /**
     * PLAN W2-6: the account [summary] was built from — named at the top, in the file and its
     * name, so a one-account report is never mistaken for the full picture.
     */
    choice: AccountChoice = AccountChoice.All,
    onOpenSwitcher: () -> Unit = {},
) {
    val labelMoneyIn = LocalLabelMoneyIn.current
    var opened by remember { mutableStateOf<Opened?>(null) }
    // Everything picked or opened inside the report belongs to its period: a bar index means nothing
    // once the days under it are different days, and the same name in another month is another list.
    // Up here, not in the parts themselves: a list item forgets what it remembers once it scrolls away.
    var payeeOpen by remember(summary?.period) { mutableStateOf<String?>(null) }
    var allPayees by remember(summary?.period) { mutableStateOf(false) }
    var chart by remember { mutableStateOf(ChartKind.BARS) }
    val picked = remember(summary?.period, chart) { ChartPick() }

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 54.dp, bottom = 150.dp),
        ) {
            item {
                Text(ReportCsv.TITLE, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
                AccountPill(choice, onOpenSwitcher)
                Spacer(Modifier.height(14.dp))
                PeriodHeader(
                    label = summary?.period?.label ?: "",
                    // "All time" cannot be stepped through — there is nowhere to go.
                    steppable = mode != PeriodMode.ALL,
                    canStepForward = canStepForward,
                    onStep = onStep,
                    custom = mode == PeriodMode.CUSTOM,
                    onPickRange = { opened = Opened.RANGE },
                )
                Spacer(Modifier.height(13.dp))
                ModeSwitch(mode, semesters, onMode)
                // ⚠ Above the "nothing here" state on purpose: an empty month is exactly when
                // you want to jump to one that is not (R5).
                PastReportsLink(onPastReports)
                Spacer(Modifier.height(12.dp))
            }

            if (summary == null) {
                item { Text("Adding it up…", style = MaterialTheme.typography.bodyMedium, color = TextMuted) }
                return@LazyColumn
            }
            if (summary.isEmpty) {
                item { EmptyPeriod(mode) }
                return@LazyColumn
            }

            item {
                Headline(summary)
                Spacer(Modifier.height(16.dp))
                ChartCard(
                    s = summary,
                    chart = chart,
                    mode = mode,
                    pickedBar = picked.bar,
                    pickedSlice = picked.slice,
                    pickedPoint = picked.point,
                    animated = animated,
                    onChart = { chart = it },
                    onPickBar = { picked.bar = it },
                    onPickSlice = { picked.slice = it },
                    onPickPoint = { picked.point = it },
                )
            }
            // Each source of money on its own, then together: his order, 2026-12-07. A move between his
            // own wallets and a greyed bank debit are shown here too, where the money they leave out is.
            if (summary.hasSources || summary.hasMoves || summary.notCountedRows > 0) {
                item { CardSection("By source") { PocketsCard(summary) } }
            }
            breakdown(summary)
            item { InsightsSection(summary) }
            if (labelMoneyIn && summary.moneyIn > 0) moneyInSources(summary)
            // Lent and paid back, on their own, because they are in neither total above.
            if (summary.hasDebts) item { CardSection("Lent and borrowed", above = 22.dp) { DebtsCard(summary) } }
            if (summary.feesPaid + summary.taxPaid > 0 || summary.taxUnstated > 0) {
                item { Spacer(Modifier.height(22.dp)); FeesCard(summary) }
            }
            if (summary.payees.isNotEmpty()) {
                payees(summary, all = allPayees, onAll = { allPayees = !allPayees }, onOpen = { payeeOpen = it })
            }
            item { Spacer(Modifier.height(22.dp)); HonestyNote(summary, mode) }
            everyTransaction(summary, onShare = { opened = Opened.SHARE }, onCashClick, onTransactionClick)
        }
    }

    summary?.payees?.firstOrNull { it.key == payeeOpen }?.let { payee ->
        PayeeSheet(
            payee = payee,
            period = summary.period,
            rows = summary.rows.filter { payeeKey(it.counterparty) == payee.key },
            onRow = { id -> payeeOpen = null; onTransactionClick(id) },
            onDismiss = { payeeOpen = null },
        )
    }
    when (opened) {
        Opened.SHARE -> if (summary != null) ShareDialog(summary, Accounts.label(choice)) { opened = null }
        Opened.RANGE -> RangeDialog(summary?.period, onCustom) { opened = null }
        null -> Unit
    }
}

private enum class Opened { SHARE, RANGE }

/** What is tapped on the chart: one of these at a time, because one chart shows at a time. */
@Stable
private class ChartPick {
    var bar by mutableStateOf<Int?>(null)
    var slice by mutableStateOf<Int?>(null)
    var point by mutableStateOf<Int?>(null)
}

/** The warning before a report leaves as a file, then the sharing itself. */
@Composable
private fun ShareDialog(summary: PeriodSummary, account: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // ⚠ Not tied to this dialog, which closes the moment he picks: that would cancel the file.
    val scope = LocalLifecycleOwner.current.lifecycleScope
    val labelMoneyIn = LocalLabelMoneyIn.current
    ShareWarning(
        label = summary.period.label + " · " + account,
        count = summary.rows.size + summary.cashRows.size,
        onShare = { format ->
            onDismiss()
            scope.launch {
                if (!shareReport(context, summary, format, labelMoneyIn, account)) {
                    Toast.makeText(context, "The file could not be saved. Is the phone full?", Toast.LENGTH_LONG).show()
                }
            }
        },
        onDismiss = onDismiss,
    )
}

/** Opens on the range in view, custom or not: "this month, but to the 6th" is one drag from there. */
@Composable
private fun RangeDialog(shown: Period?, onCustom: (LocalDate, LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now(ACCRA)
    RangePicker(
        initialFirst = shown?.start ?: today.minusDays(29),
        initialLast = shown?.endExclusive?.minusDays(1)?.coerceAtMost(today) ?: today,
        today = today,
        onPick = { first, last -> onDismiss(); onCustom(first, last) },
        onDismiss = onDismiss,
    )
}
