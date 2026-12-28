package gh.mutalib.sika.ui.accounts

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.TAG
import gh.mutalib.sika.accounts.Corrections
import gh.mutalib.sika.accounts.FixForm
import gh.mutalib.sika.accounts.ReadingRules
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.ui.settings.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FixStep { FORM, CHECKING, CHECKED, SAVING, DONE }

data class FixState(
    val row: TransactionEntity? = null,
    val form: FixForm? = null,
    val step: FixStep = FixStep.FORM,
    val checked: Corrections.Checked? = null,
    /** Why the learner would not take it, or what went wrong, in plain words. */
    val problem: String? = null,
)

/**
 * PLAN W2-8: "Fix this reading". Holds the form through a rotation. ⚠ Checking saves nothing; only
 * [save] does, and any change to a box after a check throws that check away, so what he agreed to
 * is always what is saved.
 */
class FixViewModel(app: Application) : AndroidViewModel(app) {

    private val db = SikaDatabase.get(app)
    private val _state = MutableStateFlow(FixState())
    val state: StateFlow<FixState> = _state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast
    fun clearToast() { _toast.value = null }

    fun open(rowId: Long) {
        _state.value = FixState()
        viewModelScope.launch {
            val row = db.transactions().byId(rowId)
            _state.value = if (row == null) FixState(problem = "That transaction is gone.") else FixState(row, FixForm.of(row))
        }
    }

    fun openIfNeeded(rowId: Long) {
        val s = _state.value
        if (s.row == null && s.problem == null) open(rowId)
    }

    fun edit(form: FixForm) = _state.update { it.copy(form = form, step = FixStep.FORM, checked = null, problem = null) }

    fun backToForm() = _state.update { it.copy(step = FixStep.FORM, checked = null, problem = null) }

    fun check() {
        val s = _state.value
        val row = s.row ?: return
        val correction = s.form?.correction(row) ?: return
        _state.update { it.copy(step = FixStep.CHECKING, problem = null) }
        viewModelScope.launch {
            val next = try {
                val (checked, reason) = Corrections.check(getApplication(), row.id, correction)
                if (checked != null) s.copy(step = FixStep.CHECKED, checked = checked, problem = null)
                else s.copy(step = FixStep.FORM, checked = null, problem = reason)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "fix reading: check failed", e)
                s.copy(step = FixStep.FORM, checked = null, problem = "The check didn't finish. Nothing was changed.")
            }
            // He may have gone back or opened another row while it ran.
            _state.update { now -> if (now.row?.id == row.id && now.step == FixStep.CHECKING) next else now }
        }
    }

    fun save() {
        val s = _state.value
        val row = s.row ?: return
        val spec = s.checked?.spec ?: return
        _state.update { it.copy(step = FixStep.SAVING) }
        viewModelScope.launch {
            val next = try {
                val id = Corrections.save(getApplication(), row.id, spec)
                if (id != null) s.copy(step = FixStep.DONE)
                else s.copy(step = FixStep.FORM, checked = null, problem = "That transaction is gone, so nothing was saved.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "fix reading: save failed", e)
                s.copy(
                    step = FixStep.FORM, checked = null,
                    problem = "Saving didn't finish. Look under Settings, Reading rules, to see if the rule is there.",
                )
            }
            _state.update { now -> if (now.row?.id == row.id && now.step == FixStep.SAVING) next else now }
        }
    }

    // ---- Settings › Reading rules -------------------------------------------------------------

    val rules: StateFlow<List<ReadingRules.Line>> =
        combine(db.templates().observe(), db.transactions().observeAll(), db.senders().observe()) { rules, rows, senders ->
            if (rules.isEmpty()) return@combine emptyList()
            val counts = ReadingRules.counts(rules, rows.filter { it.wallet == Wallet.OTHER })
            val byKey = senders.associateBy { it.key }
            rules.map { r ->
                ReadingRules.Line(
                    rule = r,
                    sender = byKey[r.senderKey]?.let { it.displayName ?: it.address } ?: r.senderKey,
                    wording = ReadingRules.wording(r.pattern),
                    texts = counts[r.id] ?: 0,
                )
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setEnabled(rule: TemplateEntity, on: Boolean) = change(if (on) "Rule on" else "Rule off") {
        Corrections.setEnabled(getApplication(), rule, on)
    }

    fun delete(rule: TemplateEntity) = change("Rule deleted") { Corrections.delete(getApplication(), rule) }

    private fun change(done: String, work: suspend () -> Corrections.Reprocessed) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            _toast.value = try {
                val r = work()
                val n = r.changed + r.newlyRead
                Toast(done + if (n == 0) ". No transactions changed." else if (n == 1) ". 1 transaction read again." else ". $n transactions read again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "reading rules: change failed", e)
                Toast("That didn't finish. Try again.", bad = true)
            } finally {
                _busy.value = false
            }
        }
    }
}
