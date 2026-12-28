package gh.mutalib.sika.ledger

import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.count
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Insights, arithmetic only (PLAN N1, 2026-12-07; PROFILE §4 item 13, §7 "Insights engine").
 *
 * Short sentences worked out on the phone from figures the report already shows. No network,
 * no model, nothing guessed: every number in a sentence is either a figure from [summarise] or
 * one multiplication or division of two figures that are in the same sentence, so each one can
 * be checked by hand against the report.
 *
 * Pure, like [summarise] and [Budget]: no Android, no database; `InsightsTest` covers every rule.
 *
 * ### Where the numbers come from
 *
 * Only from the [PeriodSummary] the report itself draws — never a second pass over the rows.
 * So the totals follow the report's rules without restating them: split items under their own
 * categories, MTN's fee and tax with the first item, money in never counted as spending, and
 * remembered gap money counted and MARKED ("with no message from MTN", 2026-09-03). Every
 * comparison is against [PeriodSummary.comparedTo]: the same days of the last period while this
 * one is still running (review M5), the whole of it once this one is over.
 *
 * ### The rules that keep a sentence honest
 *
 *  * **A running period says "so far".** Its figure is not final.
 *  * **A pace says "at this pace".** It is the average so far, multiplied out, and the sentence
 *    gives the average and the days it is taken over, so the multiplication can be redone by
 *    hand. Nothing here claims the rest of the month will go that way.
 *  * **No pace before [MIN_PACE_DAYS] days.** Two days of spending multiplied by thirty is a
 *    guess wearing a number.
 *  * **The small-base rule.** A percentage is never given against a base under
 *    [MIN_COMPARISON_BASE] (GHS 20) — the rule the Breakdown's "+x% vs last" pills already
 *    follow, so a sentence and a pill can never disagree about whether a ratio means anything.
 *    Under it, both amounts are stated instead. And a category figure under GHS 20 never starts
 *    a sentence of its own: "Airtime is new this month: GHS 2.00" is true and worth nothing.
 *  * **Nothing to compare with, nothing compared.** The first month on record, "All time", or a
 *    window with no transactions gets no comparison sentence at all — never "up from zero".
 *  * **Uncategorised is never the subject.** It is an absence of information, not a category.
 *  * **Category sentences need categories.** When so little is labelled that the report itself
 *    declines to break spending down ([PeriodSummary.tooLittleLabelledToBreakDown]), the
 *    category sentences stay quiet too.
 */
object Insights {

    /** What a sentence is about. The order here is the order they are shown in. */
    enum class Kind {
        /** Total spent against the comparison window. */
        TOTAL,

        /** Days left, the average a day so far, and where that average leads. Running month only. */
        PACE,

        /** When, at this pace, a category reaches its monthly limit (PLAN B1). Running month only. */
        LIMIT_PACE,

        /** The category that moved most in money ([PeriodSummary.biggestChange]). */
        BIGGEST_CHANGE,

        /** A category spent on now and not at all in the comparison window. */
        NEW_CATEGORY,

        /** A category spent on in the comparison window and not at all now. */
        STOPPED,
    }

    data class Insight(val kind: Kind, val text: String)

    /** A pace needs at least a week behind it — every weekday seen once. */
    const val MIN_PACE_DAYS = 7

    /** At most this many limit sentences; the soonest first. Home's Limits card has the rest. */
    const val MAX_LIMIT_SENTENCES = 2

    /** Home shows the month-level sentences only, and no more than this many. */
    const val HOME_MAX = 3

    private val HOME_KINDS = setOf(Kind.TOTAL, Kind.PACE, Kind.LIMIT_PACE)

    /**
     * Every sentence that holds for [s], in [Kind] order. Empty when there is nothing to say.
     *
     * @param limits this month's spending against each limit, from [Budget.progress] over
     *   [s]'s own slices. Only read when [s] is the month containing [today].
     */
    fun of(
        s: PeriodSummary,
        today: LocalDate,
        limits: List<BudgetProgress> = emptyList(),
    ): List<Insight> {
        if (s.isEmpty) return emptyList()
        val categories = !s.tooLittleLabelledToBreakDown
        return listOfNotNull(total(s, today), pace(s, today)) +
            limitPace(s, today, limits) +
            listOfNotNull(
                biggestChange(s, today).takeIf { categories },
                newCategory(s, today).takeIf { categories },
                stopped(s, today).takeIf { categories },
            )
    }

    /** What Home shows under the month: the total, the pace and the limits — no category moves. */
    fun forHome(month: PeriodSummary, today: LocalDate, limits: List<BudgetProgress>): List<Insight> =
        of(month, today, limits).filter { it.kind in HOME_KINDS }.take(HOME_MAX)

    // ------------------------------------------------------------------ the rules

