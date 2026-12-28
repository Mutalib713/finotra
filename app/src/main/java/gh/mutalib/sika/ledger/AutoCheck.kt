package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.ReadCheck
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape

/**
 * **Is an automatic reading right? The sender's own balances decide (PLAN W2-8, Sacred Rule 7).**
 *
 * In plain words: a bank or wallet that prints the balance after every payment has, without
 * meaning to, given Sika a way to check its own guesses. If the last balance, plus or minus the
 * amount Sika read, minus the fee and tax, gives exactly the balance this text prints, the amount
 * and the direction must be right. If not, the reading stays a guess: counted, flagged, editable.
 *
 * Three things it does, on one sender's chain at a time ([Reconciler.chainOf]), oldest first:
 *  1. **Turns a guessed direction round when only the other way adds up.** The reader decided
 *     "money out" but previous + amount = this balance exactly? Then it was money in. The row is
 *     flipped and [TransactionEntity.directionFlipped] records it. A learned wording
 *     ([Shape.AUTO_TEMPLATE]) is never flipped: its direction is his.
 *  2. **Marks each automatic row** [ReadCheck.AMOUNT_AND_DIRECTION] when [Reconciler] finds it
 *     OK, and [ReadCheck.GUESSED] otherwise — including the first text of a sender (nothing to
 *     check it against) and every text that prints no balance.
 *  3. Changes nothing on a row a hand-written reader read.
 *
 * ⚠ **What it cannot prove, said plainly:** the name. A balance that adds up says nothing about
 * who the money went to — so there is no "confirmed" for the whole row (PLAN W2, point 4).
 * ⚠ And a sender that never prints a balance can never be confirmed at all: every one of its
 * rows stays GUESSED until he checks them.
 *
 * Pure Kotlin over a list, like [Reconciler], so it is tested on the JVM.
 */
object AutoCheck {

    /** What one automatic row should now say. Only rows that need a write are returned by [check]. */
    data class Change(
        val id: Long,
        val direction: Direction,
        val directionFlipped: Boolean,
        val readCheck: ReadCheck,
    )

    /** The changes to write, and the rows as they will be once written (for the verdict pass). */
    data class Result(val changes: List<Change>, val rows: List<TransactionEntity>)

    fun check(rows: List<TransactionEntity>): Result {
        val decided = HashMap<Long, TransactionEntity>()
        rows.filter { it.parsedOk && it.shape.isAuto }
            .groupBy { Reconciler.chainOf(it) }
            .values
            .forEach { chain -> decideDirections(chain).forEach { decided[it.id] = it } }

        val after = rows.map { decided[it.id] ?: it }
        val verdicts = Reconciler.reconcile(after.filter { it.shape.isAuto }).associateBy { it.id }

        val before = rows.associateBy { it.id }
        val changes = mutableListOf<Change>()
        val final = after.map { row ->
            if (!row.shape.isAuto || !row.parsedOk) return@map row
            val check = if (verdicts[row.id]?.state == Reconciled.OK) ReadCheck.AMOUNT_AND_DIRECTION else ReadCheck.GUESSED
            val original = before.getValue(row.id)
            if (original.direction != row.direction || original.directionFlipped != row.directionFlipped ||
                original.readCheck != check
            ) {
                changes += Change(row.id, row.direction, row.directionFlipped, check)
            }
            row.copy(readCheck = check)
        }
        return Result(changes, final)
    }

    /** One sender's chain, oldest first: each row's direction, turned round only where it must be. */
    private fun decideDirections(chain: List<TransactionEntity>): List<TransactionEntity> {
        var running: Long? = null
        return chain.sortedWith(compareBy({ it.occurredAt }, { it.id })).map { row ->
            // Always start from the READER's guess, not from an earlier pass's flip: a later
            // text (or a corrected one) may change what fits.
            val guess = if (row.directionFlipped) row.direction.opposite() else row.direction
            val actual = row.balanceAfter
            val prev = running
            val decided = when {
                prev == null || actual == null -> row.copy(direction = guess, directionFlipped = false)
                after(prev, row, guess) == actual -> row.copy(direction = guess, directionFlipped = false)
                row.shape == Shape.AUTO_READ && row.amount > 0L && after(prev, row, guess.opposite()) == actual ->
                    row.copy(direction = guess.opposite(), directionFlipped = true)
                else -> row.copy(direction = guess, directionFlipped = false)
            }
            running = actual ?: prev?.let { after(it, decided, decided.direction) }
            decided
        }
    }

    private fun after(previous: Long, row: TransactionEntity, direction: Direction): Long =
        previous + Reconciler.moved(row, direction)
}
