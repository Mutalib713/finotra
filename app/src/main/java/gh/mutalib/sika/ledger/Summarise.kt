package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Wallet
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Folds the whole ledger into one month's report.
 *
 * Takes every row rather than a pre-filtered month because the comparison against the
 * previous month needs both, and doing the split here keeps the caller from having to know
 * that a "month" is a zone-dependent idea.
 */
fun summarise(
    all: List<TransactionEntity>,
    period: Period,
    zone: ZoneId,
    today: LocalDate = LocalDate.now(zone),
    /**
     * PLAN S1: the extra items of split payments, by transaction id. A split payment counts
     * under EACH of its categories — see [Split.byCategory]. Empty means nothing is split, and
     * every total comes out exactly as it did before items existed.
     */
    items: Map<Long, List<ItemEntity>> = emptyMap(),
    /**
     * PLAN C1: physical cash he typed. Its spending counts in Total spent, in its categories (so
     * in limits and insights too) and in the bars; its money in counts in money in. It never
     * reaches anything MoMo-only: fees, tax, payees, the balance line, gaps, the closing balance.
     * Empty means no cash, and every figure comes out exactly as it did before C1.
     */
    cash: CashBook = CashBook.EMPTY,
    /**
     * PLAN D1: who owes whom. Only lines linked to a MoMo payment change anything here: that part
     * of the payment moves out of Total spent (lent, paid back by him) or out of Received (borrowed,
     * paid back to him) into [PeriodSummary.debts]. Typed lines change nothing. Empty means no
     * loans, and every figure comes out exactly as it did before D1.
     */
    debts: DebtBook = DebtBook.EMPTY,
): PeriodSummary {
    val book = PeriodRows(all, period, zone, today, items, cash, debts)
    val now = book.now
    val rows = now.rows
    val moneyOut = now.spent()
    val moneyIn = now.received()
    val unexplained = rows.filter {
        it.reconciled == Reconciled.GAP && it.gapCategory == null && (it.gapAmount ?: 0L) < 0L
    }
    val balanceLines = book.balanceLines()
    val drawnChain = Wallet.MTN.name.takeIf { it in balanceLines }
        ?: balanceLines.entries.sortedWith(
            compareByDescending<Map.Entry<String, List<BalancePoint>>> { it.value.size }.thenBy { it.key },
        ).firstOrNull()?.key

    return PeriodSummary(
        period = period,
        moneyIn = moneyIn,
        moneyOut = moneyOut,
        pockets = book.pockets(),
        cashRows = now.cash.sortedWith(compareByDescending<CashEntryEntity> { it.occurredAt }.thenByDescending { it.id }),
        cashOut = now.cashSpent(),
        cashIn = now.cashReceived(),
        momoCashOut = rows.filter { it.shape.isCashOut }.sumOf { it.outflow() },
        debts = book.debtTotals(rows),
        typedDebts = debts.lines
            .filter { it.txId == null && period.contains(Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate()) }
            .sortedWith(compareBy<DebtEntity> { it.occurredAt }.thenBy { it.id }),
        debtLines = rows.filterNot { it.isOwnMove }.mapNotNull { row ->
            row.txId.takeIf { debts.partOf(row).total > 0L }?.let { it to debts.linesFor(it) }
        }.toMap(),
        moved = rows.filter { it.isOwnMove && it.direction == Direction.OUT }.sumOf { it.amount },
        movedIn = rows.filter { it.isOwnMove && it.direction == Direction.IN }.sumOf { it.amount },
        notCounted = book.listed.filter { it.notCounted }.sumOf { it.outflow() },
        notCountedRows = book.listed.count { it.notCounted },
        balanceLines = balanceLines,
        sources = book.sources(moneyIn),
        // The newest stated balance in the period, not a figure we computed: showing our own
        // arithmetic where MoMo's exists would be inventing a number. ⚠ MTN's only: a Telecel or bank
        // balance is a different pot, and each wallet's own is on its pocket.
        closingBalance = book.closingOf(Wallet.MTN),
        slices = book.slices(moneyOut),
        fromBalance = rows.sumOf { it.remembered() },
        rememberedFrom = gapsFrom(rows.filter { it.remembered() > 0L }),
        // The honesty note. Cash taken at an agent and never labelled is money this report
        // genuinely cannot explain, and saying so is the point of screen 3.
        unlabelledCashOut = rows.filter { it.shape.isCashOut && it.label == null }.sumOf { book.spending(it) },
        unlabelledOut = rows.filter { it.direction == Direction.OUT && it.label == null }.sumOf { book.spending(it) } +
            now.cash.filter { it.direction == Direction.OUT && it.label == null }.sumOf { it.amount },
        unexplainedGapOut = unexplained.sumOf { -it.gapAmount!! },
        unexplainedFrom = gapsFrom(unexplained),
        hasPrevious = !book.previous.isEmpty,
        comparedTo = book.before,
        comparedPartly = book.before != book.wholeBefore,
        // Greyed rows are listed, so they count as rows here (not as money), and so does typed cash:
        // a period with only cash in it is not "empty".
        transactionCount = book.listed.size + now.cash.size,
        feesPaid = rows.sumOf { it.fee },
        taxPaid = rows.sumOf { it.tax ?: 0L },
        // MTN's only: its "Tax was GHS -" means "not said". A bank alert never has a tax line and
        // Telecel writes its E-levy only on transfers, so their missing tax is not a gap in MTN's.
        taxUnstated = rows.count { it.direction == Direction.OUT && it.tax == null && it.wallet == Wallet.MTN },
        // Moving to his own wallet is not paying anyone.
        payees = payeesOf(rows.filterNot { it.isOwnMove }),
        rows = book.listed.sortedWith(OLDEST_FIRST.reversed()),
        balanceLine = drawnChain?.let { balanceLines.getValue(it) }.orEmpty(),
        balanceOf = drawnChain?.let { chain -> AccountChoice.of(book.real.first { Reconciler.chainOf(it) == chain }) },
        items = book.listed.mapNotNull { row -> items[row.id]?.takeIf { it.isNotEmpty() }?.let { row.id to it } }.toMap(),
        previousByCategory = book.previous.spentByLabel(),
        buckets = book.buckets(),
    )
}

