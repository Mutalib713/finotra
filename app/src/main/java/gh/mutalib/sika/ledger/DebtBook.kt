package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.TransactionEntity

// What the debt lines add up to: per person, per payment, per period.

/**
 * One person, as the screens show them.
 *
 * @param lines this person's lines, newest first.
 */
data class Person(
    val name: String,
    val key: String,
    /** What they owe him now. Never below zero. */
    val owedToMe: Long,
    /** What he owes them now. Never below zero. */
    val iOwe: Long,
    val lines: List<DebtEntity>,
) {
    val settled: Boolean get() = owedToMe == 0L && iOwe == 0L
    val lastAt: Long get() = lines.maxOfOrNull { it.occurredAt } ?: 0L
}

/**
 * The debt part of one MoMo row, by kind. At most two of these are non-zero: a payment OUT can
 * carry [lent] and [repaidByMe]; a payment IN [borrowed] and [repaidToMe].
 */
data class RowDebt(
    val lent: Long = 0L,
    val repaidByMe: Long = 0L,
    val borrowed: Long = 0L,
    val repaidToMe: Long = 0L,
) {
    /** All of it: what leaves the row's spending (OUT) or its money in (IN). */
    val total: Long get() = lent + repaidByMe + borrowed + repaidToMe

    companion object {
        val NONE = RowDebt()
    }
}

/**
 * Every debt line. What [summarise] and the screens take, the way they take a [CashBook].
 *
 * ⚠ **Only lines linked to a MoMo payment change a total**, and only by moving part of that
 * payment out of spending (or out of money in) into the "Lent and borrowed" figures. A typed line
 * is a record: cash lent, or a debt from before Sika, never moved a MoMo balance and is not a
 * figure MTN printed, so it changes nothing in the report.
 */
data class DebtBook(val lines: List<DebtEntity> = emptyList()) {

    private val byTx: Map<String, List<DebtEntity>> =
        lines.filter { it.txId != null }.groupBy { it.txId!! }

    /** The lines on one MoMo payment, as saved. */
    fun linesFor(txId: String): List<DebtEntity> = byTx[txId].orEmpty()

    /** What every total subtracts from [row]. See [Debts.partOf]. */
    fun partOf(row: TransactionEntity): RowDebt = Debts.partOf(row, byTx[row.txId].orEmpty())

    val people: List<Person> get() = Debts.people(lines)

    /** Everything everyone owes him now, and everything he owes. */
    val owedToMe: Long get() = people.sumOf { it.owedToMe }
    val iOwe: Long get() = people.sumOf { it.iOwe }

    companion object {
        val EMPTY = DebtBook()
    }
}

/**
 * The report's "Lent and borrowed" figures for one period: the parts of MoMo payments he marked.
 * None of it is in Total spent or in Received. Typed lines are not here: they moved no money MTN
 * reported.
 */
data class DebtTotals(
    /** Lent from MoMo payments out. */
    val lent: Long = 0L,
    /** Paid back by him, from MoMo payments out. */
    val repaidByMe: Long = 0L,
    /** Borrowed, from MoMo payments in. */
    val borrowed: Long = 0L,
    /** Paid back to him, from MoMo payments in. */
    val repaidToMe: Long = 0L,
) {
    /** Money that left MoMo for debts: what Total spent leaves out. */
    val moneyOut: Long get() = lent + repaidByMe

    /** Money that arrived on MoMo for debts: what Received leaves out. */
    val moneyIn: Long get() = borrowed + repaidToMe

    val isEmpty: Boolean get() = moneyOut == 0L && moneyIn == 0L

    operator fun plus(o: RowDebt) = DebtTotals(
        lent + o.lent, repaidByMe + o.repaidByMe, borrowed + o.borrowed, repaidToMe + o.repaidToMe,
    )
}
