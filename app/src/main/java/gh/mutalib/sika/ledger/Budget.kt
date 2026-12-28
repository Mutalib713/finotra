package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.asCedis
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * The arithmetic of monthly limits (PLAN B1, 2026-12-07). PROFILE §4 item 11: a monthly limit
 * per spending category, and a notification when spending crosses 80% of it — the question
 * that comes right after "where did it go": **am I overspending?**
 *
 * Pure, like [summarise] and [Split]: no Android, no database, so every rule here is checked on
 * the JVM against handmade rows (`BudgetTest`).
 *
 * ### What counts toward a limit
 *
 * Exactly what the report's Breakdown puts under that category for the same month, because
 * the figure is READ from [summarise]'s slices rather than worked out a second way. Two
 * calculations of "Food this month" would drift; one cannot disagree with itself. So:
 *  * a split payment counts under each of its items' own categories ([Split.byCategory]);
 *  * MTN's fee and tax ride with the first item, as in the report;
 *  * money in never counts — it is not spending, and [summarise] keeps it out of every slice;
 *  * a month is the 1st to the last day ([Period.monthOf]), PROFILE §7, decided 2026-12-06;
 *  * a gap Mutalib filed under a category from memory counts too, because the report counts it
 *    (his decision, 2026-09-03), and it stays marked: [BudgetProgress.remembered];
 *  * PLAN C1: physical cash he typed under a category counts too — it is still his spending —
 *    and is marked as typed: [BudgetProgress.cash].
 */
object Budget {

    /** The first alert: spending has reached 80% of the limit. PROFILE §4 item 11. */
    const val WARN = 80

    /** The second and last alert of a month: spending has reached the limit itself. */
    const val FULL = 100

    val LEVELS: List<Int> = listOf(WARN, FULL)

    /**
     * Which levels [spent] has reached on a limit of [limit]: none, `[80]`, or `[80, 100]`.
     *
     * ⚠ **Integer arithmetic, so the edge is exact.** `spent * 100 >= limit * 80` in pesewas has
     * no rounding in it: GHS 240.00 of GHS 300.00 is 80% and alerts, GHS 239.99 is not and does
     * not. A Double here would put the edge wherever floating point happened to land.
     *
     * "Reached" means at or past, so spending exactly the limit is the 100% alert.
     */
    fun reached(spent: Long, limit: Long): List<Int> =
        if (limit <= 0L) emptyList() else LEVELS.filter { spent * 100 >= limit * it }

    /**
     * This month's spending against every limit, biggest share first.
     *
     * @param categories the category table. Only spending categories that carry a limit and are
     * not put away take part — a put-away category keeps its limit, ready for when it comes back,
     * but is not measured or alerted on while it is away.
     * @param slices the month's Breakdown from [summarise].
     */
    fun progress(categories: List<CategoryEntity>, slices: List<CategorySlice>): List<BudgetProgress> =
        progress(
            categories
                .filter { !it.forMoneyIn && !it.isHidden && (it.monthlyLimit ?: 0L) > 0L }
                .associate { it.name to it.monthlyLimit!! },
            slices,
        )

    /**
     * The same, from limits by category name — the form the report already holds (PLAN N1 reads
     * it there). Limits of zero or less are skipped, as above.
     */
    fun progress(limits: Map<String, Long>, slices: List<CategorySlice>): List<BudgetProgress> =
        limits
            .filter { it.value > 0L }
            .map { (name, limit) ->
                // ⚠ Matched without case. Category names are kept unique without case (review
                // C9), but a label restored from an old backup can differ in case from the
                // category it belongs to, and its money is still that category's money.
                val mine = slices.filter { it.label.equals(name, ignoreCase = true) }
                BudgetProgress(
                    category = name,
                    limit = limit,
                    spent = mine.sumOf { it.amount },
                    remembered = mine.sumOf { it.fromBalance },
                    cash = mine.sumOf { it.fromCash },
                    rememberedFrom = mine.filter { it.fromBalance > 0L }.map { it.rememberedFrom }.distinct().singleOrNull(),
                )
            }
            .sortedWith(compareByDescending<BudgetProgress> { it.spent * 1_000_000 / it.limit }.thenBy { it.category })

