package gh.mutalib.sika.ledger

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * A concrete stretch of days, half-open: `start` is included, `endExclusive` is not.
 *
 * Half-open because that is the only way to tile time without gaps or overlaps — the last
 * millisecond of a month is a place bugs hide, and "before the 1st of next month" has no
 * such edge.
 */
data class Period(
    val mode: PeriodMode,
    val start: LocalDate,
    val endExclusive: LocalDate,
    /**
     * What Mutalib calls this semester — "First semester, Year 1".
     *
     * ⚠ **Null for every mode except SEMESTER, and null for a semester nobody has named.** A
     * week and a month describe themselves from their dates; a semester does not, which is the
     * whole reason this field exists. When it is null the label falls back to the dates, so an
     * unnamed term is still legible rather than blank.
     */
    val name: String? = null,
) {
    val label: String get() = when (mode) {
        PeriodMode.WEEK -> {
            val last = endExclusive.minusDays(1)
            if (start.month == last.month) {
                "${start.dayOfMonth}–${last.dayOfMonth} ${MONTH_SHORT.format(last)}"
            } else {
                "${DAY_MONTH.format(start)} – ${DAY_MONTH.format(last)}"
            }
        }
        PeriodMode.MONTH -> MONTH_FULL.format(start)
        // ⚠ The name wins when there is one. "First semester, Year 1" is what he actually
        // calls the stretch; "Since 5 Jan" is what the app can work out on its own, and is
        // only used when he has not said.
        PeriodMode.SEMESTER -> name ?: "Since ${DAY_MONTH.format(start)}"
        PeriodMode.ALL -> "All time"
        PeriodMode.YEAR -> start.year.toString()
        PeriodMode.CUSTOM -> days
    }

    /** The days as a short range — "1–6 Nov", "28 Nov – 3 Dec", or "1 Nov" for one day. */
    val days: String get() = rangeText(start, endExclusive)

    /** How many days this period covers. */
    val length: Long get() = ChronoUnit.DAYS.between(start, endExclusive)

    /**
     * What one bar covers for THIS period.
     *
     * The same as [PeriodMode.bucket] except for a custom range, which has no fixed length:
     * two weeks or less draws a bar a day, about three months or less a bar a week, anything
     * longer a bar a month. The thresholds keep the bar count between 1 and roughly 14, the
     * most that stay readable at phone width.
     */
    val bucketUnit: BucketUnit get() = when {
        mode != PeriodMode.CUSTOM -> mode.bucket
        length <= 14 -> BucketUnit.DAY
        length <= 98 -> BucketUnit.WEEK
        else -> BucketUnit.MONTH
    }

    /**
     * What this period is compared against, as of [today] (review M5).
     *
     * ⚠ **A period still running is compared like for like.** On 6 December, December holds
     * six days of spending; comparing that with all thirty days of November made every month
     * in progress look like a saving. So a period that contains [today] is compared with the
     * same number of days from the start of [previous] — 1–6 November — and a finished
     * period with the whole of the one before. A comparison window longer than the period it
     * is cut from (31 March against February) stops at that period's end.
     *
     * [PeriodMode.ALL] has nothing before it and is returned as [previous] gives it.
     */
    fun comparison(today: LocalDate): Period {
        val before = previous()
        if (mode == PeriodMode.ALL || !contains(today)) return before
        // ⚠ A year is cut at the same DATE last year, not the same number of days: in a leap
        // year those differ by one, and "to 29 Feb" must mean "to 28 Feb" a year earlier,
        // not "to 1 Mar".
        val end = if (mode == PeriodMode.YEAR) {
            today.minusYears(1).plusDays(1)
        } else {
            before.start.plusDays(ChronoUnit.DAYS.between(start, today) + 1)
        }
        return if (end.isBefore(before.endExclusive)) before.copy(endExclusive = end) else before
    }

    /** The same length of time, immediately before this one. What "against last" compares to. */
    fun previous(): Period = when (mode) {
        PeriodMode.WEEK -> Period(mode, start.minusWeeks(1), start)
        PeriodMode.MONTH -> Period(mode, start.minusMonths(1), start)
        PeriodMode.YEAR -> Period(mode, start.minusYears(1), start)
        // A semester or a custom range has no natural predecessor, so the comparison is
        // against the same number of days immediately before it.
        PeriodMode.SEMESTER, PeriodMode.CUSTOM -> {
            val days = ChronoUnit.DAYS.between(start, endExclusive)
            Period(mode, start.minusDays(days), start)
        }
        // Nothing precedes everything. An empty range means no row matches it, so every
        // "vs last" column disappears rather than comparing against a fiction.
        PeriodMode.ALL -> Period(mode, start, start)
    }

    /**
     * The chart's bars: this period cut into its next unit down, oldest first.
     *
     * Empty buckets are kept, and that matters — a week with no spending on Thursday must
     * still draw a Thursday, or the chart silently rewrites which day was which.
     */
    fun buckets(): List<Bucket> {
        val ranges = mutableListOf<Pair<LocalDate, LocalDate>>()
        var cursor = start
        var guard = 0
        while (cursor.isBefore(endExclusive) && guard++ < MAX_BUCKETS) {
            val next = when (bucketUnit) {
                BucketUnit.DAY -> cursor.plusDays(1)
                BucketUnit.WEEK -> cursor.plusWeeks(1)
                BucketUnit.MONTH -> YearMonth.from(cursor).plusMonths(1).atDay(1)
            }
            ranges += cursor to (if (next.isAfter(endExclusive)) endExclusive else next)
            cursor = next
        }
        return ranges.mapIndexed { index, (from, to) ->
            labelled(from, to, ranges.getOrNull(index - 1)?.first, ranges.size)
        }
    }

    /**
     * One bar, named by its real dates (R2 check 1, Mutalib 2026-12-06: never "W1").
     *
     * Every bar has three names, because the axis and the readout have very different room:
     *  * [Bucket.label] — the axis, as short as still means something: "Mon", "1–7", "Jan";
     *  * [Bucket.sub] — a second, quieter axis line saying where you are in the calendar. It
     *    appears on the first bar and wherever the month (or year) changes, the way a printed
     *    calendar marks a new month rather than repeating it under every week;
     *  * [Bucket.title] — the readout when the bar is tapped, in full: "1–7 Dec", "January 2026".
     *
     * [Bucket.tiny] is the fallback when even [Bucket.label] will not fit its slot — see
     * `BucketBars`. It is never what the readout says.
     */
    private fun labelled(from: LocalDate, to: LocalDate, before: LocalDate?, count: Int): Bucket {
        val last = to.minusDays(1)
        val newMonth = before == null || before.month != from.month || before.year != from.year
        return when (bucketUnit) {
            BucketUnit.DAY -> if (count <= 7) {
                // A week: the weekday, with its date underneath.
                Bucket(
                    DAY_NAME.format(from), from, to,
                    sub = from.dayOfMonth.toString(),
                    title = DAY_TITLE.format(from),
                    tiny = DAY_NAME.format(from).take(1),
                )
            } else {
                // Up to a fortnight: the date, with the month where it starts or changes.
                Bucket(
                    from.dayOfMonth.toString(), from, to,
                    sub = if (newMonth) MONTH_SHORT.format(from) else null,
                    title = DAY_TITLE.format(from),
                )
            }
            BucketUnit.WEEK -> Bucket(
                if (last == from) "${from.dayOfMonth}" else "${from.dayOfMonth}–${last.dayOfMonth}",
                from, to,
                sub = if (newMonth) MONTH_SHORT.format(from) else null,
                title = rangeText(from, to),
                tiny = from.dayOfMonth.toString(),
            )
            BucketUnit.MONTH -> {
                val whole = from.dayOfMonth == 1 && to == from.plusMonths(1)
                // The year is only worth a line when the bars cross one — a Year report
                // already says "2026" in its title.
                val spansYears = start.year != endExclusive.minusDays(1).year
                Bucket(
                    MONTH_SHORT.format(from), from, to,
                    sub = if (spansYears && (before == null || before.year != from.year)) {
                        from.year.toString()
                    } else {
                        null
                    },
                    // A semester that starts on the 12th has a first bar of 12–31, and its
                    // readout must say so rather than claim the whole month.
                    title = if (whole) MONTH_FULL.format(from) else rangeText(from, to),
                    tiny = MONTH_SHORT.format(from).take(1),
                )
            }
        }
    }

    /** Moved [steps] periods later (negative for earlier). */
    fun shift(steps: Long): Period = when (mode) {
        PeriodMode.WEEK -> Period(mode, start.plusWeeks(steps), endExclusive.plusWeeks(steps))
        PeriodMode.MONTH -> Period(mode, start.plusMonths(steps), endExclusive.plusMonths(steps))
        PeriodMode.YEAR -> Period(mode, start.plusYears(steps), endExclusive.plusYears(steps))
        PeriodMode.SEMESTER, PeriodMode.CUSTOM -> {
            val days = ChronoUnit.DAYS.between(start, endExclusive)
            Period(mode, start.plusDays(days * steps), endExclusive.plusDays(days * steps))
        }
        // There is nowhere to step to. All time is all time.
        PeriodMode.ALL -> this
    }

    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && date.isBefore(endExclusive)

    /** True when this period has already begun — there is nothing to show beyond today. */
    fun startsAfter(today: LocalDate): Boolean = start.isAfter(today)

    companion object {
        private val MONTH_FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
        private val MONTH_SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM")
        private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
        private val DAY_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE")
        private val DAY_MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
        private val DAY_TITLE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")

        /** Days as a short range — "1–6 Nov", "28 Nov – 3 Dec", or "1 Nov" for one day. */
        fun rangeText(start: LocalDate, endExclusive: LocalDate): String {
            val last = endExclusive.minusDays(1)
            return when {
                !last.isAfter(start) -> DAY_MONTH.format(start)
                start.month == last.month && start.year == last.year ->
                    "${start.dayOfMonth}–${last.dayOfMonth} ${MONTH_SHORT.format(last)}"
                // ⚠ Across a new year the years are written out. "28 Dec – 3 Jan" does not say
                // which December, and a custom range can reach back as far as the ledger does.
                start.year != last.year ->
                    "${DAY_MONTH_YEAR.format(start)} – ${DAY_MONTH_YEAR.format(last)}"
                else -> "${DAY_MONTH.format(start)} – ${DAY_MONTH.format(last)}"
            }
        }

        /**
         * A ceiling on how many bars one chart may hold.
         *
         * ⚠ Not decoration — a guard. "All time" over a long ledger would otherwise try to
         * draw a bar per month forever, and a loop over dates with no bound is how a chart
         * becomes a hang.
         */
        private const val MAX_BUCKETS = 400

        /** The week containing [date], Monday first. */
        fun weekOf(date: LocalDate): Period {
            val monday = date.minusDays(((date.dayOfWeek.value + 6) % 7).toLong())
            return Period(PeriodMode.WEEK, monday, monday.plusWeeks(1))
        }

        fun monthOf(date: LocalDate): Period {
            val first = YearMonth.from(date).atDay(1)
            return Period(PeriodMode.MONTH, first, first.plusMonths(1))
        }

        /** 1 January to 1 January, half open. */
        fun yearOf(date: LocalDate): Period {
            val first = LocalDate.of(date.year, 1, 1)
            return Period(PeriodMode.YEAR, first, first.plusYears(1))
        }

        /**
         * A custom range from [first] to [last], **both days included** — the way a date
         * picker and a person both say it. Stored half open like every other period.
         *
         * ⚠ Given the wrong way round, the days are swapped rather than refused: "6 Dec to
         * 1 Nov" can only mean one stretch, and an empty report would be the wrong answer.
         */
        fun custom(first: LocalDate, last: LocalDate): Period {
            val (a, b) = if (last.isBefore(first)) last to first else first to last
            return Period(PeriodMode.CUSTOM, a, b.plusDays(1))
        }

        /**
         * A semester running from [from] up to and including today.
         *
         * `endExclusive` is tomorrow rather than today, so today's own transactions are in
         * it — an "up to now" range that silently excluded this morning would be wrong in
         * the way nobody notices until the totals disagree.
         */
        fun semesterFrom(from: LocalDate, today: LocalDate): Period =
            Period(PeriodMode.SEMESTER, from, today.plusDays(1))

        /**
         * A named semester with both ends fixed.
         *
         * ⚠ **Takes the name and the dates rather than a `TermEntity`, deliberately.** This
         * file is pure Kotlin with no Android and no Room import — the same property that lets
         * every period test run on a laptop in milliseconds. Handing it a database row would
         * trade that away for one saved line at the call site.
         *
         * ⚠ **`endExclusive` is used as given, not clamped to today.** A finished semester is
         * a closed range and its totals must never move again; clamping would make last year's
         * figures quietly depend on when you looked at them.
         */
        fun namedSemester(name: String?, from: LocalDate, endExclusive: LocalDate): Period =
            Period(PeriodMode.SEMESTER, from, endExclusive, name)

        /** The current period for a mode, given where "now" is. */
        fun current(
            mode: PeriodMode,
            today: LocalDate,
            semesterStart: LocalDate?,
            oldest: LocalDate? = null,
        ): Period =
            when (mode) {
                PeriodMode.WEEK -> weekOf(today)
                PeriodMode.MONTH -> monthOf(today)
                PeriodMode.SEMESTER ->
                    semesterFrom(semesterStart ?: today.withDayOfMonth(1), today)
                // Oldest row to today. `oldest` is null on an empty ledger, where "all time"
                // is this month and the screen says so rather than drawing years of nothing.
                PeriodMode.ALL ->
                    Period(mode, oldest ?: today.withDayOfMonth(1), today.plusDays(1))
                PeriodMode.YEAR -> yearOf(today)
                // Before he has picked any days, a custom range opens on the last 30, today
                // included — a stretch worth looking at, and obviously his to change.
                PeriodMode.CUSTOM -> custom(today.minusDays(29), today)
            }
    }
}

/** Today, in Accra. Kept here so no screen has to remember which zone the ledger uses. */
fun today(zone: ZoneId): LocalDate = LocalDate.now(zone)
