package gh.mutalib.sika.ui.settings

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.BackupIo
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.MoneyInPrefs
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.RuleEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.StarterPrefs
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.sms.LastRead
import gh.mutalib.sika.sms.SetAside
import gh.mutalib.sika.sms.SetAsideSms
import gh.mutalib.sika.sms.Sweeper
import gh.mutalib.sika.ui.agree
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.home.ACCRA
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import gh.mutalib.sika.widget.SikaWidget

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val db = SikaDatabase.get(app)
    private val transactions = db.transactions()
    private val categoryDao = db.categories()
    private val ruleDao = db.rules()
    private val items = db.items()

    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast
    fun clearToast() { _toast.value = null }

    /**
     * The full result of an import, held only when there is something a one-line toast cannot
     * say — namely *which* rows could not be read.
     *
     * ⚠ A count is not enough here. "3 rows could not be read" tells you something went wrong
     * and gives you no way to look at it; the line numbers let the file be opened and the rows
     * found. Mutalib's own instinct about gaps applies to this too: knowing is the point.
     */
    private val _importReport = MutableStateFlow<BackupIo.Import?>(null)
    val importReport: StateFlow<BackupIo.Import?> = _importReport
    fun clearImportReport() { _importReport.value = null }

    private val _busy = MutableStateFlow(false)

    /** True while a file is being read or written, so the row can say so instead of looking dead. */
    val busy: StateFlow<Boolean> = _busy

    val state: StateFlow<SettingsState> = combine(
        categoryDao.observeAll(),
        // PLAN S1: an item of a split payment is a use of its category too, so the count
        // the Categories screen shows (and its "unused, so deletable") includes items.
        // PLAN C1: and typed cash filed under it.
        combine(
            categoryDao.observeUsage(), items.observeUsage(),
            db.cash().observeUsage(),
        ) { a, b, c -> a + b + c },
        transactions.observeAll(),
        transactions.observeReviewQueue().map { it.size },
        ruleDao.observeAll().map { it.size },
    ) { categories, usage, all, review, ruleCount ->
        // Keyed by direction too (PLAN I1): money in labelled "Other" is not a use of the
        // spending "Other", and the other way round.
        val uses = usage.groupBy({ it.name to it.direction }, { it.uses }).mapValues { it.value.sum() }
        SettingsState(
            loading = false,
            transactions = all.size,
            gaps = all.count { it.reconciled == Reconciled.GAP },

            needsReview = review,
            categories = categories.filter { !it.forMoneyIn }
                .map { CategoryRow(it, uses[it.name to Direction.OUT] ?: 0) },
            rulesCount = ruleCount,
            moneyInCategories = categories.filter { it.forMoneyIn }
                .map { CategoryRow(it, uses[it.name to Direction.IN] ?: 0) },
        )
    }
        // S11: counts over every row; off the drawing thread.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    val rules: StateFlow<List<RuleEntity>> = ruleDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Messages the parser refused, newest first. Sacred Rule 7 made visible. */
    val reviewQueue: StateFlow<List<TransactionEntity>> = transactions.observeReviewQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** PLAN T2: when the inbox was last read, and the newest MoMo text seen. */
    val lastRead: StateFlow<LastRead.Snapshot> = LastRead.observe(app)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LastRead.Snapshot(null, null))

    /**
     * PLAN T1: MoMo texts judged not to be money. Null until asked for — reading the inbox
     * is not free, and most visits to the review screen are about the queue above it.
     */
    private val _setAside = MutableStateFlow<List<SetAsideSms>?>(null)
    val setAside: StateFlow<List<SetAsideSms>?> = _setAside

    fun loadSetAside() {
        viewModelScope.launch { _setAside.value = SetAside.load(getApplication()) }
    }

    // ------------------------------------------------------------------ categories

    /**
     * Sets, changes or removes (null) a category's monthly limit (PLAN B1).
     *
     * ⚠ **This month's alert record for the category is wiped, then whatever the NEW limit
     * already makes crossed is recorded silently.** Two reasons, both about the screen he is
     * looking at when he does this:
     *  * a notification about a limit he is setting this second says nothing the screen does not;
     *  * after raising Food from 100 to 200, reaching 160 is a new 80% and must still alert,
     *    so the record kept against the old limit has to go.
     */
    fun setLimit(row: CategoryRow, limit: Long?) {
        viewModelScope.launch {
            val name = row.category.name
            categoryDao.setLimit(row.category.id, limit)
            db.budgetAlerts().forget(Budget.monthKey(LocalDate.now(ACCRA)), name)
            BudgetAlert.check(getApplication(), notify = false, only = name)
            // PLAN W1: the widget's "closest to its limit" line reads every limit.
            SikaWidget.refresh(getApplication())
            _toast.value = Toast(
                if (limit == null || limit <= 0L) "$name has no limit now."
                else "$name: a limit of ${limit.asCedis()} a month.",
            )
        }
    }

    fun setHidden(row: CategoryRow, hidden: Boolean) {
        viewModelScope.launch {
            categoryDao.setHidden(row.category.id, hidden)
            // PLAN B1: a put-away category is not measured against its limit. Bringing one back
            // records what is already crossed without posting, like setting a limit does.
            if (!hidden && row.category.monthlyLimit != null) {
                BudgetAlert.check(getApplication(), notify = false, only = row.category.name)
            }
            // PLAN W1: a put-away category leaves the widget's limit line, and comes back to it.
            SikaWidget.refresh(getApplication())
            _toast.value = Toast(
                if (hidden) {
                    "${row.category.name} put away. Its transactions keep the label."
                } else {
                    "${row.category.name} is back in the list."
                },
            )
        }
    }

    /**
     * Deletes a selection of put-away categories, and reports honestly on any it could not.
     *
     * ⚠ **Re-checks usage inside the transaction rather than trusting the screen.** The rows
     * on screen were read a moment ago; a cash-out notification answered in the shade since
     * then could have put a transaction into one of these very categories. The database is the
     * only thing that knows, and it is asked at the moment of deleting.
     *
     * ⚠ **A refusal is never silent, and never destructive.** Anything that turns out to hold
     * transactions is put away instead and named in the message. The alternative — deleting it
     * anyway — keeps the money and throws away the only record of what the money was for.
     *
     * ⚠ **Takes a list because deleting is a selection now, not a per-row button.** Mutalib's
     * call on 2026-09-03: every category gets the minus, and the bin moved to a long-press on
     * the put-away side. Looping a single-row version here would fire one toast per row and
     * leave whichever landed last on screen.
     */
    fun deleteMany(rows: List<CategoryRow>) {
        if (rows.isEmpty()) return
        viewModelScope.launch {
            val kept = mutableListOf<String>()
            var deleted = 0
            for (row in rows) {
                val name = row.category.name
                if (categoryDao.deleteIfUnused(row.category.id, name, row.category.forMoneyIn)) {
                    deleted++
                    // A starter deleted on purpose must not be re-added by the next sweep.
                    if (row.category.isDefault) {
                        StarterPrefs.rememberDeleted(
                            getApplication(), SikaDatabase.starterKey(row.category.forMoneyIn, name),
                        )
                    }
                } else {
                    categoryDao.setHidden(row.category.id, true)
                    kept += name
                }
            }
            // PLAN W1: a deleted or put-away category can no longer be the widget's limit line.
            SikaWidget.refresh(getApplication())
            _toast.value = when {
                kept.isEmpty() -> Toast(count(deleted, "category", "categories") + " deleted.")
                deleted == 0 -> Toast(
                    kept.joinToString(" and ") + " " + agree(kept.size, "has", "have") +
                        " transactions now, so " + agree(kept.size, "it was", "they were") +
                        " put away instead.",
                    bad = true,
                )
                else -> Toast(
                    count(deleted, "category", "categories") + " deleted. " +
                        kept.joinToString(" and ") + " " + agree(kept.size, "has", "have") +
                        " transactions now, so " + agree(kept.size, "it was", "they were") +
                        " put away instead.",
                    bad = true,
                )
            }
        }
    }

    /** @param forMoneyIn true when adding from the money-in labels screen (PLAN I1). */
    fun add(name: String, forMoneyIn: Boolean = false) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val list = categoryDao.all().filter { it.forMoneyIn == forMoneyIn }
            val existing = list.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            if (existing != null) {
                // Adding a name that is only put away should bring it back, not fail silently
                // with "already exists" on a category the list is not even showing.
                if (existing.isHidden) {
                    categoryDao.setHidden(existing.id, false)
                    _toast.value = Toast("$clean was put away. It is back in the list.")
                } else {
                    _toast.value = Toast("You already have a $clean.", bad = true)
                }
                return@launch
            }
            val order = (list.filter { it.sortOrder < 99 }.maxOfOrNull { it.sortOrder } ?: 0) + 1
            categoryDao.insert(CategoryEntity(name = clean, sortOrder = order, forMoneyIn = forMoneyIn))
            StarterPrefs.forgetDeleted(getApplication(), SikaDatabase.starterKey(forMoneyIn, clean))
            _toast.value = Toast("$clean added.")
        }
    }

    // ------------------------------------------------------------------ money in (PLAN I1)

    /** Whether money in is labelled. Off by default, his call 2026-12-06. */
    val labelMoneyIn: StateFlow<Boolean> = MoneyInPrefs.observe(app)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoneyInPrefs.enabled(app))

    fun setLabelMoneyIn(on: Boolean) {
        MoneyInPrefs.set(getApplication(), on)
        _toast.value = Toast(
            if (on) "Money in can be labelled now. Tap any money in to give it one."
            else "Money in is just money in again. Labels you gave it are kept, only hidden.",
        )
    }

    // ------------------------------------------------------------------ rules

    fun forget(rule: RuleEntity) {
        viewModelScope.launch {
            ruleDao.delete(rule.counterparty, rule.direction)
            _toast.value = Toast("Finotra will stop labelling ${RowFacts.name(rule.counterparty)} on its own.")
        }
    }

    // ------------------------------------------------------------------ the file

    fun export(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val result = BackupIo.export(getApplication(), uri)
            _busy.value = false
            _toast.value = result.error?.let { Toast(it, bad = true) }
                ?: Toast("Saved " + count(result.rows, "transaction") + ", with every label.")
        }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val r = BackupIo.import(getApplication(), uri)
            // The file can bring back accounts to read, and rows whose balances were never checked
            // together, so what an ordinary opening does runs now rather than at the next one.
            if (r.error == null && !r.changedNothing) {
                try {
                    Sweeper.sweep(getApplication())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The file itself is in and saved. The next opening does this again.
                    Log.e(TAG, "restore: reading the texts afterwards failed", e)
                }
            }
            _busy.value = false
            when {
                r.error != null -> _toast.value = Toast(r.error, bad = true)
                r.changedNothing -> _toast.value = Toast("Everything in that file was already here.")
                // Something was skipped: the numbers deserve a panel, not a line that
                // disappears in three seconds.
                r.problems.isNotEmpty() -> _importReport.value = r
                else -> _toast.value = Toast(summarise(r))
            }
        }
    }

    /**
     * Says what changed, in the order that matters, and leaves out the zeroes.
     *
     * Both sentences come from [headline] and [skipped], which the report dialog also uses, so
     * the toast and the dialog cannot describe the same restore differently.
     */
    private fun summarise(r: BackupIo.Import): String {
        val head = headline(r)
        return if (r.problems.isEmpty()) head else head + " " + skipped(r.problems.size)
    }
}
