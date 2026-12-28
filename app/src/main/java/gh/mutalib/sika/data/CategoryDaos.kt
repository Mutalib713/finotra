package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import gh.mutalib.sika.parser.Direction
import kotlinx.coroutines.flow.Flow

// The queries on categories, learned rules, and which limits were already announced.

@Dao
interface RuleDao {
    /** Upsert: setting a label for a counterparty again just updates the existing rule. */
    @Upsert
    suspend fun put(rule: RuleEntity)

    @Query("SELECT * FROM rules WHERE counterparty = :counterparty AND direction = :direction LIMIT 1")
    suspend fun forCounterparty(counterparty: String, direction: Direction): RuleEntity?

    @Query("SELECT * FROM rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RuleEntity>>

    /** A one-shot read, for writing the backup file. */
    @Query("SELECT * FROM rules ORDER BY createdAt DESC")
    suspend fun all(): List<RuleEntity>

    @Query("DELETE FROM rules WHERE counterparty = :counterparty AND direction = :direction")
    suspend fun delete(counterparty: String, direction: Direction)

    @Query("SELECT COUNT(*) FROM rules")
    suspend fun count(): Int
}

@Dao
interface CategoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(categories: List<CategoryEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(category: CategoryEntity): Long

    /** Everything, hidden included. What the Categories screen shows. */
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    /**
     * Only the ones still in use.
     *
     * ⚠ **This is what the picker and the cash-out notification read**, and the difference
     * from [observeAll] is the whole point of putting a category away. Wire a chooser to
     * [observeAll] by mistake and hiding does nothing at all.
     */
    // ⚠ Spending only (PLAN I1). The notification, the keyword guess and the onboarding list
    // all read these, and none of them may ever offer "Allowance" for a payment.
    @Query("SELECT * FROM categories WHERE isHidden = 0 AND forMoneyIn = 0 ORDER BY sortOrder ASC")
    fun observeVisible(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE isHidden = 0 AND forMoneyIn = 0 ORDER BY sortOrder ASC")
    suspend fun visible(): List<CategoryEntity>

    /** The money-in labels still offered (PLAN I1). Read only while the switch is on. */
    @Query("SELECT * FROM categories WHERE isHidden = 0 AND forMoneyIn = 1 ORDER BY sortOrder ASC")
    fun observeVisibleMoneyIn(): Flow<List<CategoryEntity>>

    /** Spending only — what onboarding's "which of these do you spend on?" lists. */
    @Query("SELECT * FROM categories WHERE forMoneyIn = 0 ORDER BY sortOrder ASC")
    fun observeSpending(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    suspend fun all(): List<CategoryEntity>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    /**
     * Puts a category away, or brings it back.
     *
     * ⚠ `isProtected = 0` guards it: `Other` must always be offerable, because it is where
     * anything that fits nothing else goes. Hide it and a transaction can end up with no
     * honest answer available at all.
     */
    @Query("UPDATE categories SET isHidden = :hidden WHERE id = :id AND isProtected = 0")
    suspend fun setHidden(id: Long, hidden: Boolean): Int

    /** How many transactions carry this label. Zero is what makes a delete safe. */
    // ⚠ Counted on the rows going the list's own way (PLAN I1): money in labelled "Other"
    // says nothing about whether the spending "Other" is in use.
    @Query("SELECT COUNT(*) FROM transactions WHERE label = :name COLLATE NOCASE AND direction = :direction")
    suspend fun usageOf(name: String, direction: Direction): Int

    /**
     * Everything else that points at a category by name: learned rules and filed gaps.
     *
     * ⚠ Review C7: deleting checked transaction labels only, so a rule could keep filing new
     * money under a name that no longer existed, and a filed gap could count toward one.
     */
    @Query(
        "SELECT (SELECT COUNT(*) FROM rules WHERE label = :name COLLATE NOCASE " +
            "AND direction = :direction) + " +
            "(SELECT COUNT(*) FROM transactions WHERE gapCategory = :name COLLATE NOCASE " +
            "AND :direction = 'OUT') + " +
            // ⚠ PLAN S1: an item of a split payment is always spending too. Without this a
            // category used only by a split's second item counted as unused and could be
            // deleted out from under it.
            "(SELECT COUNT(*) FROM items WHERE label = :name COLLATE NOCASE AND :direction = 'OUT') + " +
            // ⚠ PLAN C1: typed cash uses categories too, from the same lists. Without this a
            // category used only by cash counted as unused and could be deleted under it.
            "(SELECT COUNT(*) FROM cash_entries WHERE label = :name COLLATE NOCASE AND direction = :direction)",
    )
    // A filed gap is always spending, so it only ever holds a spending category in use.
    suspend fun otherUsesOf(name: String, direction: Direction): Int

    /** Usage for every category name at once, so the screen reads the table once, not nine times. */
    @Query(
        "SELECT label AS name, direction, COUNT(*) AS uses FROM transactions " +
            "WHERE label IS NOT NULL GROUP BY label, direction",
    )
    fun observeUsage(): Flow<List<CategoryUsage>>

    /** `Other` is protected — no screen may ever offer to delete it. */
    @Query("DELETE FROM categories WHERE id = :id AND isProtected = 0")
    suspend fun delete(id: Long): Int

    /**
     * Deletes a category **only while nothing points at it**.
     *
     * ⚠ **The one rule, with no special case for the nine starters.** A category holding
     * transactions cannot be deleted at all — it can only be put away, which keeps every row
     * exactly as it is. A category that never labelled anything can go, because there is
     * nothing left to lose.
     *
     * `@Transaction` matters: the count and the delete have to see the same database, or a
     * label written between the two would be orphaned by a delete that read a stale zero.
     *
     * @return true if it was removed.
     */
    @Transaction
    suspend fun deleteIfUnused(id: Long, name: String, forMoneyIn: Boolean = false): Boolean {
        val direction = if (forMoneyIn) Direction.IN else Direction.OUT
        if (usageOf(name, direction) > 0 || otherUsesOf(name, direction) > 0) return false
        return delete(id) > 0
    }


    /**
     * Sets, changes or removes (null) a spending category's monthly limit (PLAN B1).
     *
     * ⚠ `forMoneyIn = 0` is a guard: money in is not spending, so a money-in label can never
     * hold a limit, whatever a screen asks for. A limit of zero or less is stored as no limit.
     */
    @Query(
        "UPDATE categories SET monthlyLimit = CASE WHEN :limit > 0 THEN :limit ELSE NULL END " +
            "WHERE id = :id AND forMoneyIn = 0",
    )
    suspend fun setLimit(id: Long, limit: Long?): Int

    /**
     * Restores a limit from a backup, **only onto a category that has none** — the same
     * fill-only promise as every other restore. A limit set on the phone since the export is
     * the newer decision and wins.
     */
    @Query(
        "UPDATE categories SET monthlyLimit = :limit " +
            "WHERE forMoneyIn = 0 AND name = :name COLLATE NOCASE AND monthlyLimit IS NULL AND :limit > 0",
    )
    suspend fun restoreLimit(name: String, limit: Long): Int
}

/**
 * The record of budget alerts already handled (PLAN B1). See [BudgetAlertEntity]: the IGNORE
 * insert on a three-column key is what makes "never twice" hold.
 */
@Dao
interface BudgetAlertDao {

    /** Returns -1 when this crossing was already recorded — the signal to post nothing. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun record(alert: BudgetAlertEntity): Long

    @Query("SELECT * FROM budget_alerts WHERE month = :month")
    suspend fun forMonth(month: String): List<BudgetAlertEntity>

    /**
     * Forgets one category's crossings for one month. Called when its limit is set, changed or
     * removed, because a record belongs to the limit it was measured against: after raising
     * Food from 100 to 200, reaching 160 is a new 80%, not a repeat of the old one.
     */
    @Query("DELETE FROM budget_alerts WHERE month = :month AND category = :category COLLATE NOCASE")
    suspend fun forget(month: String, category: String): Int
}

/** One row of [CategoryDao.observeUsage]: a label and how many transactions carry it. */
data class CategoryUsage(val name: String, val direction: Direction, val uses: Int)
