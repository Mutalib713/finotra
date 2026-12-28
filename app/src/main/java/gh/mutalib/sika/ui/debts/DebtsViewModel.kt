package gh.mutalib.sika.ui.debts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.data.DemoMode
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.ui.settings.Toast
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import gh.mutalib.sika.widget.SikaWidget

/**
 * What the people screens show.
 *
 * @param offered false in demo mode, where Home's people card is hidden — the rule cash and goals
 * keep: his real friends next to made-up payments are neither one nor the other.
 */
data class DebtsState(
    val book: DebtBook = DebtBook.EMPTY,
    val offered: Boolean = true,
)

/**
 * Who owes whom (PLAN D1): the writes. The arithmetic is in `ledger/Debts.kt`; the checks run
 * again inside the database (`DebtDao`), so a stale screen can't save past what is owed.
 *
 * ⚠ **Writes go to `debts` and nowhere else.** Marking a payment as lent changes no MoMo row,
 * no label, no balance: it adds lines that the totals read.
 */
class DebtsViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = SikaDatabase.get(app).debts()

    val state: StateFlow<DebtsState> = combine(dao.observeAll(), DemoMode.rows) { lines, demo ->
        DebtsState(DebtBook(lines), offered = demo == null)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DebtsState())

    private val _refused = MutableStateFlow<Toast?>(null)

    /** A write the database refused, in words, for the app's toast. Rare: the forms refuse first. */
    val refused: StateFlow<Toast?> = _refused
    fun clearRefused() { _refused.value = null }

    /** A typed line: cash lent, money borrowed, a debt from before Sika, a repayment in cash. */
    fun addTyped(person: String, kind: DebtKind, amount: Long, occurredAt: Long, note: String?) {
        if (amount <= 0L || Debts.cleanName(person).isEmpty()) return
        viewModelScope.launch {
            val all = dao.all()
            val id = dao.addTyped(
                DebtEntity(
                    uid = UUID.randomUUID().toString(),
                    person = Debts.spelling(person, all),
                    kind = kind,
                    amount = amount,
                    occurredAt = occurredAt,
                    note = note?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = System.currentTimeMillis(),
                ),
            )
            if (id == -1L) _refused.value = Toast("Not saved: that's more than is owed.", bad = true)
        }
    }

    /**
     * Marks MoMo [row] as lent, borrowed or paid back, in [parts]; empty [parts] un-marks it.
     *
     * ⚠ A person already on this payment keeps their line's uid, so a backup taken before the
     * change still matches it on restore instead of adding it a second time.
     */
    fun saveForPayment(row: TransactionEntity, kind: DebtKind, parts: List<Debts.Part>) {
        viewModelScope.launch {
            val all = dao.all()
            val before = all.filter { it.txId == row.txId }
            val now = System.currentTimeMillis()
            val lines = parts.map { part ->
                val name = Debts.spelling(part.person, all)
                val kept = before.firstOrNull { Debts.key(it.person) == Debts.key(name) && it.kind == kind }
                DebtEntity(
                    uid = kept?.uid ?: UUID.randomUUID().toString(),
                    person = name,
                    kind = kind,
                    amount = part.amount ?: 0L,
                    // The payment's own time, so the line sits on the day the money moved.
                    occurredAt = row.occurredAt,
                    txId = row.txId,
                    note = kept?.note,
                    createdAt = kept?.createdAt ?: now,
                )
            }
            if (!dao.saveForPayment(row.txId, kind, lines)) {
                _refused.value = Toast("Not saved: that doesn't fit this payment or what is owed.", bad = true)
                return@launch
            }
            // PLAN B1: lending part of a payment lowers what counts toward its limit. Checked
            // quietly, as after any change that moves a category total.
            BudgetAlert.check(getApplication())
            // PLAN W1: lent money leaves the widget's "spent", and its newest line says "Lent to".
            SikaWidget.refresh(getApplication())
        }
    }

    /** Deletes one typed line; refused when it would leave someone paid back past what they owe. */
    fun delete(id: Long) {
        viewModelScope.launch {
            if (!dao.delete(id)) {
                _refused.value = Toast("Not deleted: some of it was already paid back.", bad = true)
            }
        }
    }
}
