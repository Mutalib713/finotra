package gh.mutalib.sika.ledger

import java.time.LocalDate

// How long a period is, and the bars its chart is cut into.

/**
 * What stretch of time a report covers — Mutalib's request, 2026-08-31: *"the report side
 * had some ideas so it can be weekly monthly or semester based which the user can switch
 * through modes"*.
 */
enum class PeriodMode {
    /** Monday to Sunday. The scale you can still remember, so the numbers are checkable. */
    WEEK,

    /** The calendar month. What the report did before there was a choice. */
    MONTH,

    /**
     * A stretch he defines himself.
     *
     * ⚠ **KNUST's real semester dates are not written into this app, deliberately.** They
     * are a fact only Mutalib has, and guessing them would put invented dates on a screen
     * whose entire argument is that it does not invent numbers. Until he sets one, a
     * semester runs from the oldest transaction in the ledger to today — which for a new
     * install is close to the truth and, more importantly, is *derived* rather than made up.
     */
    SEMESTER,

    /**
     * Everything on record, oldest transaction to today.
     *
     * Added 2026-09-01 at Mutalib's request. Its comparison against "the previous period" is
     * meaningless by construction — there is nothing before everything — so [Period.previous]
     * returns an empty range and the change columns simply do not appear. That is the honest
     * outcome: a report that shows "↑ 100%" against nothing is worse than one that shows
     * nothing at all.
     */
    ALL,

    /**
     * January to December (R1, asked 2026-12-06). Steps a year at a time; its bars are months.
     * Compared like for like while it is running: 1 Jan – 6 Dec 2026 against 1 Jan – 6 Dec 2025.
     */
    YEAR,

    /**
     * Any start and end day he picks — "like the MTN app" (R1, 2026-12-06).
     *
     * Compared with the same number of days immediately before it, the same rule a semester
     * with no named predecessor uses. Its bars depend on its length — see [Period.bucketUnit].
     */
    CUSTOM,
    ;

    /**
     * The word the screen uses for one of these, in a sentence.
     *
     * Exists because every string on the report used to say "month" — "97% on last month",
     * "Food went up this month", "every cedi this month is accounted for" — which became
     * untrue the moment the period could be a week or a semester. The period now supplies
     * its own noun rather than each string assuming one.
     */
    val noun: String get() = when (this) {
        WEEK -> "week"
        MONTH -> "month"
        SEMESTER -> "semester"
        ALL -> "record"
        YEAR -> "year"
        CUSTOM -> "range"
    }

    /**
     * What one bar of the chart covers — Mutalib's rule, 2026-09-01: *"if it's on weekly show
     * me the daily, if on month show me monthly"*. Each period splits into the next unit down,
     * so a bar is always something you can point at and recognise.
     */
    val bucket: BucketUnit get() = when (this) {
        WEEK -> BucketUnit.DAY
        MONTH -> BucketUnit.WEEK
        SEMESTER, ALL, YEAR -> BucketUnit.MONTH
        // Only a default: a custom range picks its unit from its own length, in
        // [Period.bucketUnit], because "1–3 Dec" and "Jan – Nov" want different bars.
        CUSTOM -> BucketUnit.WEEK
    }
}

/** What one bar of the chart covers. */
enum class BucketUnit { DAY, WEEK, MONTH }

/**
 * One bar: what the axis calls it, and the half-open range of days it covers. See
 * [Period.buckets] for why it carries several names.
 */
data class Bucket(
    val label: String,
    val start: LocalDate,
    val endExclusive: LocalDate,
    val sub: String? = null,
    val title: String = label,
    val tiny: String = label,
) {
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && date.isBefore(endExclusive)
}