    /**
     * "You've spent GHS 420.00 so far this month, 15% more than the same days last month
     * (1–7 Nov: GHS 365.00)."
     */
    internal fun total(s: PeriodSummary, today: LocalDate): Insight? {
        val window = s.comparedTo ?: return null
        if (!s.hasPrevious || s.period.mode == PeriodMode.ALL || window.length <= 0) return null
        val now = s.moneyOut
        val before = s.previousMoneyOut
        val where = where(s.period, today)
        val against = against(s, window)
        val text = when {
            // Nothing either side: no sentence, rather than "the same as nothing".
            now == 0L && before == 0L -> return null
            now == 0L -> "Nothing spent $where, against ${before.asCedis()} ${against.inWords}."
            before == 0L -> "${spent(s, today)} $where, and nothing ${against.inWords}."
            // The small-base rule: both amounts, no ratio.
            before < MIN_COMPARISON_BASE ->
                "${spent(s, today)} $where, against ${before.asCedis()} ${against.inWords}."
            else -> {
                val pct = Math.round((now - before) * 100.0 / before).toInt()
                val how = when {
                    pct > 0 -> "$pct% more than"
                    pct < 0 -> "${-pct}% less than"
                    else -> "about the same as"
                }
                "${spent(s, today)} $where, $how ${against.withAmount(before)}."
            }
        }
        return Insight(
            Kind.TOTAL,
            text + rememberedNote(s.fromBalance.takeIf { now > 0L } ?: 0L, s.rememberedFrom) +
                // PLAN C1: cash he typed counts as spending, and is named as typed.
                if (now > 0L && s.cashOut > 0L) " ${s.cashOut.asCedis()} of it is cash you typed." else "",
        )
    }

    /**
     * "24 days of December to go. At this pace (GHS 60.00 a day over the first 7 days),
     * December would come to about GHS 1860.00."
     *
     * The average is rounded to the pesewa, and the month figure is that average times the
     * days in the month, so the two numbers in the sentence multiply to the third.
     */
    internal fun pace(s: PeriodSummary, today: LocalDate): Insight? {
        val p = s.period
        if (p.mode != PeriodMode.MONTH || !p.contains(today) || s.moneyOut <= 0L) return null
        val elapsed = ChronoUnit.DAYS.between(p.start, today) + 1
        val left = p.length - elapsed
        // On the last day the pace is just the total; nothing is left to say about the rest.
        if (elapsed < MIN_PACE_DAYS || left <= 0) return null
        val perDay = (s.moneyOut + elapsed / 2) / elapsed
        val month = MONTH_NAME.format(p.start)
        return Insight(
            Kind.PACE,
            "${count(left.toInt(), "day")} of $month to go. At this pace " +
                "(${perDay.asCedis()} a day over the first $elapsed days), " +
                "$month would come to about ${(perDay * p.length).asCedis()}.",
        )
    }

    /**
     * "Food: GHS 87.50 in the first 7 days. At this pace it reaches its GHS 300.00 limit around
     * 24 Dec."
     *
     * The day is the first one on which the average so far would have added up to the limit:
     * the smallest d with spent × d ≥ limit × days so far — integer arithmetic, so 300 ÷ 87.50 × 7
     * = 24 lands on the 24th, not the 23rd or 25th. Only for limits not yet reached (the Limits
     * card already says "over") and only when that day falls inside the month.
     */
    internal fun limitPace(s: PeriodSummary, today: LocalDate, limits: List<BudgetProgress>): List<Insight> {
        val p = s.period
        if (p.mode != PeriodMode.MONTH || !p.contains(today)) return emptyList()
        val elapsed = ChronoUnit.DAYS.between(p.start, today) + 1
        if (elapsed < MIN_PACE_DAYS) return emptyList()
        return limits
            .filter { it.spent > 0L && it.spent < it.limit }
            .mapNotNull { b ->
                val day = ceilDiv(b.limit * elapsed, b.spent)
                if (day > p.length) null else b to p.start.plusDays(day - 1)
            }
            .sortedWith(compareBy<Pair<BudgetProgress, LocalDate>> { it.second }.thenBy { it.first.category })
            .take(MAX_LIMIT_SENTENCES)
            .map { (b, date) ->
                Insight(
                    Kind.LIMIT_PACE,
                    "${b.category}: ${b.spent.asCedis()} in the first $elapsed days. At this pace it " +
                        "reaches its ${b.limit.asCedis()} limit around ${DAY_MONTH.format(date)}." +
                        rememberedNote(b.remembered, b.rememberedFrom),
                )
            }
    }

    /**
     * "Food is up GHS 67.00 (28%) against the same days last month (1–7 Nov), the biggest
     * change so far."
     *
     * Who counts as the biggest is [PeriodSummary.biggestChange]'s rule, unchanged (absolute
     * money, a clear winner, never Uncategorised). This adds only the floor: a move under GHS 20
     * is not worth a sentence.
     */
    internal fun biggestChange(s: PeriodSummary, today: LocalDate): Insight? {
        val window = s.comparedTo ?: return null
        val slice = s.biggestChange ?: return null
        val change = slice.change ?: return null
        if (abs(change) < MIN_COMPARISON_BASE) return null
        val running = s.period.contains(today)
        val verb = when {
            running && change > 0 -> "is up"
            running -> "is down"
            change > 0 -> "went up"
            else -> "went down"
        }
        val pct = slice.changePercent?.let { abs(it) }?.takeIf { it > 0 }?.let { " ($it%)" } ?: ""
        return Insight(
            Kind.BIGGEST_CHANGE,
            "${slice.label} $verb ${abs(change).asCedis()}$pct against ${against(s, window).withDays}, " +
                "the biggest change${if (running) " so far" else ""}.",
        )
    }

