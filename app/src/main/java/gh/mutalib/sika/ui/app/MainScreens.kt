/*
 * The app itself, once the texts are read: the current screen, the dock under it, and the sheets and
 * messages over it.
 */
package gh.mutalib.sika.ui.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.LocalDebts
import gh.mutalib.sika.data.LocalItems
import gh.mutalib.sika.data.LocalLabelMoneyIn
import gh.mutalib.sika.data.LocalLimits
import gh.mutalib.sika.data.Terms
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ui.Dock
import gh.mutalib.sika.ui.Tab
import gh.mutalib.sika.ui.accounts.FindAccountsScreen
import gh.mutalib.sika.ui.accounts.FixReadingScreen
import gh.mutalib.sika.ui.cash.CashScreen
import gh.mutalib.sika.ui.debts.PeopleScreen
import gh.mutalib.sika.ui.goals.GoalsScreen
import gh.mutalib.sika.ui.home.ActivityScreen
import gh.mutalib.sika.ui.home.LoadingState
import gh.mutalib.sika.ui.onboarding.AfterSetup
import gh.mutalib.sika.ui.onboarding.OnboardingPrefs
import gh.mutalib.sika.ui.report.PastReportsScreen
import gh.mutalib.sika.ui.report.ReportScreen
import gh.mutalib.sika.ui.scrimBehindDock
import gh.mutalib.sika.ui.scrimBehindStatusBar
import gh.mutalib.sika.ui.settings.SettingsToast
import gh.mutalib.sika.ui.theme.Bg
import java.time.YearMonth

/** The parameters are SikaApp's. */
@Composable
internal fun MainScreens(
    sms: SmsAccess,
    start: AfterSetup,
    animated: Boolean,
    openRow: MutableState<Long?>,
    openMonth: MutableState<YearMonth?>,
    onShown: () -> Unit,
) {
    val nav = rememberSaveable(saver = Nav.Saver) { Nav(start) }
    val models = models()
    val shown = models.shown()
    val files = rememberBackupFiles(models.settings)
    fun go(tab: Tab) {
        nav.go(tab)
        models.find.leave()
    }

    // ⚠ Home drew its first, empty state, so a slow start said "Nothing recorded this month yet" over
    // a ledger with rows in it (caught on the emulator, 2026-12-22). Until the first real read
    // arrives the splash stays, and behind it is the loading screen.
    LaunchedEffect(shown.stillReading) { if (!shown.stillReading) onShown() }
    BackHandler(enabled = nav.canGoBack, onBack = nav::back)

    // A notification was tapped. Cleared at once, so closing what it opened does not open it again.
    LaunchedEffect(openRow.value) {
        openRow.value?.let { nav.payment = it }
        openRow.value = null
    }
    LaunchedEffect(openMonth.value) {
        openMonth.value?.let { month ->
            go(Tab.Report)
            models.report.showMonth(month)
        }
        openMonth.value = null
    }

    // What the rows deep in Home, Activity and the report read to say "Food + Transport" for a split
    // payment, "Lent to Ama + Kofi" for a loan, and money in's own label.
    CompositionLocalProvider(
        LocalLabelMoneyIn provides shown.labelMoneyIn,
        LocalItems provides shown.home.items,
        LocalLimits provides shown.home.limitByCategory,
        LocalDebts provides shown.home.debts,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (shown.stillReading) LoadingState(animated) else CurrentScreen(nav, models, shown, sms, files, animated)
            EdgeFades()
            // Above the dock, never over it: a message you have to move a control to read
            // is a message that will be dismissed unread.
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 104.dp)) {
                Messages(models)
            }
            Dock(
                selected = nav.tab,
                onSelect = ::go,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
            )
        }
    }
    Sheets(nav, models, shown)
}

