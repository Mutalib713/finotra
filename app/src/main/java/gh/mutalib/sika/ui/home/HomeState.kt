package gh.mutalib.sika.ui.home

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountCard
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.LeftNow
import gh.mutalib.sika.ledger.BudgetProgress
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.PeriodSummary
import java.time.LocalDate
import java.time.YearMonth

// What Home, Activity and the payment sheet show, worked out by HomeViewModel.

/**
 * One day of the ledger.
 *
 * @param cash PLAN C1: the cash he typed that day. Kept apart from [rows], which are MTN's
 * messages only, so nothing that walks [rows] (the sheet lookup, the MoMo filters) can ever be
 * handed a typed entry by mistake. A day with only cash has empty [rows].
 */
data class DayGroup(
    val label: String,
    val rows: List<TransactionEntity>,
    val date: LocalDate? = null,
    val cash: List<CashEntryEntity> = emptyList(),
)

/**
 * Money that moved with no message to explain it.
 *
 * ⚠ **[untilMillis] is when it was CAUGHT, not when it happened.** The arithmetic fails on the
 * message *after* the missing one, so all that is genuinely known is a window. Mutalib asked
 * how Sika could know about a message that never came, and this is the honest shape of the
 * answer: an exact amount, and a range of dates.
 */
data class GapDetail(
    /** The transaction that revealed it. */
    val rowId: Long,
    /**
     * How much the balance moved beyond what the messages account for, SIGNED (review S4):
     * negative when money left with no message, positive when it arrived with none.
     */
    val difference: Long,
    /** The transaction before it. Null when the very first checkable row is already a gap. */
    val sinceMillis: Long?,
    val untilMillis: Long,
    /** What Mutalib said it was, if he has said. */
    val note: String?,
    /** PLAN W2-4: the sender whose balance chain it is in, "MTN", "Telecel", "GCB"… */
    val sender: String = "MTN",
    /**
     * Which category the amount is counted under, if he has chosen one.
     *
     * ⚠ Null means it stays out of every total, exactly as gaps behaved before 2026-09-03.
     * Choosing one is opt-in, per gap, and reversible by choosing it again.
     */
    val category: String? = null,
)

data class HomeState(
    val month: YearMonth = YearMonth.now(ACCRA),
    val loading: Boolean = true,
    /**
     * This month, for the headline card.
     *
     * The month is the figure worth leading with — it is the one people quote at themselves,
     * and it is the span the report defaults to.
     */
    val monthSummary: PeriodSummary? = null,
    /**
     * This week, for the chart and the categories under it.
     *
     * ⚠ Mutalib's instruction, 2026-09-01: *"for the home one the categories should be based
     * on the weekly aspects, which the daily there"*. Everything below the headline card is
     * about this week, so the bars and the categories beneath them describe the same stretch
     * of time. A weekly chart over monthly categories would look coherent and be answering
     * two different questions.
     */
    val weekSummary: PeriodSummary? = null,
    /** The five newest rows, for the short list on Home. */
    val recent: List<TransactionEntity> = emptyList(),
    /** Balance breaks this month that he has not answered yet: once answered, one needs nothing more. */
    val gaps: Int = 0,
    /**
     * The newest gap, with enough detail to say something useful about it.
     *
     * Newest rather than oldest: a hole from last week is one you might still remember, and
     * remembering is the only way it ever gets a name.
     */
    val gap: GapDetail? = null,
    val unlabelled: Int = 0,
    /** Every transaction this month, grouped by day — what the all-transactions screen shows. */
    val days: List<DayGroup> = emptyList(),
    /** Every transaction on record, grouped by day — what the "All time" filter reads. */
    val allDays: List<DayGroup> = emptyList(),
    /**
     * Every distinct explanation he has written for a gap, newest first.
     *
     * ⚠ **Read from the ledger, never a fixed list.** These become one-tap chips when the next
     * gap needs explaining, and their whole value is that they are words he chose. A curated
     * list of plausible reasons would be Sika guessing at his spending.
     */
    val pastGapNotes: List<String> = emptyList(),
    val total: Int = 0,
    /**
     * Every transaction on record, not just this month's.
     *
     * ⚠ **This exists because one empty state was doing two jobs and getting one of them
     * wrong.** [isEmpty] means "nothing THIS MONTH", and the screen told both a phone with 148
     * transactions and a brand-new install the same thing: *transactions appear here as MoMo
     * texts arrive*. For the second phone that is advice to wait, and waiting will not help.
     */
    val totalEver: Int = 0,
    /** The newest transaction on record — proof, for a month that has none yet. */
    val lastEver: TransactionEntity? = null,
    /**
     * PLAN S1: the extra items of every split payment, by transaction id. Empty until something
     * is split. The rows, the search and the sheet read it; the summaries above already used it.
     */
    val items: Map<Long, List<ItemEntity>> = emptyMap(),
    /**
     * PLAN B1: this month against every monthly limit, biggest share first. Empty until he sets
     * one, and then Home shows a "Limits" card. Read from the same month summary as the card at
     * the top, so the two can never disagree about what was spent.
     */
    val limits: List<BudgetProgress> = emptyList(),
    /** PLAN B1: every limit by category name, for the report's Breakdown. */
    val limitByCategory: Map<String, Long> = emptyMap(),
    /**
     * PLAN N1: the month's sentences for Home — the total against the same days last month, the
     * pace, and when a limit would be reached at that pace. Worked out from [monthSummary] and
     * [limits] only, so every figure in them is one the card or the report also shows.
     */
    val insights: List<Insights.Insight> = emptyList(),
    /**
     * PLAN C1: every cash entry he typed, and the starting cash. [CashBook.EMPTY] in demo mode,
     * so a sandbox never mixes his real cash with made-up MoMo rows.
     */
    val cash: CashBook = CashBook.EMPTY,
    /** PLAN C1: cash entries typed this month. */
    val cashThisMonth: Int = 0,
    /** PLAN C1: false in demo mode, where the cash card and its buttons are hidden. */
    val cashOffered: Boolean = true,
    /**
     * PLAN D1: who owes whom. [DebtBook.EMPTY] in demo mode, for the reason [cash] is: his real
     * friends next to made-up payments would be neither one nor the other.
     */
    val debts: DebtBook = DebtBook.EMPTY,
    /**
     * PLAN W2-6: the account Home is showing (All accounts, one wallet's account, or cash). Every
     * figure above — the month, the week, recent, the gap, the subtitle — is for this choice;
     * [allDays] and [items] stay the whole ledger, because a tapped row must always be found.
     */
    val choice: AccountChoice = AccountChoice.All,
    /** PLAN W2-6: every account with its newest balance, for the cards and the switcher sheet. */
    val cards: List<AccountCard> = emptyList(),
    /** PLAN W2-6: "Left now" for [choice]: the known balances added up, and which are unknown. */
    val leftNow: LeftNow = LeftNow(null, emptyList()),
) {
    /** Nothing this month, MoMo or cash. There may be plenty of history. */
    val isEmpty: Boolean get() = !loading && total == 0 && cashThisMonth == 0

    /** Nothing at all, ever. A different situation with a different answer. */
    val neverAnything: Boolean get() = !loading && totalEver == 0
}