    /**
     * "Printing: GHS 35.00 so far this month, and nothing in the same days last month (1–7 Nov)."
     *
     * Only when there was real spending to be new against (GHS 20 or more in the window), so a
     * first month — where every category is "new" — says nothing. The biggest one only.
     */
    internal fun newCategory(s: PeriodSummary, today: LocalDate): Insight? {
        val window = s.comparedTo ?: return null
        if (!s.hasPrevious || s.previousMoneyOut < MIN_COMPARISON_BASE) return null
        val slice = s.slices
            .filter { it.label != UNCATEGORISED && it.amount >= MIN_COMPARISON_BASE }
            .filter { slice -> s.previousByCategory.none { it.key.equals(slice.label, ignoreCase = true) && it.value > 0L } }
            .maxByOrNull { it.amount }
            ?: return null
        return Insight(
            Kind.NEW_CATEGORY,
            "${slice.label}: ${slice.amount.asCedis()} ${where(s.period, today)}, " +
                "and nothing ${against(s, window).inWords}." + rememberedNote(slice.fromBalance, slice.rememberedFrom),
        )
    }

    /**
     * "Nothing on Transport so far this month, against GHS 40.00 in the same days last month
     * (1–7 Nov)."
     *
     * The category had GHS 20 or more in the window and has nothing at all now. The biggest one
     * only.
     */
    internal fun stopped(s: PeriodSummary, today: LocalDate): Insight? {
        val window = s.comparedTo ?: return null
        if (!s.hasPrevious) return null
        val (label, before) = s.previousByCategory.entries
            .filter { it.key != UNCATEGORISED && it.value >= MIN_COMPARISON_BASE }
            .filter { prev -> s.slices.none { it.label.equals(prev.key, ignoreCase = true) && it.amount > 0L } }
            .maxWithOrNull(compareBy<Map.Entry<String, Long>> { it.value }.thenByDescending { it.key })
            ?.toPair()
            ?: return null
        return Insight(
            Kind.STOPPED,
            "Nothing on $label ${where(s.period, today)}, against ${before.asCedis()} " +
                "${against(s, window).inWords}.",
        )
    }

    // ------------------------------------------------------------------ the words

    /** "so far this month", "so far in 8 Nov – 7 Dec", or "in November 2026". */
    private fun where(p: Period, today: LocalDate): String = when {
        !p.contains(today) -> "in ${p.label}"
        p.mode == PeriodMode.CUSTOM -> "so far in ${p.label}"
        else -> "so far this ${p.mode.noun}"
    }

    /** "You've spent GHS 420.00" while running, "You spent GHS 420.00" once it is over. */
    private fun spent(s: PeriodSummary, today: LocalDate): String =
        (if (s.period.contains(today)) "You've spent " else "You spent ") + s.moneyOut.asCedis()

    /**
     * The comparison window, three ways:
     *  * [plain] — after "more than": "the same days last month", "last month", "3 Jun – 12 Jul";
     *  * [withDays] — the same with its dates: "the same days last month (1–7 Nov)";
     *  * [inWords] — after an amount: "in the same days last month (1–7 Nov)", "last month (1–31 Oct)".
     *
     * A semester or a custom range has no "last" one — its window is the same number of days
     * just before it — so it is named by its dates alone.
     */
    private data class Against(val plain: String, val withDays: String, val inWords: String, val dated: Boolean) {
        /** "last month (1–31 Oct: GHS 365.00)", or "3 Jun – 12 Jul (GHS 365.00)" when the name IS the dates. */
        fun withAmount(amount: Long): String =
            if (dated) "$plain (${amount.asCedis()})" else withDays.dropLast(1) + ": ${amount.asCedis()})"
    }

    private fun against(s: PeriodSummary, window: Period): Against {
        val noun = s.period.mode.noun
        return when (s.period.mode) {
            PeriodMode.WEEK, PeriodMode.MONTH, PeriodMode.YEAR -> {
                val plain = if (s.comparedPartly) "the same days last $noun" else "last $noun"
                val withDays = "$plain (${window.days})"
                Against(plain, withDays, if (s.comparedPartly) "in $withDays" else withDays, dated = false)
            }
            else -> Against(window.days, window.days, "in ${window.days}", dated = true)
        }
    }

    /** The marking remembered money always carries (2026-09-03). Empty when there is none. */
    private fun rememberedNote(remembered: Long, from: String?): String =
        if (remembered > 0L) " ${remembered.asCedis()} of it had ${noMessage(from)}." else ""

    private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1) / b

    private val MONTH_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM")
    private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
}
