package gh.mutalib.sika.ui.accounts

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.TAG
import gh.mutalib.sika.accounts.AccountScan
import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Kind
import gh.mutalib.sika.accounts.FindAccounts.Report
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Said
import gh.mutalib.sika.accounts.FindFlow.Step
import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.LineSorter.split
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.Sweeper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the "Find my accounts" screens draw. */
data class FindState(
    val step: Step = Step.INTRO,
    val progress: AccountScan.Progress = AccountScan.Progress.Senders,
    val report: Report? = null,
    val ticks: Map<String, Boolean> = emptyMap(),
    val said: Map<String, Said> = emptyMap(),
    /** Names typed straight onto a row (first run), as typed. */
    val names: Map<String, String> = emptyMap(),
    /** He stopped the scan, so [report] may not hold everything. */
    val stopped: Boolean = false,
    val done: FindFlow.Done? = null,
)

/**
 * PLAN W2-7: runs the scan, holds what he ticks, saves it and has the texts read.
 *
 * ⚠ **Held here, not on the screen, so turning the phone does not start the scan again** or lose
 * his ticks. Nothing is stored until he saves; leaving the screen throws the scan away ([leave]).
 */
class FindViewModel(app: Application) : AndroidViewModel(app) {

    private val db = SikaDatabase.get(app)
    private val _state = MutableStateFlow(FindState())
    val state: StateFlow<FindState> = _state

    private var job: Job? = null
    /** He left while the save was running: it finishes, and the next visit starts at the intro. */
    private var leftWhileSaving = false
    @Volatile private var stopped = false

    /** [setup]: on first run every account is listed, also one a restored backup already knew. */
    fun scan(byHand: Boolean = false, setup: Boolean = false) {
        job?.cancel()
        stopped = false
        _state.value = FindState(step = Step.SCANNING)
        job = viewModelScope.launch {
            val began = SystemClock.elapsedRealtime()
            try {
                val found = AccountScan.run(getApplication(), { stopped }) { p -> _state.update { it.copy(progress = p) } }
                val report = if (setup) found?.let(FindFlow::allNew) else found
                // A phone with few texts is done in a blink, and a screen that only flashes past
                // looks broken.
                while (setup && !stopped && SystemClock.elapsedRealtime() - began < SHORTEST_SCAN) delay(50)
                _state.value = when {
                    report == null -> FindState(step = Step.NO_ACCESS)
                    byHand -> FindState(step = Step.MANUAL, report = report)
                    else -> FindState(step = FindFlow.afterScan(report), report = report, stopped = stopped)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                Log.w(TAG, "find accounts: no SMS access", e)
                _state.value = FindState(step = Step.NO_ACCESS)
            } catch (e: Exception) {
                Log.e(TAG, "find accounts: scan failed", e)
                _state.value = FindState(step = Step.FAILED)
            }
        }
    }

    /** Ends a running scan early and shows what it found so far. */
    fun stopScan() { stopped = true }

    /** Back from any step: to the intro, throwing away a running scan. */
    fun toIntro() {
        if (_state.value.step == Step.SAVING) return
        job?.cancel()
        _state.value = FindState()
    }

    /** The screen was closed. A running save is left to finish; anything else is thrown away. */
    fun leave() {
        if (_state.value.step == Step.SAVING) leftWhileSaving = true else toIntro()
    }

    fun tick(key: String, on: Boolean) = _state.update { it.copy(ticks = it.ticks + (key to on)) }

    /** He said what an Identify sender is: that also ticks it, because it is why he said so. */
    fun identify(key: String, said: Said) = _state.update {
        it.copy(
            said = it.said + (key to said),
            ticks = it.ticks + (key to true),
            names = if (said.name != null) it.names + (key to said.name) else it.names,
        )
    }

    fun rename(key: String, name: String) = _state.update { it.copy(names = it.names + (key to name)) }

    /** [setup]: nothing has been read yet on first run, so the built-in accounts are read now too. */
    fun save(setup: Boolean = false) {
        val s = _state.value
        val report = s.report ?: return
        val adding = if (setup) FindFlow.chosen(report, s.ticks) else FindFlow.toAdd(report, s.ticks)
        saveThenRead(adding) {
            // Only what was on the screen: on a second scan, the senders he was not shown keep the
            // choice he already made for them.
            AccountScan.save(
                getApplication(),
                report.copy(found = FindFlow.shown(report)),
                s.ticks,
                FindFlow.identified(s.said, s.names),
            )
        }
    }

    fun saveByHand(sender: Found, kind: Kind, name: String) =
        saveThenRead(listOf(sender)) { AccountScan.saveByHand(getApplication(), sender, kind, name) }

    private fun saveThenRead(adding: List<Found>, store: suspend () -> Unit) {
        _state.update { it.copy(step = Step.SAVING) }
        job = viewModelScope.launch {
            var readLater = false
            try {
                store()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "find accounts: save failed", e)
                finish(FindState(step = Step.FAILED))
                return@launch
            }
            if (adding.isNotEmpty()) {
                try {
                    Sweeper.sweep(getApplication())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Saved, so the next launch's sweep reads them. Said, not hidden.
                    Log.e(TAG, "find accounts: reading the new senders failed", e)
                    readLater = true
                }
            }
            val senders = db.senders().all()
            AccountNames.set(senders, db.lines().all())
            val added = adding.map { f ->
                val rows = db.transactions().fromOtherSender(f.senderKey)
                val line = f.line
                FindFlow.Added(
                    name = if (line != null) AccountNames.ofLine(line.chain, line.line, Accounts.senderNameOf(f.address))
                    else senders.firstOrNull { it.key == f.key }?.displayName ?: f.address,
                    transactions = if (line != null) rows.count { it.parsedOk && it.line == line.line } else transactionsOf(f.address),
                    // A text it couldn't read has no account, so it is said once, on the first.
                    unread = if (line == null || line.place == 0) rows.count { !it.parsedOk } else 0,
                )
            }
            finish(FindState(step = Step.DONE, done = FindFlow.Done(added, readLater)))
        }
    }

