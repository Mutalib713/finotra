package gh.mutalib.sika.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import gh.mutalib.sika.parser.Direction

// The tables for savings goals.

/**
 * One savings goal, typed by Mutalib (PLAN G1, schema 11).
 *
 * His words, 2026-12-07: *"naa savings goals u have to type them"*. So what he sets aside is
 * what he types, never worked out from money he did not spend.
 *
 * ⚠ **A goal records an intention, not money moving.** Putting GHS 50 into a goal does NOT take
 * it out of the MoMo balance or out of cash left, and it is not spending: nothing that builds a
 * total, a category, a limit, an insight or the balance check reads this table or
 * [GoalMoveEntity]. `GoalsTest` scans those files for any mention of goals.
 *
 * ⚠ **[uid] is the backup's dedupe key**, as for cash: made once, never changed, so restoring the
 * same file twice adds nothing the second time. The local [id] means nothing on another phone.
 *
 * Money is pesewas. [target] is always more than zero.
 */
@Entity(
    tableName = "goals",
    indices = [Index(value = ["uid"], unique = true)],
)
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Random, made when the goal is created. What a backup matches on. */
    val uid: String,
    /** "Laptop", "Fees for next semester". */
    val name: String,
    /** Pesewas, more than zero. */
    val target: Long,
    /** The day he wants it by, as an epoch day in Accra (like a semester's dates). Optional. */
    val targetDay: Long? = null,
    val createdAt: Long,
    /** Set when he marks it reached; null while it is not. His call, never Sika's. */
    val reachedAt: Long? = null,
    /** Set when he archives it; an archived goal leaves Home and the main list. */
    val archivedAt: Long? = null,
)

/**
 * One amount put into a goal or taken out of it (PLAN G1, schema 11). Every movement is kept, so
 * the goal's history is a list he can read, not just a running total.
 *
 * [direction] `IN` = put in, `OUT` = taken out. [amount] is always more than zero. A goal's
 * saved amount is every `IN` minus every `OUT`, and taking out more than is saved is refused.
 *
 * ⚠ [goalId] is this phone's own number for the goal; a backup carries the goal's `uid` instead,
 * the way an item carries MTN's txId rather than a row id. No SQL foreign key: deleting a goal
 * goes through [GoalDao.deleteGoal], which removes its movements with it.
 */
@Entity(
    tableName = "goal_moves",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["goalId"]),
    ],
)
data class GoalMoveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Random, made when typed. What a backup matches on. */
    val uid: String,
    val goalId: Long,
    /** When he set it aside (or took it out), as he typed it. */
    val occurredAt: Long,
    val direction: Direction,
    /** Pesewas, always more than zero. */
    val amount: Long,
    /** Optional: "from allowance", "took some for transport". */
    val note: String? = null,
    val createdAt: Long,
)
