package gh.mutalib.sika.ledger

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import gh.mutalib.sika.TAG
import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.LineState
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.LineSorter.split
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.Sims
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs [LineSorter] over the stored ledger and saves what it finds (PLAN A2-3). The thin database half, like
 * [ReconcilePass], and always before it: each account's balance is checked on its own.
 */
object LinePass {

    /** One change at a time: a text arriving while he answers must not write back what he just changed. */
    private val turn = Mutex()

    suspend fun run(context: Context): Unit = turn.withLock { sort(context) }

    private suspend fun sort(context: Context): Unit = withContext(Dispatchers.IO) {
        val db = SikaDatabase.get(context)
        val rows = db.transactions().allChronological()
        val known = db.lines().all()
        val result = LineSorter.sort(rows, known, Sims.inPhone(rows.mapNotNull { it.simId }.toSet()))
        val changed = result.lines - known.toSet()
        val gone = known.filter { old -> result.lines.none { it.chain == old.chain && it.line == old.line } }
        if (result.placed.isEmpty() && changed.isEmpty() && gone.isEmpty()) return@withContext
        db.withTransaction {
            result.placed.forEach { db.lines().setLine(it.id, it.line, it.by) }
            db.lines().upsertAll(changed)
            gone.forEach { db.lines().delete(it.chain, it.line) }
        }
        AccountNames.setLines(result.lines)
        Log.i(TAG, "accounts: ${result.placed.size} row(s) sorted, ${result.lines.count { it.state == LineState.NEW }} new")
    }

    // ---- his answers ---------------------------------------------------------------------------------------

    /** "It's one account": everything goes back to the first, and the same evidence is never asked about again. */
    suspend fun join(context: Context, chain: String) = answer(context, chain, LineSorter::joined)

    /** "They're two": what was only a question is split now. Also how "It's one account" is taken back. */
    suspend fun split(context: Context, chain: String) = answer(context, chain) { it.copy(state = LineState.KEPT) }

    /** His names, by line. Answers the card on Home as well. */
    suspend fun name(context: Context, chain: String, names: Map<Int, String>) = answer(context, chain) { line ->
        val settled = if (line.state == LineState.NEW) line.copy(state = LineState.KEPT) else line
        names[line.line]?.let { settled.copy(name = it.trim().ifEmpty { null }) } ?: settled
    }

    /**
     * Reads one account of a sender or leaves it out. The sender itself is on while any of its accounts is, so
     * turning on one account of a sender that was off turns on that one only. Accounts on the same SIM go on and
     * off together: leaving out one would mean opening the text to see which it is (Sacred Rule 2).
     */
    suspend fun setReading(context: Context, chain: String, line: Int, on: Boolean): Unit = turn.withLock {
        val db = SikaDatabase.get(context)
        db.withTransaction {
            val lines = db.lines().all().filter { it.chain == chain }
            val key = lines.first().senderKey
            val sender = db.senders().byKey(key) ?: FindAccounts.builtIn(Wallet.forSender(key)?.sender ?: key)
            val mine = lines.first { it.line == line }
            val now = lines.map {
                val changes = it.line == line || it.sharesSimWith(mine)
                it.copy(ticked = if (changes) on else it.ticked && sender.ticked)
            }
            db.lines().upsertAll(now)
            db.senders().upsertAll(listOf(sender.copy(ticked = now.split().any { it.ticked })))
        }
    }

    /** He put one payment on another account. The rest of the ledger is worked out again around it. */
    suspend fun move(context: Context, rowId: Long, line: Int) {
        turn.withLock {
            SikaDatabase.get(context).lines().setLine(rowId, line, LineBy.HIM)
            sort(context)
        }
        followUp(context)
    }

    private suspend fun answer(context: Context, chain: String, change: (LineEntity) -> LineEntity) {
        turn.withLock {
            val dao = SikaDatabase.get(context).lines()
            dao.upsertAll(dao.all().filter { it.chain == chain }.map(change))
            sort(context)
        }
        followUp(context)
    }

    /** Everything that depends on which account a row is on. */
    private suspend fun followUp(context: Context) {
        ReconcilePass.run(context)
        OwnMovePass.run(context)
        gh.mutalib.sika.widget.SikaWidget.refresh(context)
    }
}