    private fun finish(next: FindState) {
        _state.value = if (leftWhileSaving) FindState() else next
        leftWhileSaving = false
    }

    // ---- "Your accounts" ----------------------------------------------------------------------

    val accounts: StateFlow<YourAccounts> =
        combine(db.senders().observe(), db.transactions().observeAll(), db.lines().observe()) { senders, rows, lines ->
            val read = rows.filter { it.parsedOk }
            val perWallet = read.groupingBy { it.wallet }.eachCount()
            val perSender = read.filter { it.wallet == Wallet.OTHER }
                .groupingBy { it.sender.orEmpty().trim().lowercase() }.eachCount()
            val stored = senders.associateBy { it.key }
            // PLAN A2: a sender with several accounts is listed once for each, with its own switch.
            val several = lines.groupBy { it.senderKey }.mapValues { it.value.split() }.filterValues { it.size > 1 }
            fun each(sender: SenderEntity, all: Int): List<AccountLine> = several[sender.key]?.map { line ->
                AccountLine(
                    sender.copy(ticked = sender.ticked && line.ticked),
                    read.count { it.line == line.line && Reconciler.senderChainOf(it) == line.chain }, line.line,
                )
            } ?: listOf(AccountLine(sender, all))
            val (builtInOn, builtInOff) = Wallet.entries.flatMap { w ->
                val address = w.sender ?: return@flatMap emptyList()
                each(stored[FindAccounts.keyOf(address)] ?: FindAccounts.builtIn(address), perWallet[w] ?: 0)
            }.partition { it.sender.ticked }
            val (added, left) = senders.filter { Wallet.forSender(it.address) == null }
                .flatMap { each(it, perSender[it.key] ?: 0) }
                .partition { it.sender.ticked }
            YourAccounts(
                builtIn = builtInOn,
                added = added,
                notRead = builtInOff + left,
                connected = senders.sumOf { s -> if (!s.ticked) 0 else several[s.key]?.count { it.ticked } ?: 1 },
                imported = read.size,
            )
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), YourAccounts())

    /** What just happened on "Your accounts", said once. */
    private val _toast = MutableStateFlow<gh.mutalib.sika.ui.settings.Toast?>(null)
    val toast: StateFlow<gh.mutalib.sika.ui.settings.Toast?> = _toast
    fun clearToast() { _toast.value = null }

    fun describe(sender: SenderEntity, said: Said) {
        viewModelScope.launch {
            db.senders().upsertAll(listOf(sender.copy(kind = said.kind.name, displayName = said.name)))
        }
    }

    private suspend fun transactionsOf(address: String): Int {
        val rows = db.transactions()
        return Wallet.forSender(address)?.let { rows.countRead(it.name) }
            ?: rows.fromOtherSender(FindAccounts.keyOf(address)).count { it.parsedOk }
    }

    /** Starts or stops reading a sender's texts. Rows already in the ledger stay either way. */
    fun setReading(sender: SenderEntity, on: Boolean, said: Said? = null) {
        viewModelScope.launch {
            val name = said?.name ?: nameOf(sender)
            db.senders().upsertAll(
                listOf(
                    sender.copy(
                        ticked = on,
                        kind = said?.kind?.name ?: sender.kind,
                        displayName = if (said != null) said.name else sender.displayName,
                    ),
                ),
            )
            if (!on) {
                _toast.value = gh.mutalib.sika.ui.settings.Toast("Finotra stopped reading $name. What it already read stays.")
                return@launch
            }
            _toast.value = try {
                Sweeper.sweep(getApplication())
                val n = transactionsOf(sender.address)
                gh.mutalib.sika.ui.settings.Toast(
                    "Reading $name. " + if (n == 1) "1 transaction in your ledger." else "$n transactions in your ledger.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "your accounts: reading failed", e)
                gh.mutalib.sika.ui.settings.Toast("$name is switched on, but its texts couldn't be read now. Finotra tries again next time it opens.", bad = true)
            }
        }
    }
}

/** The least time the first-run scanning screen stays up, in ms. */
private const val SHORTEST_SCAN = 1_000L
