package gh.mutalib.sika.ui.cash

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CashStartEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.parser.Direction
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import gh.mutalib.sika.widget.SikaWidget

/**
 * Physical cash, typed by hand (PLAN C1): the writes. The arithmetic is in `ledger/Cash.kt`.
 *
 * ⚠ **Every write goes to `cash_entries` / `cash_start`, never to `transactions`.** That table
 * is MTN's record; nothing typed here can reach reconciliation, the gap check, the fee totals or
 * the sweep, because none of them read these tables.
 */
class CashViewModel(app: Application) : AndroidViewModel(app) {

    private val cash = SikaDatabase.get(app).cash()

    /** Every entry plus the starting cash, live. */
    val book: StateFlow<CashBook> = observeBook(SikaDatabase.get(app))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CashBook.EMPTY)

    /**
     * Saves one entry: a new one when [id] is null, else an edit of that one.
     *
     * ⚠ An edit keeps the entry's `uid`, so a backup taken before the edit still recognises it
     * and restoring that backup does not bring the old version back as a second entry.
     */
    fun save(id: Long?, occurredAt: Long, direction: Direction, amount: Long, label: String?, note: String?) {
        if (amount <= 0L) return
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            if (id == null) {
                cash.insert(
                    CashEntryEntity(
                        uid = UUID.randomUUID().toString(),
                        occurredAt = occurredAt,
                        direction = direction,
                        amount = amount,
                        label = label,
                        note = cleanNote,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            } else {
                cash.update(id, occurredAt, direction, amount, label, cleanNote)
            }
            // PLAN B1: cash counts toward a category's limit, so a typed spend can cross one.
            BudgetAlert.check(getApplication())
            // PLAN W1: typed cash spent is in the widget's "spent", as on Home.
            SikaWidget.refresh(getApplication())
        }
    }

    /** Deletes one typed entry. Only cash can be deleted: these rows are his, not MTN's. */
    fun delete(id: Long) {
        viewModelScope.launch {
            cash.delete(id)
            BudgetAlert.check(getApplication())
            SikaWidget.refresh(getApplication()) // PLAN W1
        }
    }

    /**
     * "I have GHS 40 in cash right now." Stores the starting amount that makes cash left come to
     * exactly that, given everything already typed ([CashBook.startFor]).
     */
    fun setHaveNow(haveNow: Long) {
        viewModelScope.launch {
            val start = CashBook.startFor(haveNow, cash.all())
            cash.setStart(CashStartEntity(amount = start, setAt = System.currentTimeMillis()))
        }
    }

    /** Forgets the starting amount: cash left goes back to "not set". Entries are untouched. */
    fun clearStart() {
        viewModelScope.launch { cash.clearStart() }
    }

    companion object {
        /** The cash book as one live value, shared by Home, the report and this screen. */
        fun observeBook(db: SikaDatabase): Flow<CashBook> =
            combine(db.cash().observeAll(), db.cash().observeStart()) { entries, start -> CashBook(entries, start) }
    }
}
