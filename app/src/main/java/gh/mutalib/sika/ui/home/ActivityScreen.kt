package gh.mutalib.sika.ui.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.data.Terms
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Activity
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.accounts.AccountPill
import gh.mutalib.sika.ui.cash.CashRow
import gh.mutalib.sika.ui.report.RangePicker
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate

/**
 * The Activity tab — the full history (PLAN W2-6, the four-tab dock he chose 2026-12-19).
 *
 * It replaced the "Transactions" screen behind Home's "View all" (2026-09-01), so there is one
 * list, not two. Kept from that screen: groups by day with each day's money out, the search
 * (names, amounts, notes, labels, ids — PLAN K1), the category filter, typed cash beside the
 * wallets' rows, and "This semester" once one is named. New: the account heading, the chips
 * All / Money in / Money out / Moves / Needs a look, and the date filters he listed.
 * Dropped: the amount-size chip ("Under GHS 20"…); the search box finds an exact amount instead.
 *
 * The filtering itself is [Activity.filter], which `ActivityTest` checks on the JVM.
 */
@Composable
fun ActivityScreen(
    state: HomeState,
    animated: Boolean,
    modifier: Modifier = Modifier,
    onTransactionClick: (TransactionEntity) -> Unit = {},
    /** Named semesters, so "This semester" can be offered. Empty hides that option. */
    terms: List<TermEntity> = emptyList(),
    onCashClick: (CashEntryEntity) -> Unit = {},
    onOpenSwitcher: () -> Unit = {},
) {
    var kind by rememberSaveable { mutableStateOf(Activity.Kind.ALL) }
    var range by rememberSaveable { mutableStateOf(Activity.Range.ALL_TIME) }
    // "This semester" sits beside the ranges, offered only once one is named.
    var semester by rememberSaveable { mutableStateOf(false) }
    var customFirst by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var customLast by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }

    val now = today(ACCRA)
    val term = remember(terms) { Terms.currentOrLast(terms, now) }
    val window: Period? = remember(range, semester, term, customFirst, customLast, now) {
        if (semester && term != null) {
            Period.namedSemester(term.name, term.start, term.endExclusive)
        } else {
            val custom = if (customFirst != null && customLast != null) customFirst!! to customLast!! else null
            Activity.window(range, now, custom)
        }
    }

    val rows = remember(state.allDays) { state.allDays.flatMap { it.rows } }
    val cash = remember(state.allDays) { state.allDays.flatMap { it.cash } }
    // PLAN S1 / C1: a category used only by a split's second item, or only by typed cash.
    val categories = remember(rows, cash, state.items) {
        (rows.mapNotNull { it.label } + cash.mapNotNull { it.label } + state.items.values.flatten().map { it.label })
            .distinct().sorted()
    }
    val result = remember(rows, cash, state.choice, kind, window, query, category, state.items, state.debts) {
        Activity.filter(
            rows, cash, state.choice, kind, window, query, ACCRA,
            category = category,
            items = state.items,
            people = { row -> state.debts.linesFor(row.txId).map { it.person } },
        )
    }
    val days = remember(result) { byDay(result.rows, result.cash, now) }
    val shown = result.rows.size + result.cash.size

    if (picking) {
        RangePicker(
            initialFirst = customFirst ?: now.minusDays(29),
            initialLast = customLast ?: now,
            today = now,
            onPick = { first, last ->
                picking = false
                customFirst = first
                customLast = last
                range = Activity.Range.CUSTOM
                semester = false
            },
            onDismiss = { picking = false },
        )
    }

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                Text("Activity", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
                AccountPill(state.choice, onOpenSwitcher)
                Spacer(Modifier.height(12.dp))
                SearchField(query) { query = it }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Activity.Kind.entries.forEach { k ->
                        val count = result.counts[k] ?: 0
                        KindChip(
                            label = if (k == Activity.Kind.NEEDS_A_LOOK && count > 0) "${k.label} $count" else k.label,
                            on = k == kind,
                        ) { kind = k }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    val options = Activity.Range.entries.map { it.label } +
                        listOfNotNull(term?.let { "This semester" })
                    val label = when {
                        semester && term != null -> term.name
                        range == Activity.Range.CUSTOM && window != null ->
                            Period.rangeText(window.start, window.endExclusive)
                        else -> range.label
                    }
                    MenuChip(
                        label = label,
                        on = semester || range != Activity.Range.ALL_TIME,
                        options = options,
                    ) { i ->
                        when {
                            i >= Activity.Range.entries.size -> semester = true
                            Activity.Range.entries[i] == Activity.Range.CUSTOM -> picking = true
                            else -> { range = Activity.Range.entries[i]; semester = false }
                        }
                    }
                    MenuChip(
                        label = category ?: "All categories",
                        on = category != null,
                        options = listOf("All categories") + categories,
                    ) { i -> category = categories.getOrNull(i - 1) }
                }
                Spacer(Modifier.height(12.dp))
                Summary(shown, days)
            }

            if (days.isEmpty()) {
                item {
                    val nothingNarrows = kind == Activity.Kind.ALL && window == null && query.isBlank() &&
                        category == null
                    if (nothingNarrows && state.choice == AccountChoice.All) NothingHereYet() else NothingMatches()
                }
                return@LazyColumn
            }

            days.forEach { day ->
                item(key = "head-${day.date}") { DayHeading(day) }
                // Rows and typed cash in one time order, each in its own row.
                val lines = (day.rows.map { it.occurredAt to (it as Any) } + day.cash.map { it.occurredAt to (it as Any) })
                    .sortedByDescending { it.first }
                    .map { it.second }
                items(lines, key = { if (it is CashEntryEntity) "cash-${it.id}" else (it as TransactionEntity).id }) { line ->
                    when (line) {
                        is CashEntryEntity -> CashRow(line) { onCashClick(line) }
                        is TransactionEntity -> TransactionRow(
                            line,
                            showWallet = state.choice == AccountChoice.All,
                        ) { onTransactionClick(line) }
                    }
                }
            }
        }
    }
}
