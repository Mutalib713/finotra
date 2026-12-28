package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.TransactionEntity

// The pieces a PeriodSummary is made of: a category, a bar, a point on the balance line.

/**
 * The arithmetic behind the month report — PLAN task 13, screen 3 of `docs/screens.md`.
 *
 * Pure Kotlin over a plain list, exactly like [Reconciler]: no Android import, no database,
 * so every number here is checkable on the JVM against handmade rows. That matters more for
 * this file than for most, because the report's verification step is *"the numbers must
 * match arithmetic done by hand, not just look plausible."*
 */

/**
 * **What actually left the wallet for one outgoing transaction.**
 *
 * ⚠ **The fee and the tax are part of the spend, and leaving them out is a real error.**
 * [Reconciler] proves it: the balance MoMo states only agrees with
 * `previous − amount − fee − tax`. Money that leaves the wallet but not the total is money
 * the report cannot explain, and this app's whole argument is that it does not do that.
 *
 * This was inconsistent before task 13 — Home summed `amount` for the month and
 * `amount + fee` for today, so two figures on the same card were computed differently.
 * Both now come through here.
 */
fun TransactionEntity.outflow(): Long = amount + fee + (tax ?: 0)

/**
 * What arrived. The fee on an incoming transfer is charged to the sender, so the amount is
 * what lands — but [Reconciler] subtracts any stated fee on the way in too, so if MTN ever
 * does charge the receiver this is the line that needs revisiting.
 */
fun TransactionEntity.inflow(): Long = amount

/** One category's share of a month's spending, and how it moved since the month before. */
data class CategorySlice(
    val label: String,
    val amount: Long,
    /** 0f..1f of the month's total outflow. Zero when the month spent nothing. */
    val share: Float,
    /** The same category last month. **Null means absent, which is not the same as zero.** */
    val previousAmount: Long?,
    /**
     * How much of [amount] came from a gap rather than from a message. Usually zero.
     *
     * ⚠ **This is the condition Mutalib's decision came with, carried in the data rather than
     * left to the screen to remember.** He chose to let remembered money into the totals *and*
     * to have it marked. If this were computed in the UI, the first screen that forgot to ask
     * would quietly show a measured-looking figure that is partly recalled — which is the
     * exact failure the marking exists to prevent. Every consumer of a slice gets it whether
     * it wants it or not.
     */
    val fromBalance: Long = 0L,
    /**
     * PLAN C1: how much of [amount] is physical cash he typed rather than money MTN reported.
     * Carried in the data for the reason [fromBalance] is: every screen gets it, so none can
     * show a part-typed figure as though a message proved it.
     */
    val fromCash: Long = 0L,
    /**
     * Whose missing messages [fromBalance] is about: "MTN", "GCB"… Null when it is zero, or when
     * more than one wallet's gaps are in it, so a screen never blames MTN for GCB's silence.
     */
    val rememberedFrom: String? = null,
) {
    /** True when part of this figure is remembered rather than measured. */
    val hasRemembered: Boolean get() = fromBalance > 0L

    /** True when part of this figure is typed cash (PLAN C1). */
    val hasCash: Boolean get() = fromCash > 0L
    /** Pesewas more (positive) or less (negative) than last month. Null with no comparison. */
    val change: Long? get() = previousAmount?.let { amount - it }

    /**
     * Percent change, rounded. Null when there is nothing to compare against, when last
     * month was zero — "up from nothing" is not a percentage — **or when last month's base
     * was too small for a percentage to mean anything.**
     *
     * ⚠ That last rule is the one that matters here. At roughly 45 transactions a month a
     * small category holds five or six of them, so a single purchase swings it 200–300%.
     * A screen full of dramatic arrows that mostly mean nothing trains you to ignore all of
     * them, including the one that counts. **A missing arrow is honest; a ↑300% arrow
     * caused by one bag of rice is not.**
     *
     * Found in the task-13 research: users abandon these reports over exactly this — the
     * suspicion that the numbers are noise. The amount and the share are still shown, so
     * nothing is hidden; only the misleading ratio is withheld.
     */
    val changePercent: Int? get() {
        val prev = previousAmount ?: return null
        if (prev < MIN_COMPARISON_BASE) return null
        return Math.round((amount - prev) * 100.0 / prev).toInt()
    }
}

/**
 * One bar of the chart.
 *
 * [previous] is the same slot one period earlier — last Wednesday for this Wednesday, week 2
 * of last month for week 2 of this one. It is what the pale bar behind each solid one shows,
 * and it is why that pale bar is worth drawing at all rather than being a plain track.
 */
data class BucketSpend(
    val label: String,
    /** Money out in this bar: real outgoings plus remembered gap money, as the headline. */
    val amount: Long,
    /** The same slot one period earlier, WHOLE — what the pale bar draws. */
    val previous: Long = 0,
    /** Money in during this bar (R2 check 2, and R4's in-vs-out bars). */
    val moneyIn: Long = 0,
    /** The calendar line under the label — see [Period.buckets]. */
    val sub: String? = null,
    /** The readout when tapped: "1–7 Dec", "January 2026". */
    val title: String = label,
    /** The axis fallback when [label] will not fit. */
    val tiny: String = label,
    /**
     * True for the bar that contains today (R2 check 3). Its figure is "so far": the day, week
     * or month is not over, so a short bar here is not yet a quiet one.
     */
    val inProgress: Boolean = false,
    /**
     * What the tap readout compares against (review M5, carried down to the bar). For a
     * finished bar it is [previous]; for the bar still running it is only the same number of
     * days of the previous slot — the first six days of last month's first week, not all seven.
     */
    val compareTo: Long = previous,
    /** The days [compareTo] covers, so the readout can name them. Null with nothing before. */
    val compareTitle: String? = null,
    /** True when [compareTo] covers only the first days of its slot, because this bar is running. */
    val comparePartly: Boolean = false,
) {
    /** Out minus the comparison, or null when there was nothing to compare against. */
    val change: Long? get() = if (compareTitle == null) null else amount - compareTo
}

/**
 * One point on the balance line (R4): a balance **the sender printed**, never one Sika worked out.
 *
 * ⚠ [jump] marks a row reconciliation flagged as a GAP: the balance before it does not lead to
 * this one by the message's own arithmetic, so money moved with no message. The line shows
 * that as the step it is, and the chart marks it — it is never smoothed into a slope, which
 * would make a missing message look like gradual spending.
 */
data class BalancePoint(
    val at: Long,
    val balance: Long,
    val jump: Boolean = false,
    /** Who the transaction was with, for the tap readout. Null for the opening point. */
    val who: String? = null,
    /**
     * The balance carried in from before the period: the last one MTN printed earlier. Drawn
     * at the period's first moment so the line starts where the money actually stood.
     */
    val opening: Boolean = false,
)

/** The label shown for spending nobody has categorised yet. */
const val UNCATEGORISED = "Uncategorised"

/** PLAN I1: the "Where it came from" slice for money in that has no label. */
const val UNLABELLED_IN = "No label yet"
