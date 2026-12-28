package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// The queries on what the user set up: semesters, the senders Sika reads, and wordings taught to it.

/**
 * The semesters Mutalib has named.
 *
 * ⚠ **Ordered by start date, never by id.** Terms are added in whatever order he remembers
 * them, and stepping ‹ › through the report has to walk them chronologically. Sorting by
 * insertion order would send "previous semester" to whichever one he happened to type second.
 */
@Dao
interface TermDao {

    @Query("SELECT * FROM terms ORDER BY startDay")
    suspend fun all(): List<TermEntity>

    @Query("SELECT * FROM terms ORDER BY startDay")
    fun observe(): Flow<List<TermEntity>>

    @Query("SELECT COUNT(*) FROM terms")
    suspend fun count(): Int

    @Insert
    suspend fun insert(term: TermEntity): Long

    @Update
    suspend fun update(term: TermEntity)

    /**
     * ⚠ Deleting a term does not touch a single transaction. A semester is a lens on the
     * ledger, not a container for it — the rows keep their dates and simply stop being
     * grouped under that name.
     */
    @Query("DELETE FROM terms WHERE id = :id")
    suspend fun delete(id: Long)
}

/** PLAN W2-7: the senders "Find my accounts" found, and what he chose for each. Names and counts only. */
@Dao
interface SenderDao {

    @Query("SELECT * FROM senders ORDER BY ticked DESC, possible DESC, address")
    suspend fun all(): List<SenderEntity>

    @Query("SELECT * FROM senders ORDER BY ticked DESC, possible DESC, address")
    fun observe(): Flow<List<SenderEntity>>

    @Upsert
    suspend fun upsertAll(senders: List<SenderEntity>)

    @Query("SELECT * FROM senders WHERE `key` = :key LIMIT 1")
    suspend fun byKey(key: String): SenderEntity?

    /** Restore from a backup: adds a sender this phone has never seen, never overwrites a choice. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNew(senders: List<SenderEntity>): List<Long>

    /** His name for a sender setup already added on this phone. A name typed here stays. */
    @Query("UPDATE senders SET displayName = :name WHERE `key` = :key AND displayName IS NULL")
    suspend fun restoreName(key: String, name: String)
}

/** PLAN W2-8: learned wordings, from "Fix this reading". */
@Dao
interface TemplateDao {

    @Query("SELECT * FROM templates ORDER BY senderKey, createdAt")
    suspend fun all(): List<TemplateEntity>

    @Query("SELECT * FROM templates ORDER BY senderKey, createdAt")
    fun observe(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM templates WHERE enabled = 1 ORDER BY createdAt DESC")
    suspend fun enabled(): List<TemplateEntity>

    @Query("SELECT * FROM templates WHERE senderKey = :senderKey ORDER BY createdAt DESC")
    suspend fun forSender(senderKey: String): List<TemplateEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(template: TemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(templates: List<TemplateEntity>): List<Long>

    @Query("UPDATE templates SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean): Int

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun delete(id: Long): Int
}
