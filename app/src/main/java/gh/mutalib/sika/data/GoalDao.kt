package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import gh.mutalib.sika.parser.Direction
import kotlinx.coroutines.flow.Flow

// The queries on savings goals and what was put into them.

/**
 * Savings goals, typed by hand (PLAN G1). See [GoalEntity] for why these are their own tables:
 * nothing that adds up spending — the report, Home, limits, insights, reconciliation — reads
 * them, so a goal can never be counted as spending or move a balance.
 */
@Dao
interface GoalDao {

    @Query("SELECT * FROM goals ORDER BY createdAt, id")
    fun observeGoals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM goal_moves ORDER BY occurredAt DESC, id DESC")
    fun observeMoves(): Flow<List<GoalMoveEntity>>

    /** One-shot reads, for the backup. */
    @Query("SELECT * FROM goals ORDER BY createdAt, id")
    suspend fun goals(): List<GoalEntity>

    @Query("SELECT * FROM goal_moves ORDER BY occurredAt, id")
    suspend fun moves(): List<GoalMoveEntity>

    @Query("SELECT * FROM goals WHERE id = :id LIMIT 1")
    suspend fun goalById(id: Long): GoalEntity?

    @Query("SELECT * FROM goals WHERE uid = :uid LIMIT 1")
    suspend fun goalByUid(uid: String): GoalEntity?

    @Query("SELECT * FROM goal_moves WHERE goalId = :goalId ORDER BY occurredAt, id")
    suspend fun movesFor(goalId: Long): List<GoalMoveEntity>

    @Query("SELECT * FROM goal_moves WHERE id = :id LIMIT 1")
    suspend fun moveById(id: Long): GoalMoveEntity?

    /**
     * What is in a goal now: every amount put in, minus every amount taken out. Zero for a goal
     * with no movements. The same sum `Goals.saved` makes on the JVM.
     */
    @Query(
        "SELECT COALESCE(SUM(CASE WHEN direction = 'IN' THEN amount ELSE -amount END), 0) " +
            "FROM goal_moves WHERE goalId = :goalId",
    )
    suspend fun savedIn(goalId: Long): Long

    /** IGNORE on the unique uid: restoring the same backup twice adds the goal once. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGoal(goal: GoalEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMove(move: GoalMoveEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMoves(moves: List<GoalMoveEntity>): List<Long>

    /** An edit of the name, the target or the date. The uid never changes. */
    @Query(
        "UPDATE goals SET name = :name, target = :target, targetDay = :targetDay " +
            "WHERE id = :id AND :target > 0 AND length(trim(:name)) > 0",
    )
    suspend fun updateGoal(id: Long, name: String, target: Long, targetDay: Long?): Int

    @Query("UPDATE goals SET reachedAt = :at WHERE id = :id")
    suspend fun setReached(id: Long, at: Long?): Int

    @Query("UPDATE goals SET archivedAt = :at WHERE id = :id")
    suspend fun setArchived(id: Long, at: Long?): Int

    @Query("DELETE FROM goals WHERE id = :id")
    suspend fun deleteGoalRow(id: Long): Int

    @Query("DELETE FROM goal_moves WHERE goalId = :goalId")
    suspend fun deleteMovesFor(goalId: Long): Int

    @Query("DELETE FROM goal_moves WHERE id = :id")
    suspend fun deleteMoveRow(id: Long): Int

    /**
     * Adds one movement, or refuses it. Returns the new row id, or -1 when refused.
     *
     * ⚠ **Taking out more than is saved is refused here, in the database's own transaction**, not
     * only by the form: the sum and the insert see the same rows, so two taps can't both pass a
     * check made against a stale total. An amount of zero or less is refused too, and so is a
     * movement on a goal that does not exist or is archived (an archived goal is read-only).
     */
    @Transaction
    suspend fun addMove(move: GoalMoveEntity): Long {
        if (move.amount <= 0L) return -1L
        val goal = goalById(move.goalId) ?: return -1L
        if (goal.archivedAt != null) return -1L
        if (move.direction == Direction.OUT && move.amount > savedIn(move.goalId)) return -1L
        return insertMove(move)
    }

    /**
     * Deletes one movement typed by mistake, or refuses. ⚠ Refused when it would leave the goal
     * below zero — deleting an amount put in, after some of it was taken out — because a goal
     * holding less than nothing is not a state anything typed can mean.
     */
    @Transaction
    suspend fun deleteMove(id: Long): Boolean {
        val move = moveById(id) ?: return false
        val signed = if (move.direction == Direction.IN) move.amount else -move.amount
        if (savedIn(move.goalId) - signed < 0L) return false
        return deleteMoveRow(id) > 0
    }

    /** Deletes a goal AND its history, together or not at all. */
    @Transaction
    suspend fun deleteGoal(id: Long): Int {
        deleteMovesFor(id)
        return deleteGoalRow(id)
    }
}
