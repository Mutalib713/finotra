package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity

/**
 * Below this, last month's figure is too small to carry a percentage — GHS 20.
 *
 * A judgment call, not a measurement: it is set where a single ordinary purchase stops
 * being able to dominate the ratio. Raise it if arrows still look silly on real months.
 */
const val MIN_COMPARISON_BASE = 2_000L

/** Everything screen 3 needs for one stretch of time. */
data class PeriodSummary(
    val period: Period,
    val moneyIn: Long,
    val moneyOut: Long,
    val closingBalance: Long?,
    val slices: List<CategorySlice>,
    /**
     * PLAN I1: money in by money-in label — "Where it came from". Shares are of [moneyIn].
     * Always computed; the screens show it only while the Settings switch is on. Rows with no
     * label are one slice, [UNLABELLED_IN], so the slices always add up to [moneyIn].
     */
    val sources: List<CategorySlice> = emptyList(),
    /**
     * Of [moneyOut], how much came from gaps someone filed under a category from memory.
     *
     * Zero for anyone who has never explained a gap, which is the overwhelmingly common case
     * and the reason this is a separate figure rather than a flag: a report can say
     * "GHS 480 accounted for, GHS 20 with no message from MTN" only if it knows both.
     */
    val fromBalance: Long = 0L,
    /** Whose missing messages [fromBalance] is about, as [CategorySlice.rememberedFrom]. */
    val rememberedFrom: String? = null,
    val unlabelledCashOut: Long,
    /**
     * Every outgoing with no category, cash-outs included. The honesty note used to look
     * only at cash-outs, so it said "Every cedi this month is accounted for" directly under
     * "73% has no category" (seen on the emulator, 2026-12-06).
     */
    val unlabelledOut: Long = 0L,
    /**
     * Money that left with no message and that nobody has filed yet. Not in [moneyOut], so the
     * honesty note has to name it: leaving it unsaid is how a report claims every cedi.
     */
    val unexplainedGapOut: Long = 0L,
    /** Whose missing messages [unexplainedGapOut] is about, as [CategorySlice.rememberedFrom]. */
    val unexplainedFrom: String? = null,
    val hasPrevious: Boolean,
    /**
     * The days every "vs last" figure was measured against (review M5). Shorter than the
     * whole previous period while this one is still running — see [Period.comparison].
     */
    val comparedTo: Period? = null,
    /** True when [comparedTo] is only the first part of the previous period. */
    val comparedPartly: Boolean = false,
    val transactionCount: Int,
    /** The bar chart: this period cut into days, weeks or months. Never empty. */
    val buckets: List<BucketSpend> = emptyList(),
    /**
     * Fees charged in this period by every wallet in view, in pesewas (R3). Exact: each one is a
     * figure the sender printed, summed, with nothing estimated.
     */
    val feesPaid: Long = 0L,
    /** Tax (the e-levy) charged, likewise. */
    val taxPaid: Long = 0L,
    /**
     * Outgoing messages whose tax line was "-" or absent. **Not counted as zero tax** — the
     * message did not say, and [taxPaid] would overclaim its completeness if this went unsaid.
     */
    val taxUnstated: Int = 0,
    /** People and shops money went to, biggest first (R3). Money-in-only names are left out. */
    val payees: List<PayeeTotal> = emptyList(),
    /** Every transaction in the period, newest first — the list at the bottom (R3). */
    val rows: List<TransactionEntity> = emptyList(),
    /**
     * The balance line the report draws (R4): only balances the sender printed, oldest first, and
     * **always ONE account's** ([balanceOf]), never two mixed.
     *
     * The rows given to [summarise] decide it. One account chosen: that account's. Several (All):
     * MTN's when it has one, else the account with the most points — the others are in
     * [balanceLines], and the screen says whose this is. Until W2-7 it was MTN's whatever was
     * chosen, so a GCB report drew nothing and said "MTN printed no balance".
     */
    val balanceLine: List<BalancePoint> = emptyList(),
    /** Whose balances [balanceLine] is. Null when there is no line. */
    val balanceOf: AccountChoice.One? = null,
    /**
     * PLAN S1: the extra items of every split payment in [rows], by transaction id. Empty for a
     * period with no split payment. The CSV and the PDF read these to list what was bought, so
     * all three — screen, CSV, PDF — describe a split from the same data.
     */
    val items: Map<Long, List<ItemEntity>> = emptyMap(),
    /**
     * PLAN N1: spending per category over [comparedTo] — the same days of the previous period
     * while this one is running (review M5). The very map each slice's [CategorySlice.previousAmount]
     * is read from, exposed so a category that was spent on THEN and not at all NOW can still be
     * named: it has no slice of its own. Uncategorised included, so its values add up to
     * [previousMoneyOut]. Empty when there is nothing before.
     */
    val previousByCategory: Map<String, Long> = emptyMap(),
    /**
     * PLAN C1: each source of money on its own — MTN MoMo first, then Physical cash once he has
     * typed any. Their [PocketTotals.moneyOut] add up to [moneyOut] and their money in to
     * [moneyIn], always. Only MoMo until cash is used, so the report looks exactly as it did.
     */
    val pockets: List<PocketTotals> = emptyList(),
    /** PLAN C1: the typed cash entries in this period, newest first. Never mixed into [rows]. */
    val cashRows: List<CashEntryEntity> = emptyList(),
    /** PLAN C1: of [moneyOut], how much is typed cash. */
    val cashOut: Long = 0L,
    /** PLAN C1: of [moneyIn], how much is typed cash. */
    val cashIn: Long = 0L,
    /**
     * PLAN C1: MoMo cash-outs in this period, fees included. Kept so the report can say plainly
     * that cash taken out at an agent and then typed as cash received counts in BOTH pockets —
     * the two are not tied together (his call), so Sika cannot tell which cash came from where.
     */
    val momoCashOut: Long = 0L,
    /**
     * PLAN D1: the parts of this period's MoMo payments he marked as lent, borrowed or paid back.
     * None of it is in [moneyOut] or [moneyIn]: lending is not spending, and being paid back is not
     * income. The report lists it on its own ("Lent and borrowed"), so every cedi that left or
     * arrived on MoMo is still on the page: MoMo's money out = its share of [moneyOut] +
     * [DebtTotals.moneyOut].
     */
    val debts: DebtTotals = DebtTotals(),
    /**
     * PLAN D1: the debt lines on each of [rows] that count, by MTN's txId. What the list, the CSV
     * and the PDF read to say "Lent to Ama + Kofi". Lines that did not fit their payment (a damaged
     * file) are not here, exactly as they are not in any total.
     */
    val debtLines: Map<String, List<DebtEntity>> = emptyMap(),
    /**
     * PLAN D1: debts he TYPED in this period (cash lent, money borrowed, a debt from before
     * Sika). Listed in the CSV so the file is a full record, and never in any total: no MTN
     * message stands behind them and no MoMo balance moved.
     */
    val typedDebts: List<DebtEntity> = emptyList(),
    /**
     * PLAN W2-5: money that left one of his wallets for another of his own in this period — the
     * out sides of "Moved between my wallets" pairs. In neither [moneyOut] nor [moneyIn]; the
     * report gives it its own line. (The out side's fee and tax ARE in [moneyOut].)
     */
    val moved: Long = 0L,
    /** PLAN W2-5: the in sides of those pairs that fall in this period. Usually equal to [moved]. */
    val movedIn: Long = 0L,
    /**
     * PLAN W2-4: bank debits whose printed balance did not move and that he has not said to count:
     * what they would have added to [moneyOut]. Listed in [rows], greyed, in no total.
     */
    val notCounted: Long = 0L,
    /** PLAN W2-4: how many such rows are in this period. */
    val notCountedRows: Int = 0,
    /**
     * PLAN W2-4: every balance line, one per balance chain ([Reconciler.chainOf]: a wallet, or a
     * bank account). [balanceLine] is the one of these the report draws.
     */
    val balanceLines: Map<String, List<BalancePoint>> = emptyMap(),
    /**
     * PLAN W2-6: what was left in the chosen account(s) at the end of the period (or now, while
     * it runs) — set by the report, which knows the choice ([Accounts.leftAt]). Null where nobody
     * set it; the report then falls back to [closingBalance], MTN's.
     */
    val left: LeftNow? = null,
) {
    /** PLAN W2-5: anything moved between his own wallets in this period. */
    val hasMoves: Boolean get() = moved > 0L || movedIn > 0L

    /** PLAN D1: anything to say about lending or borrowing in this period. */
    val hasDebts: Boolean get() = !debts.isEmpty || typedDebts.isNotEmpty()

    /** PLAN C1: true when the report has more than one source of money to show. */
    val hasCash: Boolean get() = pockets.any { it.pocket == Pocket.CASH }

    /**
     * PLAN W2-4: true when more than one source has something in this period (a second wallet,
     * or cash) — when the report's "By source" card and the export's source lines are shown.
     */
    val hasSources: Boolean get() = pockets.size > 1
    /** In minus out. Negative means the month spent more than it took in. */
    val net: Long get() = moneyIn - moneyOut

    /**
     * PLAN N1: total spent over [comparedTo], counted exactly as [moneyOut] is — fees and tax,
     * splits, remembered gap money; never money in. Summed from [previousByCategory] rather than
     * worked out a second way, so it cannot disagree with the per-category figures.
     */
    val previousMoneyOut: Long get() = previousByCategory.values.sum()

    val isEmpty: Boolean get() = transactionCount == 0

    /** What share of the month's spending nobody has categorised. 0f..1f. */
    val uncategorisedShare: Float get() =
        slices.firstOrNull { it.label == UNCATEGORISED }?.share ?: 0f

    /**
     * True when so little is labelled that the breakdown cannot answer "where did it go".
     *
     * The screen says so plainly instead of drawing a chart that is one full-width bar
     * labelled Uncategorised — which is what the device showed on 2026-08-31 with nothing
     * labelled. A report that looks informative while saying nothing is worse than one that
     * admits it has nothing to say.
     */
    val tooLittleLabelledToBreakDown: Boolean get() =
        !isEmpty && uncategorisedShare >= 0.6f

    /**
     * The one line worth putting in words: the category that moved most in absolute
     * pesewas. **Absolute, not percent** — a category that went from GHS 2 to GHS 4 is up
     * 100% and means nothing, while Food up GHS 67 is the sentence worth reading.
     *
     * ⚠ **Null unless the top mover clearly beats the second one.** If two categories moved
     * by similar amounts there is no single story, and a screen that asserts one anyway is
     * the report making things up — the precise failure this app exists to avoid. In that
     * case screen 3 says nothing rather than something shaky.
     *
     * Also null on a first month, and null when nothing moved.
     */
    val biggestChange: CategorySlice? get() {
        val movers = slices
            // ⚠ **Uncategorised can never be the story.** It is not a category, it is an
            // absence of information, so "Uncategorised went down GHS 2402" says only that
            // less money moved — dressed up as an insight. Caught on the device on
            // 2026-08-31, where nothing was labelled and the callout confidently reported
            // exactly that.
            .filter { it.label != UNCATEGORISED }
            .filter { it.change != null && it.change != 0L }
            .sortedByDescending { kotlin.math.abs(it.change!!) }
        val top = movers.firstOrNull() ?: return null
        val second = movers.getOrNull(1) ?: return top
        val topSize = kotlin.math.abs(top.change!!)
        val secondSize = kotlin.math.abs(second.change!!)
        return if (topSize >= secondSize * CLEAR_WINNER_RATIO) top else null
    }
}

/**
 * How far ahead the biggest mover must be before it is called *the* story. 1.4× is a
 * judgment call: high enough that two comparable swings stay silent, low enough that a
 * genuine standout still gets its sentence.
 */
private const val CLEAR_WINNER_RATIO = 1.4
