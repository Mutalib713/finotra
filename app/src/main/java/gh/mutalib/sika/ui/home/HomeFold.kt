/*
 * Turns the ledger into everything Home shows. Plain figures in, plain figures out: no database, no
 * phone, so it runs off the drawing thread.
 */
package gh.mutalib.sika.ui.home

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.ledger.dateIn
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.HomeFigures
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.ledger.dateOf
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.ledger.today
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal fun homeState(
    ledger: List<TransactionEntity>,
    items: Map<Long, List<ItemEntity>>,
    categories: List<CategoryEntity> = emptyList(),
    ledgerCash: CashBook = CashBook.EMPTY,
    debts: DebtBook = DebtBook.EMPTY,
    choice: AccountChoice = AccountChoice.All,
    cashOffered: Boolean = true,
): HomeState {
    val now = today(ACCRA)
    val month = Period.monthOf(now)
    val week = Period.weekOf(now)

    // PLAN W2-6: [ledger] and [ledgerCash] stay whole (for allDays: a tapped row is always
    // found); everything Home adds up is for the chosen account only.
    val cards = Accounts.cards(ledger, ledgerCash, cashOffered)
    val view = Accounts.view(ledger, if (cashOffered) ledgerCash else CashBook.EMPTY, choice)
    val all = view.rows
    val cash = view.cash

    val inMonth = all.filter { month.contains(dateOf(it, ACCRA)) }
    val cashInMonth = cash.entries.filter { month.contains(it.dateIn(ACCRA)) }

    // ⚠ PLAN C1: cash is IN "spent this month" — see PROFILE § 5 for why. The same summary
    // feeds the limits and the insights, so all three agree on what was spent.
    // PLAN D1: and money he lent is NOT in it: lending is not spending.
    // PLAN W1: through HomeFigures, the function the home-screen widget reads too, so the
    // widget's "spent" can never disagree with this card's.
    val monthSummary = HomeFigures.month(all, now, ACCRA, items, cash, debts)
    // PLAN W2-6: a limit is about ALL his spending, so it is measured on All accounts whatever
    // is chosen (Home shows the card only on All; on one account its pace would mislead).
    val limits = Budget.progress(
        categories,
        if (choice == AccountChoice.All) monthSummary.slices
        else HomeFigures.month(ledger, now, ACCRA, items, if (cashOffered) ledgerCash else CashBook.EMPTY, debts).slices,
    )
    return HomeState(
        month = YearMonth.from(month.start),
        loading = false,
        monthSummary = monthSummary,
        limits = limits,
        // On one account, no limit sentences: they would set one wallet against an all-wallet limit.
        insights = Insights.forHome(monthSummary, now, if (choice == AccountChoice.All) limits else emptyList()),
        limitByCategory = categories
            .filter { !it.forMoneyIn && (it.monthlyLimit ?: 0L) > 0L }
            .associate { it.name to it.monthlyLimit!! },
        weekSummary = summarise(all, week, ACCRA, items = items, cash = cash, debts = debts),
        recent = all.sortedByDescending { it.occurredAt }.take(RECENT_ROWS),
        pastGapNotes = ledger.asReversed()
            .mapNotNull { it.gapNote?.trim()?.takeIf(String::isNotEmpty) }
            .distinct()
            .take(6),
        gaps = inMonth.count { it.reconciled == Reconciled.GAP && it.gapCategory == null },
        gap = newestGap(all),
        // ⚠ **Outgoing only.** Mutalib, 2026-09-02: money arriving is *"just money to use
        // for my expenses on campus"* — it has not been spent on anything yet, so asking
        // which category it belongs to is a question with no answer. Counting it here made
        // Home report a backlog of work that could not be done: every payment received
        // added one to "still need a category" and stayed there forever.
        // PLAN D1: a payment he lent in full has nothing of his left to file but the fee,
        // so it doesn't count as waiting for a category.
        // PLAN W1: the rule lives in HomeFigures, shared with the widget's newest-payment line.
        unlabelled = inMonth.count { HomeFigures.needsCategory(it, debts) },
        days = byDay(inMonth, cashInMonth),
        allDays = byDay(ledger, if (cashOffered) ledgerCash.entries else emptyList()),
        total = inMonth.size,
        totalEver = ledger.size,
        lastEver = all.maxByOrNull { it.occurredAt },
        items = items,
        cash = cash,
        cashThisMonth = cashInMonth.size,
        cashOffered = cashOffered,
        debts = debts,
        choice = choice,
        cards = cards,
        leftNow = Accounts.leftNow(cards, choice),
    )
}

/**
 * The newest gap nobody has answered.
 *
 * ⚠ **An answered gap leaves Home** (Mutalib, 2026-09-03: *"once it is saved it should leave there"*). A
 * card that cannot be finished stops being a question and becomes furniture. The row keeps its verdict
 * and its answer, which stays editable on the payment's own sheet.
 *
 * The size is read from the row, where ReconcilePass stored it, and the window comes from the helper the
 * alert uses, so the card and the alert can't disagree. No size yet means nothing to show yet.
 */
private fun newestGap(rows: List<TransactionEntity>): GapDetail? {
    val row = rows
        .filter { it.parsedOk && it.reconciled == Reconciled.GAP && it.gapCategory == null && (it.gapAmount ?: 0L) != 0L }
        .maxByOrNull { it.occurredAt } ?: return null
    return GapDetail(
        rowId = row.id,
        difference = row.gapAmount ?: 0L,
        sinceMillis = Reconciler.windowStarts(rows)[row.id],
        untilMillis = row.occurredAt,
        note = row.gapNote,
        category = row.gapCategory,
        sender = Accounts.sentTo(row),
    )
}

/** PLAN C1: a day holds its payments and the cash typed that day, side by side. Newest day first. */
private fun byDay(rows: List<TransactionEntity>, typed: List<CashEntryEntity>): List<DayGroup> {
    val payments = rows.groupBy { dateOf(it, ACCRA) }
    val cash = typed.groupBy { it.dateIn(ACCRA) }
    return (payments.keys + cash.keys).sortedDescending().map { date ->
        DayGroup(
            dayLabel(date),
            payments[date].orEmpty().sortedByDescending { it.occurredAt },
            date,
            cash[date].orEmpty().sortedByDescending { it.occurredAt },
        )
    }
}

private fun dayLabel(date: LocalDate): String {
    val now = today(ACCRA)
    return when (date) {
        now -> "Today"
        now.minusDays(1) -> "Yesterday"
        else -> DAY_FORMAT.format(date).uppercase()
    }
}

/** Five is what fits without Home becoming the list it links to. */
private const val RECENT_ROWS = 5
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
