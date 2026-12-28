/*
 * The view models behind the screens, and everything they show, gathered in one place so that every
 * screen and sheet works from the same figures.
 */
package gh.mutalib.sika.ui.app

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import gh.mutalib.sika.accounts.ReadingRules
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.RuleEntity
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.DemoMode
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.sms.LastRead
import gh.mutalib.sika.ui.accounts.FindViewModel
import gh.mutalib.sika.ui.accounts.FixViewModel
import gh.mutalib.sika.ui.accounts.YourAccounts
import gh.mutalib.sika.ui.accounts.LinesViewModel
import gh.mutalib.sika.ui.cash.CashViewModel
import gh.mutalib.sika.ui.debts.DebtsState
import gh.mutalib.sika.ui.debts.DebtsViewModel
import gh.mutalib.sika.ui.goals.GoalsState
import gh.mutalib.sika.ui.goals.GoalsViewModel
import gh.mutalib.sika.ui.home.HomeState
import gh.mutalib.sika.ui.home.HomeViewModel
import gh.mutalib.sika.ui.report.ReportViewModel
import gh.mutalib.sika.ui.settings.SettingsState
import gh.mutalib.sika.ui.settings.SettingsViewModel
import gh.mutalib.sika.ui.settings.TermsViewModel
import kotlinx.coroutines.flow.StateFlow

/** One of each, shared by every screen and sheet. */
internal class Models(
    val home: HomeViewModel,
    val cash: CashViewModel,
    val goals: GoalsViewModel,
    val debts: DebtsViewModel,
    val report: ReportViewModel,
    val settings: SettingsViewModel,
    val terms: TermsViewModel,
    val find: FindViewModel,
    val fix: FixViewModel,
    val lines: LinesViewModel,
)

@Composable
internal fun models() = Models(
    viewModel(), viewModel(), viewModel(), viewModel(), viewModel(), viewModel(), viewModel(), viewModel(), viewModel(),
    viewModel(),
)

/**
 * Everything the screens show, read once at the top.
 *
 * ⚠ Read here and not by each screen, so none of them opens on a count of zero, or an empty list,
 * that only means "not read yet".
 */
internal class Shown(
    val home: HomeState,
    val cash: CashBook,
    val goals: GoalsState,
    val debts: DebtsState,
    val settings: SettingsState,
    val terms: List<TermEntity>,
    val accounts: YourAccounts,
    val readingRules: List<ReadingRules.Line>,
    val rules: List<RuleEntity>,
    val reviewQueue: List<TransactionEntity>,
    val lastRead: LastRead.Snapshot,
    val categories: List<CategoryEntity>,
    val moneyInCategories: List<CategoryEntity>,
    val labelMoneyIn: Boolean,
    /** PLAN A2: the senders with several accounts. */
    val senders: List<SenderAccounts>,
) {
    /** ⚠ All of it starts empty, and empty is not the same as nothing: the ledger isn't read yet. */
    val stillReading: Boolean get() = home.loading || goals.loading || settings.loading

    /** ⚠ Looks through the whole ledger, not this month: anything tapped anywhere must open (review S5). */
    fun payment(id: Long?): TransactionEntity? =
        id?.let { home.allDays.asSequence().flatMap { day -> day.rows }.firstOrNull { it.id == id } }

    /** The accounts [row]'s sender has, when it has several. */
    fun severalFor(row: TransactionEntity): SenderAccounts? =
        senders.firstOrNull { it.several && it.chain == Reconciler.senderChainOf(row) && !Reconciler.printsAccount(row) }
}

@Composable
internal fun Models.shown() = Shown(
    home = home.state.now(),
    cash = cash.book.now(),
    goals = goals.state.now(),
    debts = debts.state.now(),
    settings = settings.state.now(),
    terms = terms.terms.now(),
    accounts = find.accounts.now(),
    readingRules = fix.rules.now(),
    rules = settings.rules.now(),
    reviewQueue = settings.reviewQueue.now(),
    lastRead = settings.lastRead.now(),
    categories = home.categories.now(),
    moneyInCategories = home.moneyInCategories.now(),
    labelMoneyIn = home.labelMoneyIn.now(),
    senders = if (DemoMode.active) emptyList() else lines.senders.now(), // made-up rows have one account each
)

@Composable
internal fun <T> StateFlow<T>.now(): T = collectAsStateWithLifecycle().value
