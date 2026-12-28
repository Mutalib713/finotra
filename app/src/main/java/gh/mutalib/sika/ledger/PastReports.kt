package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import java.time.LocalDate
import java.time.ZoneId

// The list of past months, semesters and years with their totals.

/**
 * One entry in the past-reports list (R5): a stretch of time with at least one transaction.
 *
 * [moneyOut] is the report's own "Total spent", worked out by [summarise] itself, so the
 * figure in the list and the figure on the report it opens can never disagree.
 */
data class PastReport(
    val period: Period,
    val transactions: Int,
    val moneyOut: Long,
    /** Today falls inside it, so its total is "so far" rather than final. */
    val running: Boolean,
)

/** The list, in the three groups it is shown in. Newest first inside each. */
data class PastReports(
    val years: List<PastReport> = emptyList(),
    val semesters: List<PastReport> = emptyList(),
    val months: List<PastReport> = emptyList(),
) {
    val isEmpty: Boolean get() = years.isEmpty() && semesters.isEmpty() && months.isEmpty()
}

/**
 * Every year, named semester and month that has a transaction in it (R5, 2026-12-06).
 *
 * ⚠ **Only stretches with something in them.** An empty March between two busy months is not
 * listed: a report with nothing to say is a tap that leads nowhere. Semesters come from the
 * list Mutalib named in Settings, never guessed — a term nobody named is not a semester.
 *
 * Each entry runs the real [summarise], once per period. At a few hundred rows and a few dozen
 * periods that is nothing, and it is the only way to be sure the list agrees with the report.
 */
fun pastReports(
    all: List<TransactionEntity>,
    semesters: List<Period>,
    zone: ZoneId,
    today: LocalDate = LocalDate.now(zone),
    items: Map<Long, List<ItemEntity>> = emptyMap(),
    /** PLAN C1: a month with only typed cash in it is a month with something in it. */
    cash: CashBook = CashBook.EMPTY,
    /** PLAN D1: so each listed total is the report's own, loans left out. */
    debts: DebtBook = DebtBook.EMPTY,
): PastReports {
    val dates = (all.filter { it.parsedOk }.map { dateOf(it, zone) } + cash.entries.map { it.dateIn(zone) }).distinct()
    if (dates.isEmpty()) return PastReports()
    fun report(period: Period): PastReport? {
        val s = summarise(all, period, zone, today, items, cash, debts)
        if (s.isEmpty) return null
        return PastReport(period, s.transactionCount, s.moneyOut, period.contains(today))
    }
    fun List<Period>.reports() = distinct().sortedByDescending { it.start }.mapNotNull(::report)
    return PastReports(
        years = dates.map { Period.yearOf(it) }.reports(),
        semesters = semesters.reports(),
        months = dates.map { Period.monthOf(it) }.reports(),
    )
}
