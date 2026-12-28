package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import java.time.LocalDate
import java.time.ZoneId

/**
 * The rows one period's report is built from, and the rules for what each of them adds to it.
 *
 * Every figure in [summarise] goes through here, so no two of them can count the same row differently.
 */
internal class PeriodRows(
    all: List<TransactionEntity>,
    val period: Period,
    val zone: ZoneId,
    val today: LocalDate,
    val items: Map<Long, List<ItemEntity>>,
    val cash: CashBook,
    val debts: DebtBook,
) {
    /** ⚠ A text that couldn't be read is a placeholder with every money field zero: looked at, never counted. */
    val real = all.filter { it.parsedOk }

    /** Every readable row in the period, greyed ones too: the list at the bottom of the report. */
    val listed = real.filter { period.contains(dateOf(it, zone)) }

    /**
     * What is compared with. ⚠ Like for like (review M5): a period still running is compared with the
     * same number of days of the previous one, not all of it. The chart compares bucket with bucket,
     * which is already like for like, so its pale bars read the whole of [wholeBefore].
     */
    val before = period.comparison(today)
    val wholeBefore = period.previous()

    // A bank debit whose balance didn't move is listed (greyed) but never summed, unless he tapped "Count it".
    private val counted = real.filter { !it.notCounted }

    val now = stretch(period)
    val previous = stretch(before)
    val previousWhole = stretch(wholeBefore)

    private fun stretch(of: Period) = Stretch(
        counted.filter { of.contains(dateOf(it, zone)) },
        cash.entries.filter { of.contains(it.dateIn(zone)) },
    )

    /**
     * What of a row is not his spending or income: the whole amount of a move between his own wallets,
     * or the part he marked as a loan or a repayment. Fees and tax stay his: the network charged him.
     */
    private fun excluded(row: TransactionEntity): Long = if (row.isOwnMove) row.amount else debts.partOf(row).total
    fun spending(row: TransactionEntity): Long = row.outflow() - excluded(row)
    fun income(row: TransactionEntity): Long = row.inflow() - excluded(row)

    /** The loan parts, on a line of their own. An own move's money is never also a loan. */
    fun debtTotals(rows: List<TransactionEntity>): DebtTotals =
        rows.filterNot { it.isOwnMove }.fold(DebtTotals()) { sum, row -> sum + debts.partOf(row) }

    /**
     * What counts in one stretch of time.
     *
     * ⚠ [cash] is its own list, never merged into [rows]: everything that is only true of a wallet (fees,
     * tax, payees, the balance line, gaps, the closing balance) reads [rows], so it can never see cash.
     */
    inner class Stretch(val rows: List<TransactionEntity>, val cash: List<CashEntryEntity>) {
        val isEmpty: Boolean get() = rows.isEmpty() && cash.isEmpty()

        fun cashSpent(): Long = cash.filter { it.direction == Direction.OUT }.sumOf { it.amount }
        fun cashReceived(): Long = cash.filter { it.direction == Direction.IN }.sumOf { it.amount }

        /**
         * ⚠ Includes remembered gaps, the only figures here that no message proves: money the balance says
         * left, filed under a category from memory. They count, marked, never silently (Mutalib,
         * 2026-09-03). One belongs to the row that CAUGHT it, so near a period boundary it can land on the
         * wrong side; pinning it to a date nobody knows would only look more exact.
         */
        fun spent(): Long = rows.sumOf { (if (it.direction == Direction.OUT) spending(it) else 0L) + it.remembered() } + cashSpent()
        fun received(): Long = rows.filter { it.direction == Direction.IN }.sumOf { income(it) } + cashReceived()

        /** The part of this stretch inside [window]: one bar of the chart. */
        fun within(window: Bucket): Stretch =
            Stretch(rows.filter { window.contains(dateOf(it, zone)) }, cash.filter { window.contains(it.dateIn(zone)) })

        /**
         * Spending the messages prove, per category. By ITEM, not by row: a GHS 30 payment split into Food
         * 20 and Transport 10 adds 20 (plus the fee) to Food and 10 to Transport, never 30 to Food.
         */
        fun measuredByLabel(): Map<String, Long> = rows
            .filter { it.direction == Direction.OUT }
            .flatMap { row ->
                Split.byCategory(row, items[row.id].orEmpty(), excluded(row))
                    // An own move with no fee leaves nothing to file: no "Uncategorised GHS 0.00" line.
                    .filterNot { row.isOwnMove && it.second == 0L }
            }
            .addedUp()

        fun rememberedByLabel(): Map<String, Long> =
            rows.filter { it.remembered() > 0L }.map { it.gapCategory!! to it.remembered() }.addedUp()

        fun cashByLabel(): Map<String, Long> =
            cash.filter { it.direction == Direction.OUT }.map { (it.label ?: UNCATEGORISED) to it.amount }.addedUp()

        /** All three together, so "+x% vs last" compares two totals of the same kind. */
        fun spentByLabel(): Map<String, Long> =
            (measuredByLabel().toList() + rememberedByLabel().toList() + cashByLabel().toList()).addedUp()

        fun receivedByLabel(): Map<String, Long> = (
            rows.filter { it.direction == Direction.IN }.map { (it.label ?: UNLABELLED_IN) to income(it) } +
                cash.filter { it.direction == Direction.IN }.map { (it.label ?: UNLABELLED_IN) to it.amount }
            ).addedUp()
    }
}

private fun List<Pair<String, Long>>.addedUp(): Map<String, Long> =
    groupBy({ it.first }, { it.second }).mapValues { (_, amounts) -> amounts.sum() }
