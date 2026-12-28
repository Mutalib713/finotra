package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.GoalEntity
import gh.mutalib.sika.data.GoalMoveEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Savings goals, typed by hand — the arithmetic (PLAN G1, 2026-12-08).
 *
 * Pure, like [summarise] and [CashBook]: every rule here is checked on the JVM in `GoalsTest`.
 *
 * His words, 2026-12-07: *"naa savings goals u have to type them"*. A goal is a target he names
 * and the amounts he says he put aside for it. Sika never works one out from money he didn't
 * spend.
 *
 * ⚠ **What a goal is NOT.** It is not money moving. Putting GHS 50 into a goal leaves the MoMo
 * balance and cash left exactly as they were, and it is not spending: no total, category, limit,
 * insight or balance check reads a goal. That is held by construction — goals live in their own
 * tables and nothing here is called by [summarise] — and `GoalsTest` scans those files to keep it
 * so.
 */
object Goals {

    /** Every amount put in minus every amount taken out. */
    fun saved(moves: List<GoalMoveEntity>): Long = moves.sumOf { it.signed() }

    /** One goal's figures for the screens, as of [today] (an Accra day). */
    fun progress(goal: GoalEntity, moves: List<GoalMoveEntity>, today: LocalDate): GoalProgress {
        val own = moves.filter { it.goalId == goal.id }
        val saved = saved(own)
        return GoalProgress(
            goal = goal,
            saved = saved,
            moves = own.sortedWith(compareByDescending<GoalMoveEntity> { it.occurredAt }.thenByDescending { it.id }),
            pace = pace(goal, saved, today),
        )
    }

    /** Every goal, in the order they were made, as of [today]. */
    fun book(goals: List<GoalEntity>, moves: List<GoalMoveEntity>, today: LocalDate): List<GoalProgress> {
        val byGoal = moves.groupBy { it.goalId }
        return goals.map { progress(it, byGoal[it.id].orEmpty(), today) }
    }

    /**
     * What is still needed, and by when.
     *
     * ⚠ **Rounded UP to the pesewa**, so putting in exactly the amount shown, every week, gets
     * there — rounding down would leave him a few pesewas short on the day.
     *
     * ⚠ **A month here is 30 days**, and the sentence says "about". The per-week figure and the
     * per-month one then come from the same count of days, so they agree with each other; a
     * calendar-month count would make GHS 83.34 a week and GHS 500.00 a month both "right".
     */
    fun pace(goal: GoalEntity, saved: Long, today: LocalDate): Pace {
        val left = (goal.target - saved).coerceAtLeast(0L)
        if (left == 0L) return Pace.Saved
        val day = goal.targetDay?.let(LocalDate::ofEpochDay) ?: return Pace.NoDate
        val days = ChronoUnit.DAYS.between(today, day)
        return when {
            days < 0 -> Pace.Passed(day, left)
            days == 0L -> Pace.Today(day, left)
            days <= WEEK -> Pace.Soon(day, days, left)
            else -> Pace.Ahead(
                date = day,
                days = days,
                left = left,
                perWeek = ceilDiv(left * WEEK, days),
                perMonth = if (days > MONTH) ceilDiv(left * MONTH, days) else null,
            )
        }
    }

    /**
     * The pace in words, for the goal's card; null when no date is set.
     *
     * ⚠ **A date that has passed is said, never hidden or quietly moved.** "Has passed, with
     * GHS X still to go" — not a per-week figure worked out from a negative number of days.
     */
    fun paceLine(pace: Pace, today: LocalDate): String? = when (pace) {
        Pace.NoDate -> null
        Pace.Saved -> "The whole target is saved."
        is Pace.Passed -> "The date you set, ${dateText(pace.date, today)}, has passed, with " +
            "${pace.left.asCedis()} still to go. Change the date or keep going."
        is Pace.Today -> "Today is the date you set, with ${pace.left.asCedis()} still to go."
        is Pace.Soon -> "${pace.days} ${if (pace.days == 1L) "day" else "days"} left " +
            "(to ${dateText(pace.date, today)}), with ${pace.left.asCedis()} still to go."
        is Pace.Ahead -> "${pace.days} days left (to ${dateText(pace.date, today)}). To get there, " +
            "put in ${pace.perWeek.asCedis()} a week" +
            (pace.perMonth?.let { ", or about ${it.asCedis()} a month" } ?: "") + "."
    }

