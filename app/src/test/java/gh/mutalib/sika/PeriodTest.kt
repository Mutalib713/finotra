package gh.mutalib.sika

import gh.mutalib.sika.ledger.BucketUnit
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Week / month / semester — Mutalib's request, 2026-08-31.
 *
 * Boundary arithmetic gets its own tests because an off-by-one day here does not crash: it
 * quietly moves money between two periods, and the totals stay plausible while being wrong.
 */
class PeriodTest {

    // Saturday 15 August 2026.
    private val sat = LocalDate.of(2026, 8, 15)

    @Test
    fun `a week runs Monday to Sunday`() {
        val w = Period.weekOf(sat)
        assertEquals(LocalDate.of(2026, 8, 10), w.start)          // Monday
        assertEquals(LocalDate.of(2026, 8, 17), w.endExclusive)   // the NEXT Monday
        assertTrue(w.contains(LocalDate.of(2026, 8, 16)))          // Sunday, the last day
        assertFalse("the next Monday belongs to the next week", w.contains(w.endExclusive))
    }

    /** ⚠ Monday itself must land in its own week, not the one before. */
    @Test
    fun `Monday belongs to the week it starts`() {
        val monday = LocalDate.of(2026, 8, 10)
        assertEquals(monday, Period.weekOf(monday).start)
    }

    @Test
    fun `Sunday is the end of its week, not the start of the next`() {
        val sunday = LocalDate.of(2026, 8, 16)
        assertEquals(LocalDate.of(2026, 8, 10), Period.weekOf(sunday).start)
    }

    @Test
    fun `a month is the calendar month, half open`() {
        val m = Period.monthOf(sat)
        assertEquals(LocalDate.of(2026, 8, 1), m.start)
        assertEquals(LocalDate.of(2026, 9, 1), m.endExclusive)
        assertTrue(m.contains(LocalDate.of(2026, 8, 31)))
        assertFalse(m.contains(LocalDate.of(2026, 9, 1)))
    }

    /**
     * ⚠ A semester runs *up to and including today*. An "up to now" range that silently
     * excluded this morning's spending would be wrong in the way nobody notices.
     */
    @Test
    fun `a semester includes today`() {
        val s = Period.semesterFrom(LocalDate.of(2026, 5, 12), sat)
        assertTrue(s.contains(sat))
        assertEquals(LocalDate.of(2026, 8, 16), s.endExclusive)
    }

