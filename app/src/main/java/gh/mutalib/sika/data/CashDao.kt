package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import gh.mutalib.sika.parser.Direction
import kotlinx.coroutines.flow.Flow

// The queries on cash typed by hand.

/**
 * Physical cash, typed by hand (PLAN C1). See [CashEntryEntity] for why this is its own table:
 * nothing MoMo-only — reconciliation, gaps, fees, the balance line, the review queue, the sweep —
 * reads it, so none of them can ever see a cash row.
 */
@Dao
interface CashDao {

    @Query("SELECT * FROM cash_entries ORDER BY occurredAt DESC, id DESC")
    fun observeAll(): Flow<List<CashEntryEntity>>

    /** A one-shot read, for the backup, the budget check and the monthly notification. */
    @Query("SELECT * FROM cash_entries ORDER BY occurredAt DESC, id DESC")
    suspend fun all(): List<CashEntryEntity>

    @Query("SELECT * FROM cash_entries WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): CashEntryEntity?

    /**
     * IGNORE on the unique [CashEntryEntity.uid]: what makes restoring the same backup twice add
     * nothing the second time. Returns -1 when the entry was already there.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: CashEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entries: List<CashEntryEntity>): List<Long>

    /** An edit. Keyed on the local id; the uid never changes, so a backup still matches it. */
    @Query(
        "UPDATE cash_entries SET occurredAt = :occurredAt, direction = :direction, amount = :amount, " +
            "label = :label, note = :note WHERE id = :id AND :amount > 0",
    )
    suspend fun update(id: Long, occurredAt: Long, direction: Direction, amount: Long, label: String?, note: String?): Int

    /**
     * ⚠ The only delete of money in the app that the shipping UI offers, and it is allowed here
     * and nowhere else because these rows are his: he typed them. A MoMo row is MTN's record and
     * is never deleted from a screen.
     */
    @Query("DELETE FROM cash_entries WHERE id = :id")
    suspend fun delete(id: Long): Int

    @Query("SELECT * FROM cash_start WHERE id = 1 LIMIT 1")
    fun observeStart(): Flow<CashStartEntity?>

    @Query("SELECT * FROM cash_start WHERE id = 1 LIMIT 1")
    suspend fun start(): CashStartEntity?

    @Upsert
    suspend fun setStart(start: CashStartEntity)

    @Query("DELETE FROM cash_start")
    suspend fun clearStart(): Int

    /** A backup's starting cash, only when this phone has none: fill-only, like every restore. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun restoreStart(start: CashStartEntity): Long

    /** Categories and money-in labels used by typed cash, for the Categories screen's counts. */
    @Query(
        "SELECT label AS name, direction, COUNT(*) AS uses FROM cash_entries " +
            "WHERE label IS NOT NULL GROUP BY label, direction",
    )
    fun observeUsage(): Flow<List<CategoryUsage>>
}
