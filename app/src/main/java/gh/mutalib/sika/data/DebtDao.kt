package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// The queries on who owes whom.

/**
 * Who owes whom (PLAN D1). See [DebtEntity]: one line per thing that happened, linked to a MoMo
 * payment by MTN's txId or typed by hand.
 *
 * ⚠ **Every write goes through one of the `@Transaction` methods below**, which check the whole
 * book again inside the same database transaction before writing — the same reason
 * `GoalDao.addMove` does: two taps can't both pass a check made against a stale screen. The
 * rule they keep is [gh.mutalib.sika.ledger.Debts.balanced]: nobody is ever paid back more than
 * was lent or borrowed.
 */
@Dao
interface DebtDao {

    @Query("SELECT * FROM debts ORDER BY occurredAt DESC, id DESC")
    fun observeAll(): Flow<List<DebtEntity>>

    /** A one-shot read, for the backup, the checks below and the monthly notification. */
    @Query("SELECT * FROM debts ORDER BY occurredAt DESC, id DESC")
    suspend fun all(): List<DebtEntity>

    @Query("SELECT * FROM debts WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): DebtEntity?

    @Query("SELECT * FROM debts WHERE uid = :uid LIMIT 1")
    suspend fun byUid(uid: String): DebtEntity?

    /** IGNORE on the unique uid: restoring the same backup twice adds each line once. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(line: DebtEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(lines: List<DebtEntity>): List<Long>

    @Query("DELETE FROM debts WHERE id = :id")
    suspend fun deleteRow(id: Long): Int

    @Query("DELETE FROM debts WHERE txId = :txId")
    suspend fun deleteForTx(txId: String): Int

    /** The MoMo payment a line links to. Only a readable one can carry a loan. */
    @Query("SELECT * FROM transactions WHERE txId = :txId AND parsedOk = 1 LIMIT 1")
    suspend fun payment(txId: String): TransactionEntity?

    @Query("SELECT COUNT(*) FROM items WHERE transactionId = :transactionId")
    suspend fun itemsOn(transactionId: Long): Int

    /**
     * Replaces every line on one MoMo payment with [lines] (all of one kind), or refuses and
     * writes nothing. Empty [lines] un-marks the payment. Returns false when refused.
     *
     * Checked again here, inside the transaction, by the same [gh.mutalib.sika.ledger.Debts.linkProblem]
     * the form shows: the payment exists and is readable, the kind goes its way, it isn't split,
     * the parts fit inside its amount, and no repayment passes what is owed.
     */
    @Transaction
    suspend fun saveForPayment(txId: String, kind: DebtKind, lines: List<DebtEntity>): Boolean {
        val row = payment(txId) ?: return false
        if (lines.any { it.kind != kind || it.txId != txId }) return false
        val others = all().filter { it.txId != txId }
        val parts = lines.map { gh.mutalib.sika.ledger.Debts.Part(it.person, it.amount) }
        val problem = gh.mutalib.sika.ledger.Debts.linkProblem(row, kind, parts, others, itemsOn(row.id) > 0)
        if (problem != null) return false
        deleteForTx(txId)
        if (lines.isNotEmpty()) insertAll(lines)
        return true
    }

    /**
     * Adds one typed line (no MoMo payment), or refuses. Returns the new row id, or -1 when
     * refused or already there.
     */
    @Transaction
    suspend fun addTyped(line: DebtEntity): Long {
        if (line.txId != null || line.amount <= 0L) return -1L
        if (!gh.mutalib.sika.ledger.Debts.balanced(all() + line)) return -1L
        return insert(line)
    }

    /**
     * Restores one line from a backup, or refuses. Returns true when it was added.
     *
     * ⚠ The same checks as a save, because a file is never trusted to add up: a line linked to a
     * payment needs that payment on this phone, going the right way, unsplit, with room for it;
     * and no line may leave anyone paid back past what they owe. A line already here (same uid)
     * is left as it is.
     */
    @Transaction
    suspend fun restore(line: DebtEntity): Boolean {
        if (line.amount <= 0L || byUid(line.uid) != null) return false
        val all = all()
        line.txId?.let { txId ->
            val row = payment(txId) ?: return false
            if (line.kind.momoDirection != row.direction || itemsOn(row.id) > 0) return false
            val onRow = all.filter { it.txId == txId }
            if (onRow.any { it.kind != line.kind }) return false
            if (onRow.sumOf { it.amount } + line.amount > row.amount) return false
        }
        if (!gh.mutalib.sika.ledger.Debts.balanced(all + line)) return false
        return insert(line) != -1L
    }

    /**
     * Deletes one line, or refuses when it would leave someone paid back past what they owe
     * (deleting a loan that was partly paid back). True when deleted.
     */
    @Transaction
    suspend fun delete(id: Long): Boolean {
        val line = byId(id) ?: return false
        if (gh.mutalib.sika.ledger.Debts.deleteProblem(line, all()) != null) return false
        return deleteRow(id) > 0
    }
}
