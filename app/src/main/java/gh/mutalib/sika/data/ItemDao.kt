package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// The queries on the extra items of a split payment.

/**
 * The extra items of split payments (PLAN S1). See [ItemEntity] for the model: the payment is
 * the first item, and this table holds only the others.
 */
@Dao
interface ItemDao {

    @Query("SELECT * FROM items ORDER BY transactionId, position")
    fun observeAll(): Flow<List<ItemEntity>>

    /** A one-shot read, for the backup file and the monthly notification. */
    @Query("SELECT * FROM items ORDER BY transactionId, position")
    suspend fun all(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE transactionId = :transactionId ORDER BY position")
    suspend fun forTransaction(transactionId: Long): List<ItemEntity>

    @Insert
    suspend fun insertAll(items: List<ItemEntity>)

    @Query("DELETE FROM items WHERE transactionId = :transactionId")
    suspend fun deleteFor(transactionId: Long): Int

    @Query("SELECT amount FROM transactions WHERE id = :id AND parsedOk = 1 AND direction = 'OUT'")
    suspend fun splittableAmount(id: Long): Long?

    /** The first item: the payment's own category and name, set by hand. */
    @Query("UPDATE transactions SET label = :label, labelSource = 'MANUAL', note = :note WHERE id = :id")
    suspend fun setFirstItem(id: Long, label: String, note: String?)

    /**
     * Saves a whole split in ONE database transaction: the first item on the payment row, and
     * every extra item here. Passing no extras turns a split payment back into an ordinary one.
     *
     * ⚠ **One write, because the items must add up as a set.** Actual Budget saved each part of
     * a split separately and a user found the parts could end short of the payment (issue
     * #9567, 2026-11). Here the whole set is checked against the payment's amount, in the same
     * transaction that writes it, and refused if it does not fit — nothing is written at all.
     *
     * ⚠ **Never teaches a rule.** A rule says "this name is always one category", and a split
     * is, by definition, more than one.
     *
     * @return false, writing nothing, when the row cannot be split or the amounts do not fit.
     */
    @Transaction
    suspend fun saveSplit(transactionId: Long, label: String, note: String?, extras: List<ItemEntity>): Boolean {
        val amount = splittableAmount(transactionId) ?: return false
        if (label.isBlank() || extras.any { it.label.isBlank() }) return false
        // PLAN D1: a payment that carries a loan can't also be split (Debts.linkProblem says why).
        if (extras.isNotEmpty() && debtLinesOn(transactionId) > 0) return false
        if (!gh.mutalib.sika.ledger.Split.isValid(amount, extras.map { it.amount })) return false
        setFirstItem(transactionId, label, note)
        deleteFor(transactionId)
        if (extras.isNotEmpty()) {
            insertAll(
                extras.mapIndexed { i, e ->
                    e.copy(
                        id = 0,
                        transactionId = transactionId,
                        position = i + 1,
                        name = e.name?.trim()?.takeIf(String::isNotEmpty),
                        label = e.label.trim(),
                    )
                },
            )
        }
        return true
    }

    /**
     * Restores a backup's items onto a payment that has none (PLAN S1, backup format 6).
     *
     * ⚠ **Fill-only, like every other restore**: a payment already split on the phone is newer
     * than the file and wins. And the same fit check as [saveSplit] — a file is never trusted to
     * add up.
     */
    @Transaction
    suspend fun restoreItems(transactionId: Long, extras: List<ItemEntity>): Boolean {
        if (extras.isEmpty() || forTransaction(transactionId).isNotEmpty()) return false
        if (debtLinesOn(transactionId) > 0) return false
        val amount = splittableAmount(transactionId) ?: return false
        if (extras.any { it.label.isBlank() }) return false
        if (!gh.mutalib.sika.ledger.Split.isValid(amount, extras.map { it.amount })) return false
        insertAll(extras.mapIndexed { i, e -> e.copy(id = 0, transactionId = transactionId, position = i + 1) })
        return true
    }

    /**
     * Deletes a transaction AND its items. Every delete in the app goes through here, so a split
     * never leaves items pointing at a row that is gone.
     */
    @Transaction
    suspend fun deleteTransactionByTxId(txId: String): Int {
        val id = txIdToId(txId) ?: return 0
        deleteFor(id)
        return deleteTransaction(id)
    }

    @Transaction
    suspend fun deleteTransactionById(id: Long): Int {
        deleteFor(id)
        return deleteTransaction(id)
    }

    @Query("SELECT id FROM transactions WHERE txId = :txId LIMIT 1")
    suspend fun txIdToId(txId: String): Long?

    /** PLAN D1: how many debt lines sit on this payment. Read through MTN's txId, as they are linked. */
    @Query("SELECT COUNT(*) FROM debts WHERE txId = (SELECT txId FROM transactions WHERE id = :transactionId)")
    suspend fun debtLinesOn(transactionId: Long): Int

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteTransaction(id: Long): Int

    /** Spending categories used by items, for the Categories screen's counts and the delete guard. */
    @Query("SELECT label AS name, 'OUT' AS direction, COUNT(*) AS uses FROM items GROUP BY label")
    fun observeUsage(): Flow<List<CategoryUsage>>
}
