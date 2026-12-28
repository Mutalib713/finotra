package gh.mutalib.sika.ui.goals

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.data.DemoMode
import gh.mutalib.sika.data.GoalEntity
import gh.mutalib.sika.data.GoalMoveEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.home.ACCRA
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

/**
 * What the goal screens show: every goal with its figures, and whether goals are offered at all.
 *
 * @param offered false in demo mode, where Home's goals card is hidden — the same rule as cash
 * (PLAN C1): his real goals next to made-up MoMo rows are neither one nor the other.
 */
data class GoalsState(
    val goals: List<GoalProgress> = emptyList(),
    val offered: Boolean = true,
    /** True until the first read. "No goals" and "not read yet" are different sentences. */
    val loading: Boolean = false,
) {
    val active: List<GoalProgress> get() = goals.filter { !it.archived }
    val archived: List<GoalProgress> get() = goals.filter { it.archived }
}

/**
 * Savings goals, typed by hand (PLAN G1): the writes. The arithmetic is in `ledger/Goals.kt`.
 *
 * ⚠ **Every write goes to `goals` / `goal_moves`, and nowhere else.** No MoMo row, no cash entry,
 * no starting cash and no budget record is touched by anything here: a goal records what he says
 * he set aside, it does not move money and it is not spending.
 */
class GoalsViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = SikaDatabase.get(app).goals()

    val state: StateFlow<GoalsState> = combine(dao.observeGoals(), dao.observeMoves(), DemoMode.rows) { goals, moves, demo ->
        GoalsState(Goals.book(goals, moves, today(ACCRA)), offered = demo == null)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsState(loading = true))

    private val _refused = MutableStateFlow<Toast?>(null)

    /** A write the database refused, in words, for the app's toast. Rare: the forms refuse first. */
    val refused: StateFlow<Toast?> = _refused
    fun clearRefused() { _refused.value = null }

    /** A new goal when [id] is null, else an edit of that one. The uid never changes. */
    fun saveGoal(id: Long?, name: String, target: Long, targetDay: Long?) {
        val clean = name.trim().take(NAME_LIMIT)
        if (clean.isEmpty() || target <= 0L) return
        viewModelScope.launch {
            if (id == null) {
                dao.insertGoal(
                    GoalEntity(
                        uid = UUID.randomUUID().toString(),
                        name = clean,
                        target = target,
                        targetDay = targetDay,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            } else {
                dao.updateGoal(id, clean, target, targetDay)
            }
        }
    }

    /** Put money in (`IN`) or take it out (`OUT`). The DAO refuses taking out more than is saved. */
    fun addMove(goalId: Long, direction: Direction, amount: Long, occurredAt: Long, note: String?) {
        if (amount <= 0L) return
        viewModelScope.launch {
            val id = dao.addMove(
                GoalMoveEntity(
                    uid = UUID.randomUUID().toString(),
                    goalId = goalId,
                    occurredAt = occurredAt,
                    direction = direction,
                    amount = amount,
                    note = note?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = System.currentTimeMillis(),
                ),
            )
            if (id == -1L) _refused.value = Toast("Not saved: that's more than is in this goal.", bad = true)
        }
    }

    /** Deletes one amount typed by mistake; refused when it would leave the goal below zero. */
    fun deleteMove(id: Long) {
        viewModelScope.launch {
            if (!dao.deleteMove(id)) {
                _refused.value = Toast("Not deleted: some of that money was already taken out.", bad = true)
            }
        }
    }

    fun setReached(id: Long, reached: Boolean) {
        viewModelScope.launch { dao.setReached(id, if (reached) System.currentTimeMillis() else null) }
    }

    fun setArchived(id: Long, archived: Boolean) {
        viewModelScope.launch { dao.setArchived(id, if (archived) System.currentTimeMillis() else null) }
    }

    /** Deletes a goal and its whole history. The screen asks first. */
    fun deleteGoal(id: Long) {
        viewModelScope.launch { dao.deleteGoal(id) }
    }
}