/** The screens that open over a tab come first; closing one goes back to whatever it was opened from. */
@Composable
private fun CurrentScreen(nav: Nav, models: Models, shown: Shown, sms: SmsAccess, files: BackupFiles, animated: Boolean) {
    val fixing = nav.fixing
    when {
        nav.finding -> FindAccountsScreen(
            state = models.find.state.now(),
            vm = models.find,
            animated = animated,
            onClose = { nav.finding = false },
        )

        fixing != null -> {
            // The process was killed and the screen came back without its row: load it again.
            LaunchedEffect(fixing) { models.fix.openIfNeeded(fixing) }
            FixReadingScreen(
                state = models.fix.state.now(),
                vm = models.fix,
                animated = animated,
                onClose = { nav.fixing = null },
            )
        }

        nav.goalsOpen -> Goals(nav, models, shown, animated)
        nav.peopleOpen -> People(nav, models, shown, animated)

        nav.cashOpen -> CashScreen(
            book = shown.cash,
            animated = animated,
            onBack = nav::back,
            onAdd = { nav.cashNewOut = it },
            onEdit = { nav.cashEntry = it.id },
            onSetHaveNow = models.cash::setHaveNow,
            onClearStart = models.cash::clearStart,
        )

        nav.tab == Tab.Activity -> ActivityScreen(
            state = shown.home,
            animated = animated,
            onTransactionClick = { nav.payment = it.id },
            terms = shown.terms,
            onCashClick = { nav.cashEntry = it.id },
            onOpenSwitcher = { nav.switcherOpen = true },
        )

        nav.tab == Tab.Report && nav.pastReportsOpen -> PastReportsScreen(
            reports = models.report.pastReports.now(),
            animated = animated,
            backLabel = "Back to the transaction report",
            onBack = nav::back,
            onOpen = {
                models.report.show(it)
                nav.pastReportsOpen = false
            },
        )

        nav.tab == Tab.Report -> Report(nav, models, shown, animated)
        nav.tab == Tab.Settings -> SettingsTab(nav, models, shown, sms, files, animated)
        else -> HomeTab(nav, models, shown, sms, animated)
    }
}

@Composable
private fun Report(nav: Nav, models: Models, shown: Shown, animated: Boolean) {
    val report = models.report
    ReportScreen(
        summary = report.summary.now(),
        mode = report.mode.now(),
        semesters = Terms.offered(OnboardingPrefs.isStudent(LocalContext.current), shown.terms),
        canStepForward = report.canStepForward.now(),
        animated = animated,
        onStep = report::step,
        onMode = report::setMode,
        onCustom = report::setCustom,
        onTransactionClick = { nav.payment = it },
        onPastReports = { nav.pastReportsOpen = true },
        onCashClick = { nav.cashEntry = it.id },
        choice = shown.home.choice,
        onOpenSwitcher = { nav.switcherOpen = true },
    )
}

@Composable
private fun Goals(nav: Nav, models: Models, shown: Shown, animated: Boolean) {
    GoalsScreen(
        state = shown.goals,
        openGoalId = nav.openGoal,
        animated = animated,
        onBack = nav::back,
        onOpen = { nav.openGoal = it },
        onNew = { nav.goalSheet = NEW_GOAL },
        onEdit = { nav.goalSheet = it.id },
        onMove = { id, out -> nav.goalMove = id; nav.goalMoveOut = out },
        onDeleteMove = models.goals::deleteMove,
        onReached = models.goals::setReached,
        onArchived = models.goals::setArchived,
        onDelete = models.goals::deleteGoal,
    )
}

@Composable
private fun People(nav: Nav, models: Models, shown: Shown, animated: Boolean) {
    // A debt line names its payment, and opens it, where the loan is changed.
    val days = shown.home.allDays
    val rowByTx = remember(days) { days.asSequence().flatMap { it.rows }.associateBy { it.txId } }
    PeopleScreen(
        state = shown.debts,
        openKey = nav.openPerson,
        animated = animated,
        onBack = nav::back,
        onOpen = { nav.openPerson = it },
        onAdd = { kind, person ->
            nav.debtSheetKind = kind
            nav.debtSheetPerson = person
            nav.debtSheet = true
        },
        onDeleteLine = models.debts::delete,
        onOpenPayment = { tx -> rowByTx[tx]?.let { nav.payment = it.id } },
        paymentName = { tx -> rowByTx[tx]?.let(RowFacts::who) },
    )
}

/** Fades the list out at both ends, before its rows reach the dock's labels or the clock. */
@Composable
private fun BoxScope.EdgeFades() {
    // Measured problem, 2026-08-31 — see Glass.DockFill.
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).scrimBehindDock(Bg))
    // Not over the setup screens: nothing scrolls under the clock there, and it cut a dark band
    // across the glow (seen on the emulator, 2026-12-23).
    Box(
        Modifier.align(Alignment.TopCenter).fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = 8.dp)))
            .scrimBehindStatusBar(Bg),
    )
}

/** What just happened, or the rare write the database refused (the forms refuse first). */
@Composable
private fun Messages(models: Models) {
    SettingsToast(models.settings.toast.now(), models.settings::clearToast)
    SettingsToast(models.goals.refused.now(), models.goals::clearRefused)
    SettingsToast(models.debts.refused.now(), models.debts::clearRefused)
    SettingsToast(models.find.toast.now(), models.find::clearToast)
    SettingsToast(models.fix.toast.now(), models.fix::clearToast)
    SettingsToast(models.lines.toast.now(), models.lines::clearToast)
}
