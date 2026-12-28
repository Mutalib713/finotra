package gh.mutalib.sika.ui.accounts

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.LinePass
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.sms.Sims
import gh.mutalib.sika.sms.Sweeper
import gh.mutalib.sika.ui.settings.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** PLAN A2: the senders with several accounts, and everything he can answer or change about them. */
class LinesViewModel(app: Application) : AndroidViewModel(app) {

    private val db = SikaDatabase.get(app)

    val senders: StateFlow<List<SenderAccounts>> =
        combine(db.lines().observe(), db.transactions().observeAll(), db.senders().observe()) { lines, rows, names ->
            AccountNames.set(names, lines) // a rename must reach these names too
            SenderAccounts.from(lines, rows, Sims::label)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast
    fun clearToast() { _toast.value = null }

    /** "It's one account." */
    fun join(chain: String) = answer("Kept as one account.") { LinePass.join(getApplication(), chain) }

    /** "They're two", or taking "It's one account" back. */
    fun split(chain: String) = answer(null) { LinePass.split(getApplication(), chain) }

    fun name(chain: String, names: Map<Int, String>) = answer(null) { LinePass.name(getApplication(), chain, names) }

    /** This payment is on another account than Finotra thought. */
    fun move(rowId: Long, line: Int) = answer(null) { LinePass.move(getApplication(), rowId, line) }

    /** Starts or stops reading one account of a sender. Rows already in the ledger stay either way. */
    fun setReading(chain: String, line: Int, on: Boolean) {
        val of = senders.value.firstOrNull { it.chain == chain } ?: return
        val account = of.accounts.firstOrNull { it.line == line } ?: return
        val name = if (account.tied) of.sender else account.name
        answer(if (on) "Reading $name." else "Finotra stopped reading $name. What it already read stays.") {
            LinePass.setReading(getApplication(), chain, line, on)
            if (on) Sweeper.sweep(getApplication())
        }
    }

    private fun answer(done: String?, work: suspend () -> Unit) {
        viewModelScope.launch {
            _toast.value = try {
                work()
                done?.let { Toast(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "accounts: his answer could not be saved", e)
                Toast("That couldn't be saved. Please try again.", bad = true)
            }
        }
    }
}