/**
 * Where the money went, biggest first.
 *
 * ⚠ The union of all three kinds, not just the measured labels. A category whose ONLY spending this
 * period is a remembered gap (or typed cash) still has to appear, or the money is filed somewhere that
 * is not on the screen, which is worse than leaving it out.
 */
private fun PeriodRows.slices(moneyOut: Long): List<CategorySlice> {
    val measured = now.measuredByLabel()
    val recalled = now.rememberedByLabel()
    // Cash counts under its category too, so a Food limit sees the kenkey he paid for in cash.
    val typed = now.cashByLabel()
    val before = previous.spentByLabel()
    return (measured.keys + recalled.keys + typed.keys)
        .map { label ->
            val fromBalance = recalled[label] ?: 0L
            val fromCash = typed[label] ?: 0L
            val amount = (measured[label] ?: 0L) + fromBalance + fromCash
            CategorySlice(
                label = label,
                amount = amount,
                // Guarded: a month with no outgoings would divide by zero.
                share = if (moneyOut == 0L) 0f else amount.toFloat() / moneyOut,
                previousAmount = before[label],
                fromBalance = fromBalance,
                fromCash = fromCash,
                rememberedFrom = gapsFrom(now.rows.filter { it.remembered() > 0L && it.gapCategory == label }),
            )
        }
        .sortedByDescending { it.amount }
}

/** PLAN I1: where money in came from. Nothing remembered here: a gap filed from memory is always spending. */
private fun PeriodRows.sources(moneyIn: Long): List<CategorySlice> {
    val before = previous.receivedByLabel()
    return now.receivedByLabel()
        // A payment in that was wholly a repayment or a loan adds nothing, so it gets no line of its
        // own: "No label yet: GHS 0.00" would be a line about nothing.
        .filterValues { it > 0L }
        .map { (label, amount) ->
            CategorySlice(
                label = label,
                amount = amount,
                share = if (moneyIn == 0L) 0f else amount.toFloat() / moneyIn,
                previousAmount = before[label],
            )
        }
        .sortedByDescending { it.amount }
}

/**
 * Two texts can carry the same second, so time alone does not order them. The id does: the check
 * in [Reconciler] uses the same order, and the balance drawn must agree with the balance checked.
 */
internal val OLDEST_FIRST: Comparator<TransactionEntity> = compareBy({ it.occurredAt }, { it.id })

internal fun dateOf(row: TransactionEntity, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(row.occurredAt).atZone(zone).toLocalDate()

/** The one wallet these gaps are in ("MTN", "GCB"), or null for none or several. */
private fun gapsFrom(rows: List<TransactionEntity>): String? = rows.map { Accounts.sentBy(it) }.distinct().singleOrNull()

/**
 * "no message from GCB", or plain "no message" when several wallets' gaps are in one figure.
 *
 * ⚠ His words for this marking (2026-09-03) were "mtn ddint send the 15", so the sender is still
 * named whenever there is only one to name.
 */
fun noMessage(from: String?): String = if (from == null) "no message" else "no message from $from"

/** The remembered amount on one row, or 0. */
internal fun TransactionEntity.remembered(): Long =
    if (reconciled == Reconciled.GAP && gapCategory != null && (gapAmount ?: 0L) < 0L) -gapAmount!! else 0L