    /** "3 Mar" this year, "3 Mar 2027" in any other. */
    fun dateText(date: LocalDate, today: LocalDate): String =
        (if (date.year == today.year) SHORT else LONG).format(date)

    /**
     * Why a new or changed goal can't be saved yet, in words for the Save button; null when it
     * can. Only a name and a target are needed; the date is optional.
     */
    fun goalProblem(name: String, targetTyped: String): String? = when {
        name.isBlank() -> "Give it a name"
        targetTyped.isBlank() -> "Type a target"
        CashEntries.amountOf(targetTyped) == null -> "That isn't an amount Finotra can read"
        else -> null
    }

    /**
     * Why an amount can't be put in or taken out yet; null when it can.
     *
     * ⚠ **Taking out more than is saved is refused, not trimmed.** Quietly taking out only what
     * is there would be Sika deciding how much he took. The database refuses it too
     * (`GoalDao.addMove`), so a stale screen can't get past.
     *
     * ⚠ A day after today is refused, as for cash: it hasn't happened.
     */
    fun moveProblem(amountTyped: String, takeOut: Boolean, saved: Long, occurredAt: Long, nowMillis: Long): String? {
        val amount = CashEntries.amountOf(amountTyped)
        return when {
            amountTyped.isBlank() -> "Type an amount"
            amount == null -> "That isn't an amount Finotra can read"
            takeOut && saved <= 0L -> "There's nothing in this goal to take out"
            takeOut && amount > saved -> "Only ${saved.asCedis()} is in this goal"
            occurredAt > nowMillis -> "That day hasn't come yet"
            else -> null
        }
    }

    /** True when [amount] can come out of a goal holding [saved]. */
    fun canTakeOut(amount: Long, saved: Long): Boolean = amount in 1..saved

    private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1) / b

    private const val WEEK = 7L
    private const val MONTH = 30L
    private val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
    private val LONG: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
}

/** Put in is plus, taken out is minus. */
fun GoalMoveEntity.signed(): Long = if (direction == Direction.IN) amount else -amount

/** How far a goal is from its target, and by when. See [Goals.pace]. */
sealed interface Pace {
    /** No date was set: only "saved of target" and "to go" apply. */
    data object NoDate : Pace

    /** Saved is at or past the target, whatever the date. */
    data object Saved : Pace

    /** The date is behind us and money is still to go. */
    data class Passed(val date: LocalDate, val left: Long) : Pace

    /** The date is today and money is still to go. */
    data class Today(val date: LocalDate, val left: Long) : Pace

    /** A week or less away: the whole of [left] in [days] days. A per-week figure would exceed it. */
    data class Soon(val date: LocalDate, val days: Long, val left: Long) : Pace

    /** More than a week away. [perMonth] only when more than 30 days away. */
    data class Ahead(val date: LocalDate, val days: Long, val left: Long, val perWeek: Long, val perMonth: Long?) : Pace
}

/**
 * One goal as the screens show it.
 *
 * @param moves this goal's movements, newest first.
 */
data class GoalProgress(
    val goal: GoalEntity,
    val saved: Long,
    val moves: List<GoalMoveEntity>,
    val pace: Pace,
) {
    /** What is still to go. Zero once saved reaches the target. */
    val left: Long get() = (goal.target - saved).coerceAtLeast(0L)

    /** How far past the target saved has gone. Zero until it does. */
    val over: Long get() = (saved - goal.target).coerceAtLeast(0L)

    /**
     * Percent saved, ROUNDED DOWN (as for limits, PLAN B1): "100%" is never shown for 99.9%.
     * Can pass 100 when more than the target is saved.
     */
    val percent: Int get() = if (saved <= 0L) 0 else ((saved * 100) / goal.target).toInt()

    /** How full the bar is, 0 to 1. */
    val fraction: Float get() = if (saved <= 0L) 0f else (saved.toFloat() / goal.target).coerceAtMost(1f)

    /** Saved has reached the target. Not the same as [reached], which is his mark. */
    val full: Boolean get() = saved >= goal.target

    /** He marked it reached. Sika never sets this on its own. */
    val reached: Boolean get() = goal.reachedAt != null

    val archived: Boolean get() = goal.archivedAt != null
}
