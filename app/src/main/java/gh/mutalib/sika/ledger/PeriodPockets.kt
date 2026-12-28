/*
 * A period's money account by account: what each wallet holds, and the line its balance drew.
 */
package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.accountBalance
import gh.mutalib.sika.parser.Wallet

/** The newest balance [wallet] printed in the period. Greyed rows print a real one too, so they are read. */
internal fun PeriodRows.closingOf(wallet: Wallet): Long? = listed
    .filter { it.accountBalance != null && it.wallet == wallet }
    // A bank can hold two accounts with separate balances: the newest of EACH, added up.
    .groupBy { Reconciler.chainOf(it) }
    .values
    .map { rows -> rows.maxWith(OLDEST_FIRST).accountBalance!! }
    .takeIf { it.isNotEmpty() }
    ?.sum()

/**
 * One pocket per wallet with a row in the period, then cash, each from the same rows and rules as the
 * totals, so they add up to them.
 */
internal fun PeriodRows.pockets(): List<PocketTotals> = buildList {
    // MTN is kept through an empty period, but not in a report of another account or of cash alone:
    // "MTN MoMo 0.00" under a GCB report is a source that was never asked about.
    val mtnInView = real.any { it.wallet == Wallet.MTN } || (real.isEmpty() && !cash.inUse)
    for (wallet in Wallet.entries) {
        val shown = if (wallet == Wallet.MTN) mtnInView else listed.any { it.wallet == wallet }
        if (!shown) continue
        val mine = Stretch(now.rows.filter { it.wallet == wallet }, emptyList())
        val lent = debtTotals(mine.rows)
        add(
            PocketTotals(
                pocket = Pocket.forWallet(wallet),
                moneyIn = mine.received(),
                moneyOut = mine.spent(),
                entries = listed.count { it.wallet == wallet },
                left = closingOf(wallet),
                debtOut = lent.moneyOut,
                debtIn = lent.moneyIn,
            ),
        )
    }
    // Only once cash is in use, so the report of someone who never types cash is unchanged.
    if (cash.inUse) {
        // While the period runs, "left" means now: an entry typed for later today still counts.
        val end = minOf(period.endExclusive, today.plusDays(1)).atStartOfDay(zone).toInstant().toEpochMilli()
        add(PocketTotals(Pocket.CASH, now.cashReceived(), now.cashSpent(), now.cash.size, cash.leftBefore(end)))
    }
}

/** One line per account that printed a balance. Never two accounts on one line. */
internal fun PeriodRows.balanceLines(): Map<String, List<BalancePoint>> = real
    .filter { it.accountBalance != null }
    .groupBy { Reconciler.chainOf(it) }
    .mapValues { (_, rows) -> balanceLineOf(rows) }
    .filterValues { it.isNotEmpty() }

/** The last balance before the period, then every balance printed inside it. */
private fun PeriodRows.balanceLineOf(rows: List<TransactionEntity>): List<BalancePoint> {
    val startMillis = period.start.atStartOfDay(zone).toInstant().toEpochMilli()
    val opening = rows
        .filter { it.occurredAt < startMillis }
        .maxWithOrNull(OLDEST_FIRST)
        ?.let { BalancePoint(startMillis, it.accountBalance!!, opening = true) }
    val inside = rows
        .filter { period.contains(dateOf(it, zone)) }
        .sortedWith(OLDEST_FIRST)
        .map {
            BalancePoint(
                at = it.occurredAt,
                balance = it.accountBalance!!,
                jump = it.reconciled == Reconciled.GAP,
                who = it.counterparty.trim().ifBlank { null },
            )
        }
    return listOfNotNull(opening) + inside
}
