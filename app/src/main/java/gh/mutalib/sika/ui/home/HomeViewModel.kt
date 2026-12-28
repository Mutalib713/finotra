package gh.mutalib.sika.ui.home

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.DemoMode
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.MoneyInPrefs
import gh.mutalib.sika.data.RuleEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.StarterPrefs
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ui.accounts.ChosenAccount
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ui.cash.CashViewModel
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.logPrivate
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.notify.PromptRules
import gh.mutalib.sika.sms.Sweeper
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import gh.mutalib.sika.widget.SikaWidget

/** Africa/Accra, UTC+0 with no daylight saving — stated rather than assumed. PROFILE.md § 7. */
val ACCRA: ZoneId = ZoneId.of("Africa/Accra")

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val db = SikaDatabase.get(app)
    private val dao = db.transactions()
    private val rules = db.rules()
    private val categoryDao = db.categories()
    private val itemDao = db.items()

    /**
     * The category list, live — a new one added from the sheet appears immediately.
     *
     * ⚠ **Visible only.** A category put away in Settings stops being offered here, which is
     * the entire point of putting one away. The screen that manages them reads `observeAll`
     * instead; wire this one to that by mistake and hiding does nothing at all.
     */
    /** PLAN I1: the money-in list the sheet offers while the Settings switch is on. */
    val moneyInCategories: StateFlow<List<CategoryEntity>> = categoryDao.observeVisibleMoneyIn()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** PLAN I1: whether money in is labelled at all. Off by default. */
    val labelMoneyIn: StateFlow<Boolean> = MoneyInPrefs.observe(app)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoneyInPrefs.enabled(app))

    val categories: StateFlow<List<CategoryEntity>> = categoryDao.observeVisible()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Sets a transaction's category, and optionally teaches Sika to do it automatically.
     *
     * @param alsoRemember writes a learn-once rule keyed on the counterparty and applies it
     * to every other row from the same party. This is the mechanism that makes labelling
     * decay toward zero work — risk #2 in PROFILE.md, label rot.
     *
     * The hand-set row is always [LabelSource.MANUAL], so a rule can never later overwrite
     * a decision made by hand.
     */
    /** How many transactions share [row]'s name and direction, for the sheet's "Always" box. */
    suspend fun timesWithSameName(row: TransactionEntity): Int {
        if (row.counterparty.isBlank()) return 0
        if (DemoMode.active) {
            return DemoMode.rows.value.orEmpty().count {
                it.counterparty == row.counterparty && it.direction == row.direction &&
                    PromptRules.offersAlways(it.shape, it.counterparty)
            }
        }
        return dao.countWithName(row.counterparty, row.direction)
    }

    fun setCategory(row: TransactionEntity, category: String, alsoRemember: Boolean) {
        // Demo rows are not in the database, so an edit has to land on them instead. See
        // DemoMode.edit for why a sandbox that ignores input is worse than none.
        if (DemoMode.active) {
            DemoMode.edit(row.id) { it.copy(label = category, labelSource = LabelSource.MANUAL) }
            if (alsoRemember && row.counterparty.isNotBlank()) {
                DemoMode.rows.value.orEmpty()
                    .filter { it.counterparty == row.counterparty && it.direction == row.direction }
                    .forEach { match ->
                        DemoMode.edit(match.id) { it.copy(label = category, labelSource = LabelSource.AUTO_RULE) }
                    }
            }
            return
        }
        viewModelScope.launch {
            dao.setLabel(row.id, category, LabelSource.MANUAL)
            if (alsoRemember && row.counterparty.isNotBlank()) {
                // PLAN I1: the rule carries the row's direction, so teaching "AUNTIE AMA =
                // From family" on money received never labels a payment to her.
                rules.put(RuleEntity(row.counterparty, category, System.currentTimeMillis(), row.direction))
                val touched = dao.applyRule(row.counterparty, category, row.direction)
                logPrivate { "rule '" + row.counterparty + "' -> '" + category + "'" }
                Log.i(TAG, "a learned rule was applied to " + touched + " rows")
            }
            // PLAN B1: a category just chosen can take it past a limit.
            BudgetAlert.check(getApplication())
            // PLAN W1: and it may be the widget's newest payment, or its closest limit.
            SikaWidget.refresh(getApplication())
        }
    }

    /**
     * Sets or clears a row's note — what this one payment was actually for.
     *
     * Never writes a rule, and never touches the label. A note describes one transaction and
     * generalises to nothing, which is the entire difference between it and a category.
     */
    fun setNote(row: TransactionEntity, note: String?) {
        if (DemoMode.active) {
            DemoMode.edit(row.id) { it.copy(note = note) }
            return
        }
        viewModelScope.launch { dao.setNote(row.id, note) }
    }

    /**
     * Saves what a payment bought (PLAN S1): its own category and name as the first item, and
     * [extras] as the rest. Called only when the sheet has extra items, or had them and the
     * last one was just removed — an ordinary payment still goes through [setCategory].
     *
     * ⚠ One database transaction ([gh.mutalib.sika.data.ItemDao.saveSplit]), which checks the
     * amounts against the payment and writes nothing if they do not fit. No rule is taught.
     */
    fun saveSplit(row: TransactionEntity, category: String, name: String?, extras: List<ItemEntity>) {
        // Demo rows live outside the database, and the sheet does not offer Split on them.
        if (DemoMode.active) return
        viewModelScope.launch {
            val ok = itemDao.saveSplit(row.id, category, name, extras)
            if (!ok) {
                Log.w(TAG, "a split did not fit its payment, so nothing was saved")
            } else {
                BudgetAlert.check(getApplication())
                SikaWidget.refresh(getApplication()) // PLAN W1
            }
        }
    }

    private val _refreshing = MutableStateFlow(false)

    /** True while a pull-to-refresh sweep is running. */
    val refreshing: StateFlow<Boolean> = _refreshing

    /**
     * Re-reads the inbox and re-runs reconciliation, on demand.
     *
     * ⚠ **A minimum visible duration is deliberate.** The sweep finishes in well under a
     * second on 300 messages, and an indicator that vanishes before it is seen reads as
     * "nothing happened" rather than "checked, nothing new".
     */
    fun refresh(context: Context) {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            val started = System.currentTimeMillis()
            runCatching { Sweeper.sweep(context) }
                .onFailure { Log.e(TAG, "refresh failed", it) }
            val elapsed = System.currentTimeMillis() - started
            if (elapsed < MIN_VISIBLE_MS) delay(MIN_VISIBLE_MS - elapsed)
            _refreshing.value = false
        }
    }

    /**
     * Records what the money behind a gap actually was.
     *
     * ⚠ **Writes the note and nothing else.** It does not clear the `GAP` flag: MTN still
     * never sent that message, and remembering the purchase does not make it exist. Passing
     * null clears the explanation again.
     */
    fun explainGap(rowId: Long, what: String?) {
        val clean = what?.trim()?.takeIf { it.isNotEmpty() }
        if (DemoMode.active) {
            DemoMode.edit(rowId) { it.copy(gapNote = clean) }
            return
        }
        viewModelScope.launch { dao.setGapNote(rowId, clean) }
    }

    /**
     * Files remembered money under a category, so it reaches that category's total.
     *
     * ⚠ **This is the only path in Sika that puts a figure into a total without a message
     * behind it**, and it is deliberate — Mutalib's decision, 2026-09-03. Passing the category
     * that is already set clears it again, so the choice is always reversible from the same
     * tap that made it.
     *
     * ⚠ It does not touch the GAP flag or the note. The hole is still a hole; this only says
     * where the money went.
     */
    fun fileGap(rowId: Long, category: String?) = fileGapImpl(rowId, category)

    /**
     * PLAN W2-4: "Count it" (true) or "Don't count it" (false) on a bank debit whose balance didn't
     * move. Stored on the row, reversible either way, and every total reads it at once.
     */
    fun setCountAnyway(rowId: Long, count: Boolean) {
        if (DemoMode.active) return
        viewModelScope.launch {
            dao.setCountAnyway(rowId, count)
            BudgetAlert.check(getApplication())
            SikaWidget.refresh(getApplication())
        }
    }

    /**
     * PLAN W2-5: "Not a move" — unties both rows of a "Moved between my wallets" pair and marks
     * them so the matcher never ties them again. Both count as ordinary spending and money in.
     */
    fun undoMove(rowId: Long) {
        if (DemoMode.active) return
        viewModelScope.launch {
            dao.undoMove(rowId)
            BudgetAlert.check(getApplication())
            SikaWidget.refresh(getApplication())
        }
    }

    private fun fileGapImpl(rowId: Long, category: String?) {
        if (DemoMode.active) {
            DemoMode.edit(rowId) { it.copy(gapCategory = category) }
            return
        }
        viewModelScope.launch {
            dao.setGapCategory(rowId, category)
            // PLAN B1: remembered money counts toward its category's limit, as in the report.
            BudgetAlert.check(getApplication())
            // PLAN W1: and toward "spent", which the widget shows.
            SikaWidget.refresh(getApplication())
        }
    }

    /**
     * Adds a category from the sheet. IGNORE on conflict, so a duplicate name is harmless.
     *
     * @param forMoneyIn true when the sheet is labelling money in (PLAN I1): the name joins
     * the money-in list, and is checked for duplicates against that list only.
     */
    fun addCategory(name: String, forMoneyIn: Boolean = false) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val all = categoryDao.all().filter { it.forMoneyIn == forMoneyIn }
            // ⚠ Case-insensitive (review C9): "food" and "Food" could both exist, and every
            // total would split between them. Re-adding an existing name brings it back out
            // instead.
            val existing = all.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            if (existing != null) {
                if (existing.isHidden) categoryDao.setHidden(existing.id, false)
            } else {
                val order = (all.filter { it.sortOrder < 99 }.maxOfOrNull { it.sortOrder } ?: 0) + 1
                categoryDao.insert(CategoryEntity(name = clean, sortOrder = order, forMoneyIn = forMoneyIn))
            }
            StarterPrefs.forgetDeleted(getApplication(), SikaDatabase.starterKey(forMoneyIn, clean))
        }
    }

    /**
     * The whole ledger, folded into what Home shows.
     *
     * Reading everything and folding in memory rather than querying per period: a few hundred
     * rows is nothing, and it means the month card and the week chart come from one read
     * rather than three. Revisit if the ledger ever reaches thousands.
     */
    val state: StateFlow<HomeState> = combine(
        dao.observeAll(), itemDao.observeAll(), DemoMode.rows, categoryDao.observeAll(),
        // PLAN D1: cash and debts ride together, because combine takes at most five flows.
        // PLAN W2-6: and the chosen account, for the same reason.
        combine(CashViewModel.observeBook(db), db.debts().observeAll(), ChosenAccount.follow(app)) { c, d, choice ->
            Triple(c, DebtBook(d), choice)
        },
    ) { all, items, demo, cats, (cash, debts, choice) ->
        // Demo rows replace the ledger for display only; nothing is ever written. They have no
        // items: their ids are made up, so a real item could otherwise attach to a demo row.
        // PLAN C1: and no cash. His real cash next to made-up MoMo rows is neither one nor the other.
        if (demo != null) homeState(demo, emptyMap(), cats, CashBook.EMPTY, choice = choice, cashOffered = false)
        else homeState(all, items.groupBy { it.transactionId }, cats, cash, debts, choice)
    }
        // S11: the fold reads every row, so it runs off the main (drawing) thread.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    private companion object {
        const val MIN_VISIBLE_MS = 600L
    }
}
