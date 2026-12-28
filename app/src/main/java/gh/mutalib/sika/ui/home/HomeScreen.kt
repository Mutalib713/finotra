package gh.mutalib.sika.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.accounts.AccountPill
import gh.mutalib.sika.ui.agree
import gh.mutalib.sika.ui.cash.CashCard
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.debts.PeopleCard
import gh.mutalib.sika.ui.goals.GoalsCard
import gh.mutalib.sika.ui.onboarding.OnboardingPrefs
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.SurfaceRaised
import java.time.format.DateTimeFormatter

/**
 * The greeting, with or without a name.
 *
 * ⚠ **This replaced `const val OWNER = "Osman"`**, which was welded into the binary in two
 * places — wrong for anyone else and right for Mutalib only by luck. A blank name is a real
 * answer, not a missing one: someone who skipped the question gets the time of day and no
 * comma after it.
 */
@Composable
internal fun greetingLine(): String {
    val name = OnboardingPrefs.name(LocalContext.current)
    return if (name.isNullOrBlank()) greeting() else greeting() + ", " + name
}

/**
 * Screen 1 — Home, rebuilt as a dashboard on 2026-09-01.
 *
 * **The shape Mutalib picked (H2):** a filled card carrying the month, then everything else
 * about *this week* — the bars, then the categories under them — then the newest few rows.
 *
 * ⚠ **The card leads with the month and the section below it is the week, on purpose.** The
 * month is the number people quote at themselves; the week is the one you can still do
 * something about. Mixing them in one block would blur which question was being answered, so
 * they are separated by a heading that names the span.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeState,
    animated: Boolean,
    modifier: Modifier = Modifier,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    /** False when Sika may not read his texts; [onAllowSms] is then offered in the empty state. */
    smsGranted: Boolean = true,
    onAllowSms: () -> Unit = {},
    /** Null when there is nothing to turn on. */
    onTurnOnNotifications: (() -> Unit)? = null,
    onSeeAll: () -> Unit = {},
    onOpenReport: () -> Unit = {},
    onTransactionClick: (TransactionEntity) -> Unit = {},
    onExplainGap: (Long, String?) -> Unit = { _, _ -> },
    /**
     * The categories a remembered gap can be filed under.
     *
     * ⚠ Defaults to empty, and an empty list hides the picker entirely rather than showing an
     * empty row. A gap card with a heading and no chips under it looks broken.
     */
    gapCategories: List<String> = emptyList(),
    onFileGap: (Long, String?) -> Unit = { _, _ -> },
    /** PLAN C1: the physical-cash card was tapped. */
    onOpenCash: () -> Unit = {},
    /** PLAN C1: a typed cash entry in Recent was tapped. */
    onCashClick: (CashEntryEntity) -> Unit = {},
    /**
     * PLAN G1: the savings goals in progress, for the card under the cash card. ⚠ Shown only
     * where the cash card is (never in demo mode), and it reads nothing in [state]: no total on
     * this screen is built from a goal.
     */
    goals: List<GoalProgress> = emptyList(),
    onOpenGoals: () -> Unit = {},
    /** PLAN D1: open the people screen. The card shows only where the cash card does. */
    onOpenPeople: () -> Unit = {},
    /** PLAN W2-6: the "All accounts ⌄" heading was tapped: open the switcher sheet. */
    onOpenSwitcher: () -> Unit = {},
    /** PLAN W2-6: an account card was tapped: show that account. */
    onPickAccount: (AccountChoice) -> Unit = {},
    /** PLAN A2-4: "You have two MTN MoMo accounts", until he answers it. */
    accountsCard: (@Composable () -> Unit)? = null,
) {
    val pullState = rememberPullToRefreshState()
    val entrance = rememberEntrance(animated)
    // Up here, not in the chart's own item: a list item forgets what it remembers once it scrolls away.
    var pickedBar by remember(state.weekSummary?.period) { mutableStateOf<Int?>(null) }
    // The two cards for what no message says: his own typing. Offered even before the first text
    // arrives, and in a month with none, so the door to them can't sit behind the dashboard only.
    val typedCards = @Composable { cashOut: Long ->
        Column {
            if (state.choice.includesCash) {
                CashCard(state.cash, cashOut, onOpenCash)
                Spacer(Modifier.height(11.dp))
            }
            GoalsCard(goals, onOpenGoals)
            Spacer(Modifier.height(11.dp))
            PeopleCard(state.debts, onOpenPeople)
        }
    }

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            state = pullState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = refreshing,
                    containerColor = SurfaceRaised,
                    color = Accent,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            // While a refresh is running the screen becomes its own skeleton, so the pull
            // has something to show for itself beyond a spinner.
            if (refreshing) {
                LoadingState(animated = animated, showHeader = false)
                return@PullToRefreshBox
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
            ) {
                item { Greeting(state); Spacer(Modifier.height(14.dp)) }
                // PLAN W2-6, his pick (A): the heading names the account and is the switch.
                item {
                    AccountPill(state.choice, onOpenSwitcher)
                    Spacer(Modifier.height(14.dp))
                }
                if (onTurnOnNotifications != null) {
                    item { NotificationsOffCard(onTurnOnNotifications); Spacer(Modifier.height(11.dp)) }
                }

                if (state.isEmpty) {
                    accountsCard?.let { card -> item { card(); Spacer(Modifier.height(11.dp)) } }
                    item {
                        when {
                            !state.neverAnything -> EmptyMonth(state)
                            smsGranted -> NothingEverRead()
                            else -> NoSmsAccess(onAllowSms)
                        }
                    }
                    if (state.cashOffered) item { Spacer(Modifier.height(24.dp)); typedCards(0L) }
                    return@LazyColumn
                }

                item {
                    state.monthSummary?.let { month ->
                        MonthNow(month, state, entrance, onPickAccount, accountsCard)
                        if (state.cashOffered) {
                            Spacer(Modifier.height(11.dp))
                            Rising(entrance, 2) { typedCards(month.cashOut) }
                        }
                    }
                }
                // Directly under the money, because it is about the money. A gap used to be one line of
                // grey under the greeting, and whispering Sacred Rule 3's result is most of the way
                // back to not checking.
                state.gap?.let { gap ->
                    item {
                        Spacer(Modifier.height(11.dp))
                        Rising(entrance, 2) {
                            GapCard(
                                gap,
                                onExplain = { onExplainGap(gap.rowId, it) },
                                categories = gapCategories,
                                onFile = { onFileGap(gap.rowId, it) },
                                pastNotes = state.pastGapNotes,
                            )
                        }
                    }
                }
                monthNotes(state, entrance)
                week(state.weekSummary, pickedBar, { pickedBar = it }, entrance, onOpenReport)
                recent(state, onSeeAll, onCashClick, onTransactionClick)
            }
        }
    }
}

internal val MONTH_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM")
internal val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM")

internal fun subtitle(state: HomeState): String = when {
    state.gaps > 0 -> count(state.gaps, "transaction") + " " +
        agree(state.gaps, "doesn't", "don't") + " add up"
    state.unlabelled > 0 -> "${state.unlabelled} still " +
        agree(state.unlabelled, "needs", "need") + " a category"
    state.total > 0 -> count(state.total, "transaction") + ", all accounted for"
    // PLAN C1: a month of cash only is not "nothing recorded".
    state.cashThisMonth > 0 -> if (state.cashThisMonth == 1) "1 cash entry typed" else "${state.cashThisMonth} cash entries typed"
    else -> "Nothing recorded this month yet"
}

/** Africa/Accra, so the greeting matches the clock on the wall rather than a server's. */
internal fun greeting(): String = when (java.time.LocalTime.now(ACCRA).hour) {
    in 0..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}
