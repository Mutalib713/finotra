package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction

/**
 * What a stored row COUNTS as, in one place (PLAN W2-4 and W2-5).
 *
 * In plain words: since more wallets are read, two kinds of row are listed but must not be added
 * up as spending or as money in:
 *
 *  1. **A bank debit whose balance didn't move** — his decision, 2026-12-19. GCB said
 *     "debited", but printed the same balance as the alert before, so by the bank's own figures
 *     nothing left. Listed greyed with [unmovedNote]; one tap ("Count it") counts it if it was
 *     real, and it stays reversible ([TransactionEntity.countAnyway]).
 *  2. **Money moved between his own wallets** — an MTN → Telecel top-up is not spending on the
 *     MTN side and not income on the Telecel side. Both rows say [MOVED_LABEL]. The out side's
 *     fee and tax are still real spending: the network charged him.
 *
 * ⚠ Every total reads these rules through [summarise] (and the two helpers below for the one
 * list that sums a day on its own), so Home, the report, limits, insights, the monthly summary,
 * the widget and the exports cannot disagree about them.
 */

/** "Moved between my wallets": the words on both rows of an own move, and the report's line. */
const val MOVED_LABEL = "Moved between my wallets"

/** A bank debit the balance chain says moved nothing, and he has not said to count it. */
val TransactionEntity.notCounted: Boolean
    get() = reconciled == Reconciled.UNMOVED && !countAnyway

/** One half of a "Moved between my wallets" pair. */
val TransactionEntity.isOwnMove: Boolean
    get() = moveWith != null

/**
 * What this row adds to money out, before debts (D1) are considered: nothing for a row that is
 * not counted, only the fee and tax for an own move, everything that left otherwise.
 */
fun TransactionEntity.countedOutflow(): Long = when {
    direction != Direction.OUT || notCounted -> 0L
    isOwnMove -> fee + (tax ?: 0L)
    else -> outflow()
}

/** What this row adds to money in: nothing for an own move, the amount otherwise. */
fun TransactionEntity.countedInflow(): Long = when {
    direction != Direction.IN || notCounted || isOwnMove -> 0L
    else -> inflow()
}

/** The line under a greyed row: "GCB said debited, but your balance didn't change". */
fun unmovedNote(row: TransactionEntity): String =
    "${Accounts.sentBy(row)} said debited, but your balance didn't change"