    @Test
    fun `the previous period is the same length, immediately before`() {
        val week = Period.weekOf(sat)
        assertEquals(LocalDate.of(2026, 8, 3), week.previous().start)
        assertEquals(week.start, week.previous().endExclusive)

        val month = Period.monthOf(sat)
        assertEquals(LocalDate.of(2026, 7, 1), month.previous().start)
        assertEquals(month.start, month.previous().endExclusive)

        // A semester has no natural predecessor, so it compares against the same number of
        // days immediately before it.
        val sem = Period.semesterFrom(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 10))
        assertEquals(10L, java.time.temporal.ChronoUnit.DAYS.between(sem.start, sem.endExclusive))
        assertEquals(LocalDate.of(2026, 7, 22), sem.previous().start)
    }

    @Test
    fun `stepping moves whole periods and back again`() {
        val m = Period.monthOf(sat)
        assertEquals(LocalDate.of(2026, 9, 1), m.shift(1).start)
        assertEquals(LocalDate.of(2026, 7, 1), m.shift(-1).start)
        assertEquals(m, m.shift(1).shift(-1))
    }

    /** Nothing exists after today, and an empty screen reached by accident reads as a bug. */
    @Test
    fun `a period starting after today is refused`() {
        val next = Period.monthOf(sat).shift(1)
        assertTrue(next.startsAfter(sat))
        assertFalse(Period.monthOf(sat).startsAfter(sat))
    }

    @Test
    fun `labels say what the period is`() {
        assertEquals("August 2026", Period.monthOf(sat).label)
        assertEquals("10–16 Aug", Period.weekOf(sat).label)
        // A week spanning two months names both.
        assertEquals("31 Aug – 6 Sep", Period.weekOf(LocalDate.of(2026, 9, 2)).label)
        assertEquals("Since 12 May", Period.semesterFrom(LocalDate.of(2026, 5, 12), sat).label)
    }

    @Test
    fun `current picks the right period for each mode`() {
        val start = LocalDate.of(2026, 5, 12)
        assertEquals(PeriodMode.WEEK, Period.current(PeriodMode.WEEK, sat, start).mode)
        assertEquals(LocalDate.of(2026, 8, 1), Period.current(PeriodMode.MONTH, sat, start).start)
        assertEquals(start, Period.current(PeriodMode.SEMESTER, sat, start).start)
        // With no semester start known, it falls back to the start of this month rather
        // than to an invented academic date.
        assertEquals(
            LocalDate.of(2026, 8, 1),
            Period.current(PeriodMode.SEMESTER, sat, null).start,
        )
    }

    // ---- buckets: what one bar of the chart covers ----

    /** A week draws seven bars, one per day, Monday first. */
    @Test
    fun `a week buckets into seven days`() {
        val b = Period.weekOf(sat).buckets()
        assertEquals(7, b.size)
        assertEquals(LocalDate.of(2026, 8, 10), b.first().start)
        assertEquals(LocalDate.of(2026, 8, 16), b.last().start)
        // Every day is covered exactly once, with no gap and no overlap.
        b.zipWithNext().forEach { (a, next) -> assertEquals(a.endExclusive, next.start) }
    }

    /** A month draws weeks. August 2026 has 31 days, so five bars. */
    @Test
    fun `a month buckets into weeks`() {
        val b = Period.monthOf(sat).buckets()
        assertEquals(5, b.size)
        // R2 check 1: real dates, never "W1".
        assertEquals(listOf("1–7", "8–14", "15–21", "22–28", "29–31"), b.map { it.label })
        // ⚠ The last bucket is clipped to the month, not run past its end - otherwise
        // September's first days would be counted in August's chart.
        assertEquals(LocalDate.of(2026, 9, 1), b.last().endExclusive)
    }

    @Test
    fun `a semester buckets into months`() {
        val b = Period.semesterFrom(LocalDate.of(2026, 5, 12), sat).buckets()
        assertEquals(listOf("May", "Jun", "Jul", "Aug"), b.map { it.label })
        assertEquals(LocalDate.of(2026, 6, 1), b[0].endExclusive)
    }

    @Test
    fun `all time runs from the oldest row to today, and cannot be stepped`() {
        val oldest = LocalDate.of(2026, 5, 12)
        val all = Period.current(PeriodMode.ALL, sat, null, oldest)
        assertEquals(oldest, all.start)
        assertTrue(all.contains(sat))
        // Nowhere to step to.
        assertEquals(all, all.shift(1))
        assertEquals(all, all.shift(-1))
    }

    /**
     * ⚠ Nothing precedes everything. An empty previous range means no row matches it, so
     * every "vs last" column disappears rather than comparing against a fiction.
     */
    @Test
    fun `all time has no previous period`() {
        val all = Period.current(PeriodMode.ALL, sat, null, LocalDate.of(2026, 5, 12))
        val prev = all.previous()
        assertEquals(prev.start, prev.endExclusive)
        assertFalse(prev.contains(sat))
        assertFalse(prev.contains(LocalDate.of(2026, 5, 12)))
    }

    @Test
    fun `each mode buckets into the unit below it`() {
        assertEquals(BucketUnit.DAY, PeriodMode.WEEK.bucket)
        assertEquals(BucketUnit.WEEK, PeriodMode.MONTH.bucket)
        assertEquals(BucketUnit.MONTH, PeriodMode.SEMESTER.bucket)
        assertEquals(BucketUnit.MONTH, PeriodMode.ALL.bucket)
    }

    // ------------------------------------------------ M5: like-for-like comparison

    @Test
    fun `M5 - the comparison never runs past the previous period`() {
        // 31 March: 31 days in, but February has only 28, so it is the whole of February.
        val march = Period.monthOf(LocalDate.of(2026, 3, 15))
        val c = march.comparison(LocalDate.of(2026, 3, 31))
        assertEquals(LocalDate.of(2026, 2, 1), c.start)
        assertEquals(LocalDate.of(2026, 3, 1), c.endExclusive)
    }

    @Test
    fun `M5 - a running week is compared with the same weekdays last week`() {
        val week = Period.weekOf(LocalDate.of(2026, 12, 9)) // Mon 7 Dec
        val c = week.comparison(LocalDate.of(2026, 12, 9)) // Wednesday
        assertEquals(LocalDate.of(2026, 11, 30), c.start)
        assertEquals(LocalDate.of(2026, 12, 3), c.endExclusive) // Mon-Wed, 3 days
        assertEquals("30 Nov – 2 Dec", c.days)
    }

    @Test
    fun `M5 - one day reads as one day`() {
        val c = Period.monthOf(LocalDate.of(2026, 12, 1)).comparison(LocalDate.of(2026, 12, 1))
        assertEquals("1 Nov", c.days)
    }

    // ------------------------------------------------ R1: Year and Custom periods

    @Test
    fun `R1 - a year is 1 January to 1 January, labelled by its number`() {
        val y = Period.yearOf(LocalDate.of(2026, 12, 6))
        assertEquals(LocalDate.of(2026, 1, 1), y.start)
        assertEquals(LocalDate.of(2027, 1, 1), y.endExclusive)
        assertTrue(y.contains(LocalDate.of(2026, 12, 31)))
        assertFalse(y.contains(LocalDate.of(2027, 1, 1)))
        assertEquals("2026", y.label)
        assertEquals("year", PeriodMode.YEAR.noun)
    }

    @Test
    fun `R1 - a year steps a whole year, and its bars are its twelve months`() {
        val y = Period.yearOf(LocalDate.of(2026, 6, 1))
        assertEquals(LocalDate.of(2025, 1, 1), y.shift(-1).start)
        assertEquals(LocalDate.of(2025, 1, 1), y.previous().start)
        assertEquals(y.start, y.previous().endExclusive)
        val bars = y.buckets()
        assertEquals(12, bars.size)
        assertEquals(LocalDate.of(2026, 1, 1), bars.first().start)
        assertEquals(LocalDate.of(2026, 12, 1), bars.last().start)
        assertEquals(LocalDate.of(2027, 1, 1), bars.last().endExclusive)
    }

    @Test
    fun `R1 - a running year is compared with the same dates last year`() {
        // 6 Dec 2026: 1 Jan – 6 Dec 2026 against 1 Jan – 6 Dec 2025.
        val c = Period.yearOf(LocalDate.of(2026, 12, 6)).comparison(LocalDate.of(2026, 12, 6))
        assertEquals(LocalDate.of(2025, 1, 1), c.start)
        assertEquals(LocalDate.of(2025, 12, 7), c.endExclusive)
    }

    /** ⚠ In a leap year the same number of days would reach 1 March the year before. */
    @Test
    fun `R1 - a leap-year comparison stops at the same date, not the same day count`() {
        val c = Period.yearOf(LocalDate.of(2028, 2, 29)).comparison(LocalDate.of(2028, 2, 29))
        assertEquals(LocalDate.of(2027, 3, 1), c.endExclusive) // 1 Jan – 28 Feb 2027
    }

    @Test
    fun `R1 - a finished year is compared with the whole year before`() {
        val c = Period.yearOf(LocalDate.of(2025, 5, 1)).comparison(LocalDate.of(2026, 12, 6))
        assertEquals(LocalDate.of(2024, 1, 1), c.start)
        assertEquals(LocalDate.of(2025, 1, 1), c.endExclusive)
    }

    @Test
    fun `R1 - a custom range includes both days it was given`() {
        val r = Period.custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 6))
        assertEquals(PeriodMode.CUSTOM, r.mode)
        assertTrue(r.contains(LocalDate.of(2026, 11, 1)))
        assertTrue(r.contains(LocalDate.of(2026, 12, 6)))
        assertFalse(r.contains(LocalDate.of(2026, 12, 7)))
        assertEquals("1 Nov – 6 Dec", r.label)
        assertEquals(36L, r.length)
    }

    @Test
    fun `R1 - a custom range given backwards is the same range`() {
        assertEquals(
            Period.custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 6)),
            Period.custom(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 11, 1)),
        )
    }

    @Test
    fun `R1 - a custom range over new year names both years`() {
        val r = Period.custom(LocalDate.of(2025, 12, 28), LocalDate.of(2026, 1, 3))
        assertEquals("28 Dec 2025 – 3 Jan 2026", r.label)
    }

    @Test
    fun `R1 - a custom range is compared with the same number of days just before it`() {
        val r = Period.custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 6))
        val p = r.previous()
        assertEquals(36L, p.length)
        assertEquals(r.start, p.endExclusive)
        assertEquals(LocalDate.of(2026, 9, 26), p.start)
        // Finished (today is later), so the comparison is the whole of it.
        assertEquals(p, r.comparison(LocalDate.of(2026, 12, 20)))
    }

    @Test
    fun `R1 - a custom range still running is compared like for like`() {
        // 1–10 Dec picked on 4 Dec: four days in, so four days of the 10 before it.
        val r = Period.custom(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10))
        val c = r.comparison(LocalDate.of(2026, 12, 4))
        assertEquals(LocalDate.of(2026, 11, 21), c.start)
        assertEquals(LocalDate.of(2026, 11, 25), c.endExclusive)
    }

    @Test
    fun `R1 - a custom range picks its bars from its length`() {
        val d = LocalDate.of(2026, 12, 6)
        assertEquals(BucketUnit.DAY, Period.custom(d.minusDays(13), d).bucketUnit)    // 14 days
        assertEquals(BucketUnit.WEEK, Period.custom(d.minusDays(14), d).bucketUnit)   // 15 days
        assertEquals(BucketUnit.WEEK, Period.custom(d.minusDays(97), d).bucketUnit)   // 98 days
        assertEquals(BucketUnit.MONTH, Period.custom(d.minusDays(98), d).bucketUnit)  // 99 days
        // 1 Nov – 6 Dec is 36 days: six weekly bars, the last one cut short at the range end.
        val bars = Period.custom(LocalDate.of(2026, 11, 1), d).buckets()
        assertEquals(6, bars.size)
        assertEquals(LocalDate.of(2026, 12, 7), bars.last().endExclusive)
    }

    @Test
    fun `R1 - a custom range steps by its own length`() {
        val r = Period.custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 10))
        val back = r.shift(-1)
        assertEquals(LocalDate.of(2026, 10, 22), back.start)
        assertEquals(r.start, back.endExclusive)
    }

    @Test
    fun `R1 - the current year and custom periods`() {
        val today = LocalDate.of(2026, 12, 6)
        assertEquals(Period.yearOf(today), Period.current(PeriodMode.YEAR, today, null))
        val custom = Period.current(PeriodMode.CUSTOM, today, null)
        assertEquals(30L, custom.length)
        assertTrue(custom.contains(today))
    }

    // ------------------------------------------------ R2: bars named by their dates

    @Test
    fun `R2 - a month's bars say their days, with the month marked once`() {
        val b = Period.monthOf(LocalDate.of(2026, 12, 6)).buckets()
        assertEquals("1–7", b[0].label)
        assertEquals("Dec", b[0].sub)
        assertEquals(null, b[1].sub) // same month: not repeated under every week
        assertEquals("1–7 Dec", b[0].title)
        assertEquals("29–31 Dec", b.last().title)
        b.forEach { assertFalse(it.label.startsWith("W")) }
    }

    @Test
    fun `R2 - a week's bars are weekdays with their dates`() {
        val b = Period.weekOf(LocalDate.of(2026, 12, 2)).buckets() // Mon 30 Nov – Sun 6 Dec
        assertEquals(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), b.map { it.label })
        assertEquals(listOf("30", "1", "2", "3", "4", "5", "6"), b.map { it.sub })
        assertEquals("Tue 1 Dec", b[1].title)
        assertEquals("T", b[1].tiny)
    }

    @Test
    fun `R2 - a year's bars are month names, with one-letter fallbacks and full readouts`() {
        val b = Period.yearOf(LocalDate.of(2026, 3, 3)).buckets()
        assertEquals(
            listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
            b.map { it.label },
        )
        assertEquals("J", b[0].tiny)
        assertEquals("January 2026", b[0].title)
        // A Year report already says 2026 in its title, so no bar repeats it.
        assertTrue(b.all { it.sub == null })
    }

    @Test
    fun `R2 - a custom range across new year marks the year where it changes`() {
        val b = Period.custom(LocalDate.of(2025, 11, 12), LocalDate.of(2026, 3, 3)).buckets()
        assertEquals("Nov", b[0].label)
        assertEquals("2025", b[0].sub)
        assertEquals("12–30 Nov", b[0].title) // the first bar is not the whole of November
        assertEquals("2026", b.first { it.label == "Jan" }.sub)
        assertEquals(null, b.first { it.label == "Dec" }.sub)
    }

    @Test
    fun `R2 - weekly bars over a month boundary say the new month`() {
        val b = Period.custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 6)).buckets()
        assertEquals(listOf("1–7", "8–14", "15–21", "22–28", "29–5", "6"), b.map { it.label })
        assertEquals(listOf("Nov", null, null, null, null, "Dec"), b.map { it.sub })
        assertEquals("29 Nov – 5 Dec", b[4].title)
    }
}