    /** [progress] for the month containing [today], straight from the ledger. */
    fun thisMonth(
        all: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        today: LocalDate,
        zone: ZoneId,
        items: Map<Long, List<ItemEntity>> = emptyMap(),
        /** PLAN C1: typed cash spent counts toward its category's limit, as in the report. */
        cash: CashBook = CashBook.EMPTY,
        /** PLAN D1: money he lent is not spending, so it never counts toward a limit. */
        debts: DebtBook = DebtBook.EMPTY,
    ): List<BudgetProgress> {
        if (categories.none { (it.monthlyLimit ?: 0L) > 0L }) return emptyList()
        return progress(categories, summarise(all, Period.monthOf(today), zone, today, items, cash, debts).slices)
    }

    /**
     * One alert worth posting: [progress] has newly reached [level].
     *
     * [record] is every level to write down as handled — usually just [level], but both 80 and
     * 100 when one payment jumps a category from under 80% straight past its limit.
     */
    data class Due(val progress: BudgetProgress, val level: Int, val record: List<Int>)

    /**
     * What, if anything, has newly been reached this month.
     *
     * @param told the crossings already handled this month, as (category, level). Matched
     * without case, like [progress].
     *
     * ⚠ **At most one alert per category per check, and it is the highest level reached.** A
     * single payment that takes Food from 50% to 120% says one thing — "you are over" — not two
     * notifications a second apart. The 80% is still recorded, so it is never sent later either.
     *
     * ⚠ **Never twice for the same category and month.** A level in [told] is never due again,
     * even if spending falls back under it (a payment relabelled away) and then rises past it
     * once more. The record is only cleared when the limit itself is changed.
     */
    fun due(progress: List<BudgetProgress>, told: Set<Pair<String, Int>>): List<Due> {
        val toldLower = told.map { it.first.lowercase() to it.second }.toSet()
        return progress.mapNotNull { p ->
            val fresh = reached(p.spent, p.limit).filter { (p.category.lowercase() to it) !in toldLower }
            if (fresh.isEmpty()) null else Due(p, fresh.max(), fresh)
        }
    }

    /**
     * The one line Home and the report's Breakdown both show under a category with a limit:
     * "62% of GHS 300.00 · GHS 114.00 left", or "· GHS 12.00 over". One function, so the two
     * screens cannot word the same fact differently.
     */
    fun line(p: BudgetProgress): String =
        "${p.percent}% of ${p.limit.asCedis()} · " + leftText(p)

    /** The end of [line] on its own: "GHS 114.00 left", "nothing left" or "GHS 12.00 over". */
    fun leftText(p: BudgetProgress): String = when {
        p.left > 0L -> "${p.left.asCedis()} left"
        p.left == 0L -> "nothing left"
        else -> "${(-p.left).asCedis()} over"
    }

    /** `2026-12`, the key a month's records are kept under. */
    fun monthKey(today: LocalDate): String = YearMonth.from(today).toString()
}

/** One limit, and how this month is going against it. Money in pesewas. */
data class BudgetProgress(
    val category: String,
    val limit: Long,
    /** Spent this month, as the report's Breakdown counts it. */
    val spent: Long,
    /**
     * Of [spent], how much is a gap filed under this category from memory rather than read
     * from a message. Usually zero. Carried so every screen showing the figure can mark
     * it, which was the condition on which remembered money was let into totals (2026-09-03).
     */
    val remembered: Long = 0L,
    /**
     * PLAN C1: of [spent], how much is physical cash he typed. Usually zero. Carried so the alert
     * and the screens can say so: cash spending is his spending, but no message stands behind it.
     */
    val cash: Long = 0L,
    /** Whose missing messages [remembered] is about, or null for several: [CategorySlice.rememberedFrom]. */
    val rememberedFrom: String? = null,
) {
    /** Whole percent of the limit, rounded DOWN, so "80%" is never shown for 79.9%. */
    val percent: Int get() = (spent * 100 / limit).toInt()

    /** 0f and up; above 1f means over. For drawing a bar, never for deciding anything. */
    val fraction: Float get() = spent.toFloat() / limit

    /** What is left before the limit. Negative means that much over. */
    val left: Long get() = limit - spent

    /** The highest level reached — 100, 80 — or null while under 80%. */
    val level: Int? get() = Budget.reached(spent, limit).maxOrNull()
}
