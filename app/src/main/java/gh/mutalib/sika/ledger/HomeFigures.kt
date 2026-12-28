package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import java.time.LocalDate
import java.time.ZoneId

/**
 * The two rules Home's top card rests on, in one place, so Home and the home-screen widget
 * (PLAN W1) read the SAME function instead of two copies that could drift.
 *
 * In plain words: "how much have I spent this month" and "does this payment still need a
 * category" used to be worked out inside Home's screen code. The widget needs the same two
 * answers, and a second copy is how the widget would one day say GHS 91.00 while Home says
 * GHS 171.00. So both moved here, and both screens call them.
 *
 * Pure, like [summarise]: no Android, no database, so `WidgetTest` checks them on the JVM.
 */
object HomeFigures {

    /**
     * This month so far, exactly as Home's headline card counts it: [summarise] over the month
     * containing [today], with split items (S1), typed cash (C1) and debts (D1). Its
     * `moneyOut` is the "Spent in December" figure.
     */
    fun month(
        all: List<TransactionEntity>,
        today: LocalDate,
        zone: ZoneId,
        items: Map<Long, List<ItemEntity>> = emptyMap(),
        cash: CashBook = CashBook.EMPTY,
        debts: DebtBook = DebtBook.EMPTY,
    ): PeriodSummary = summarise(all, Period.monthOf(today), zone, today, items, cash = cash, debts = debts)

    /**
     * The last seven days as the report's own bars, oldest first and today last: what a custom
     * report over those days draws. Same rules as [month], so a day's bar and the month's figure
     * count the same payments.
     */
    fun lastDays(
        all: List<TransactionEntity>,
        today: LocalDate,
        zone: ZoneId,
        items: Map<Long, List<ItemEntity>> = emptyMap(),
        cash: CashBook = CashBook.EMPTY,
        debts: DebtBook = DebtBook.EMPTY,
    ): List<BucketSpend> =
        summarise(all, Period.custom(today.minusDays(6), today), zone, today, items, cash = cash, debts = debts).buckets

    /**
     * Whether [row] still waits for a category — what Home counts in "N still need a category".
     *
     *  * Money out only. Money in is "just money to use" (Mutalib, 2026-09-02) and is never asked.
     *  * PLAN D1: a payment he lent in full has nothing of his own left to file but the fee, so
     *    it doesn't wait. The part he kept of a partly lent payment still does.
     *  * PLAN W2-4/W2-5: nor does a greyed bank debit or an own move.
     */
    fun needsCategory(row: TransactionEntity, debts: DebtBook = DebtBook.EMPTY): Boolean =
        row.label == null && row.direction == Direction.OUT && debts.partOf(row).total < row.amount &&
            // PLAN W2-4/W2-5: a greyed bank debit spent nothing, and money moved to his own
            // wallet isn't spending, so neither waits for a category.
            !row.notCounted && !row.isOwnMove
}
