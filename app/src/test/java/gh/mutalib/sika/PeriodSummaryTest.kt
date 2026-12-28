package gh.mutalib.sika

import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.UNCATEGORISED
import gh.mutalib.sika.ledger.outflow
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.pastReports
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The month report's arithmetic — PLAN task 13.
 *
 * Its verification step says the numbers must match arithmetic done by hand rather than
 * merely look plausible, so every expected value below is written out longhand in a comment
 * and the test asserts the total. A test that computes the expectation the same way the
 * code does would agree with a bug.
 */
class PeriodSummaryTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val august = Period.monthOf(java.time.LocalDate.of(2026, 8, 15))

    /**
     * ⚠ The one that caught a real inconsistency. Before task 13, Home summed `amount` for
     * the month and `amount + fee` for today — two figures on the same card computed
     * differently. [Reconciler] settles it: MoMo's own stated balance only agrees with
     * `previous − amount − fee − tax`, so all three are the spend.
     */
    @Test
    fun `outflow counts the fee and the tax, because the balance does`() {
        // GHS 5.00 + 50p fee + 25p tax = GHS 5.75 = 575 pesewas
        val row = out(id = 1, day = 3, amount = 500, fee = 50, tax = 25)
        assertEquals(575L, row.outflow())
    }

    @Test
    fun `a missing tax is not a zero it is simply absent`() {
        // tax = null means MoMo wrote "-". It must not blow up, and must not invent a charge.
        assertEquals(550L, out(id = 1, day = 3, amount = 500, fee = 50, tax = null).outflow())
    }

    @Test
    fun `the four headline numbers, added up by hand`() {
        val rows = listOf(
            // OUT: 10.00 + 0.50 fee            = 1050
            out(id = 1, day = 2, amount = 1_000, fee = 50),
            // OUT: 20.00 + 0.00 fee            = 2000
            out(id = 2, day = 5, amount = 2_000, fee = 0),
            // IN:  100.00                      = 10000
            income(id = 3, day = 6, amount = 10_000, balance = 12_345),
        )
        val s = summarise(rows, august, accra)

        // 1050 + 2000 = 3050
        assertEquals(3_050L, s.moneyOut)
        assertEquals(10_000L, s.moneyIn)
        // 10000 − 3050 = 6950
        assertEquals(6_950L, s.net)
        // The newest stated balance in the month, not one we computed.
        assertEquals(12_345L, s.closingBalance)
        assertEquals(3, s.transactionCount)
    }

    @Test
    fun `rows from other months are excluded`() {
        val rows = listOf(
            out(id = 1, day = 5, amount = 1_000, fee = 0),
            out(id = 2, day = 5, amount = 9_999, fee = 0, month = 7),
            out(id = 3, day = 5, amount = 8_888, fee = 0, month = 9),
        )
        assertEquals(1_000L, summarise(rows, august, accra).moneyOut)
        assertEquals(1, summarise(rows, august, accra).transactionCount)
    }

    /** Review-queue placeholders are all-zero rows that exist to be looked at, not counted. */
    @Test
    fun `unparsed rows never reach a total`() {
        val rows = listOf(
            out(id = 1, day = 5, amount = 1_000, fee = 0),
            out(id = 2, day = 5, amount = 5_000, fee = 0, ok = false),
        )
        val s = summarise(rows, august, accra)
        assertEquals(1_000L, s.moneyOut)
        assertEquals(1, s.transactionCount)
    }

    @Test
    fun `categories are ranked biggest first and shares sum to one`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 1_000, fee = 0, label = "Transport"),
            out(id = 2, day = 3, amount = 6_000, fee = 0, label = "Food"),
            out(id = 3, day = 4, amount = 3_000, fee = 0, label = "Data"),
        )
        val s = summarise(rows, august, accra)

        assertEquals(listOf("Food", "Data", "Transport"), s.slices.map { it.label })
        // 6000 / 10000 = 0.6
        assertEquals(0.6f, s.slices[0].share, 0.0001f)
        assertEquals(1f, s.slices.sumOf { it.share.toDouble() }.toFloat(), 0.0001f)
    }

    @Test
    fun `unlabelled spending is its own slice, not dropped`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 1_000, fee = 0, label = "Food"),
            out(id = 2, day = 3, amount = 4_000, fee = 0, label = null),
        )
        val s = summarise(rows, august, accra)
        assertEquals(5_000L, s.moneyOut)
        assertEquals(UNCATEGORISED, s.slices[0].label)
        assertEquals(4_000L, s.slices[0].amount)
    }

    @Test
    fun `against last month, per category`() {
        val rows = listOf(
            // July: Food 17300
            out(id = 1, day = 10, amount = 17_300, fee = 0, label = "Food", month = 7),
            // August: Food 24000 → up 6700, which is +38.7% → rounds to 39
            out(id = 2, day = 10, amount = 24_000, fee = 0, label = "Food"),
        )
        val food = summarise(rows, august, accra).slices.first { it.label == "Food" }

        assertEquals(17_300L, food.previousAmount)
        assertEquals(6_700L, food.change)
        assertEquals(39, food.changePercent)
    }

    /**
     * ⚠ "Up from nothing" is not a percentage. Rendering it as 100% or ∞ would be inventing
     * a number, which is the one thing this app must not do.
     */
    @Test
    fun `a category that did not exist last month has no percentage`() {
        val rows = listOf(out(id = 1, day = 10, amount = 5_000, fee = 0, label = "Rent"))
        val rent = summarise(rows, august, accra).slices.first()

        assertNull("absent last month is not zero", rent.previousAmount)
        assertNull(rent.change)
        assertNull(rent.changePercent)
    }

    /**
     * The callout ranks by absolute pesewas, not percent: a category that went GHS 2 → GHS 4
     * is up 100% and means nothing next to Food up GHS 67.
     */
    @Test
    fun `the biggest change is the biggest in money, not in percent`() {
        val rows = listOf(
            out(id = 1, day = 1, amount = 200, fee = 0, label = "Printing", month = 7),
            out(id = 2, day = 1, amount = 400, fee = 0, label = "Printing"), // +200, +100%
            out(id = 3, day = 2, amount = 17_300, fee = 0, label = "Food", month = 7),
            out(id = 4, day = 2, amount = 24_000, fee = 0, label = "Food"), // +6700, +39%
        )
        assertEquals("Food", summarise(rows, august, accra).biggestChange?.label)
    }

    /**
     * At ~45 transactions a month one purchase can swing a small category 200–300%. The
     * amount and share are still reported; only the misleading ratio is withheld.
     */
    @Test
    fun `a percentage is withheld when last month's base was too small to mean anything`() {
        val rows = listOf(
            // GHS 3.00 last month — one purchase away from any percentage at all.
            out(id = 1, day = 10, amount = 300, fee = 0, label = "Printing", month = 7),
            // GHS 12.00 this month. Technically +300%, and technically meaningless.
            out(id = 2, day = 10, amount = 1_200, fee = 0, label = "Printing"),
        )
        val printing = summarise(rows, august, accra).slices.first { it.label == "Printing" }

        assertNull("300% off a GHS 3 base is noise, not a finding", printing.changePercent)
        // Nothing is hidden — the money is still reported in full.
        assertEquals(1_200L, printing.amount)
        assertEquals(900L, printing.change)
    }

    /**
     * If two categories moved by similar amounts there is no single story, and asserting
     * one would be the report inventing a finding.
     */
    @Test
    fun `no callout when two categories moved by similar amounts`() {
        val rows = listOf(
            out(id = 1, day = 1, amount = 10_000, fee = 0, label = "Food", month = 7),
            out(id = 2, day = 1, amount = 16_000, fee = 0, label = "Food"), // +6000
            out(id = 3, day = 2, amount = 10_000, fee = 0, label = "Data", month = 7),
            out(id = 4, day = 2, amount = 15_500, fee = 0, label = "Data"), // +5500, too close
        )
        assertNull(summarise(rows, august, accra).biggestChange)
    }

    @Test
    fun `a clear standout still gets its sentence`() {
        val rows = listOf(
            out(id = 1, day = 1, amount = 10_000, fee = 0, label = "Food", month = 7),
            out(id = 2, day = 1, amount = 26_000, fee = 0, label = "Food"), // +16000
            out(id = 3, day = 2, amount = 10_000, fee = 0, label = "Data", month = 7),
            out(id = 4, day = 2, amount = 11_000, fee = 0, label = "Data"), // +1000
        )
        assertEquals("Food", summarise(rows, august, accra).biggestChange?.label)
    }

    /**
     * ⚠ Caught on the real device on 2026-08-31, where nothing was labelled: the screen
     * announced "Uncategorised went down GHS 2402.00 this month. That's your biggest
     * change." Every figure in it was correct and it said nothing — it only means less
     * money moved. Uncategorised is an absence of information, not a category.
     */
    @Test
    fun `uncategorised is never reported as the biggest change`() {
        val rows = listOf(
            out(id = 1, day = 1, amount = 410_730, fee = 0, label = null, month = 7),
            out(id = 2, day = 1, amount = 170_530, fee = 0, label = null), // moved -240200
            out(id = 3, day = 2, amount = 10_000, fee = 0, label = "Food", month = 7),
            out(id = 4, day = 2, amount = 13_000, fee = 0, label = "Food"), // moved +3000
        )
        // Food wins despite being ~80x smaller, because Uncategorised cannot be the story.
        assertEquals("Food", summarise(rows, august, accra).biggestChange?.label)
    }

    @Test
    fun `with nothing labelled there is no story at all`() {
        val rows = listOf(
            out(id = 1, day = 1, amount = 410_730, fee = 0, label = null, month = 7),
            out(id = 2, day = 1, amount = 170_530, fee = 0, label = null),
        )
        val s = summarise(rows, august, accra)
        assertNull(s.biggestChange)
        assertTrue("the breakdown must not be drawn", s.tooLittleLabelledToBreakDown)
    }

    @Test
    fun `a well-labelled month does draw its breakdown`() {
        val rows = listOf(
            out(id = 1, day = 1, amount = 9_000, fee = 0, label = "Food"),
            out(id = 2, day = 2, amount = 1_000, fee = 0, label = null), // 10% unlabelled
        )
        assertFalse(summarise(rows, august, accra).tooLittleLabelledToBreakDown)
    }

    @Test
    fun `a first month has nothing to compare against`() {
        val rows = listOf(out(id = 1, day = 5, amount = 1_000, fee = 0, label = "Food"))
        val s = summarise(rows, august, accra)
        assertFalse(s.hasPrevious)
        assertNull(s.biggestChange)
    }

    /** The honesty note: money this report genuinely cannot explain. */
    @Test
    fun `unlabelled cash-outs are totalled separately`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 20_000, fee = 0, shape = Shape.CASH_OUT, label = null),
            // Labelled, so it IS explained and must not appear in the note.
            out(id = 2, day = 3, amount = 5_000, fee = 0, shape = Shape.CASH_OUT, label = "Food"),
            // Not a cash-out.
            out(id = 3, day = 4, amount = 1_000, fee = 0, label = null),
        )
        assertEquals(20_000L, summarise(rows, august, accra).unlabelledCashOut)
    }

    @Test
    fun `an empty month says so rather than dividing by zero`() {
        val s = summarise(emptyList(), august, accra)
        assertTrue(s.isEmpty)
        assertEquals(0L, s.moneyOut)
        assertEquals(0L, s.net)
        assertNull(s.closingBalance)
        assertTrue(s.slices.isEmpty())
    }

    // ---- helpers ----

    // ------------------------------------------------ M5: like-for-like while running

    /** Food: GHS 10 on 3 July and GHS 50 on 20 July; GHS 15 on 2 August. */
    private val julyAndEarlyAugust = listOf(
        out(1, 3, 1_000, 0, label = "Food", month = 7),
        out(2, 20, 5_000, 0, label = "Food", month = 7),
        out(3, 2, 1_500, 0, label = "Food"),
    )

    @Test
    fun `M5 - a month still running is compared with the same days of the last one`() {
        // Today is 6 August, so August is compared with 1-6 July: only the GHS 10 on the
        // 3rd. Against the whole of July (GHS 60) it would have looked like a GHS 45 saving.
        val s = summarise(julyAndEarlyAugust, august, accra, today = LocalDate.of(2026, 8, 6))
        val food = s.slices.single { it.label == "Food" }
        assertEquals(1_000L, food.previousAmount)
        assertEquals(500L, food.change) // 1,500 - 1,000, by hand
        assertTrue(s.comparedPartly)
        assertEquals("1–6 Jul", s.comparedTo?.days)
    }

    @Test
    fun `M5 - a finished month is still compared with the whole month before`() {
        val s = summarise(julyAndEarlyAugust, august, accra, today = LocalDate.of(2026, 9, 10))
        assertEquals(6_000L, s.slices.single { it.label == "Food" }.previousAmount)
        assertFalse(s.comparedPartly)
    }

    @Test
    fun `M5 - nothing in the matching days means nothing to compare`() {
        // Only the 20 July payment: outside 1-6 July, so there is no like-for-like base.
        val rows = listOf(
            out(2, 20, 5_000, 0, label = "Food", month = 7),
            out(3, 2, 1_500, 0, label = "Food"),
        )
        val s = summarise(rows, august, accra, today = LocalDate.of(2026, 8, 6))
        assertFalse(s.hasPrevious)
        assertNull(s.slices.single().previousAmount)
    }

    // ---------------------------------------------------------------- R1: year and custom

    @Test
    fun `R1 - a year report adds up the whole year and compares with the same dates last year`() {
        val rows = listOf(
            out(id = 1, day = 10, amount = 1_000, fee = 0, month = 2),   // Feb 2026
            out(id = 2, day = 3, amount = 2_000, fee = 50, month = 8),   // Aug 2026 → 2050
            // 2025: 7 Aug counts (before 15 Aug), 20 Aug does not (after "today" a year ago).
            row(1_001, 7, 8, Direction.OUT, 500, 0, null, null, Shape.PAYMENT_MADE, null, true)
                .copy(occurredAt = millis(2025, 8, 7)),
            row(1_002, 20, 8, Direction.OUT, 900, 0, null, null, Shape.PAYMENT_MADE, null, true)
                .copy(occurredAt = millis(2025, 8, 20)),
        )
        val today = LocalDate.of(2026, 8, 15)
        val s = summarise(rows, Period.yearOf(today), accra, today)
        // 1000 + 2050 = 3050
        assertEquals(3_050L, s.moneyOut)
        assertEquals(LocalDate.of(2025, 8, 16), s.comparedTo!!.endExclusive)
        assertTrue(s.comparedPartly)
        // Twelve bars, February holds 1000 and August 2050.
        assertEquals(12, s.buckets.size)
        assertEquals(1_000L, s.buckets[1].amount)
        assertEquals(2_050L, s.buckets[7].amount)
        // The pale August bar is last year's whole August: 500 + 900.
        assertEquals(1_400L, s.buckets[7].previous)
    }

    @Test
    fun `R1 - a custom range counts both of its end days and nothing outside them`() {
        val rows = listOf(
            out(id = 1, day = 31, amount = 111, fee = 0, month = 7),  // the day before
            out(id = 2, day = 1, amount = 1_000, fee = 0),            // first day, counted
            out(id = 3, day = 6, amount = 2_000, fee = 0),            // last day, counted
            out(id = 4, day = 7, amount = 999, fee = 0),              // the day after
        )
        val range = Period.custom(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 6))
        val s = summarise(rows, range, accra, LocalDate.of(2026, 9, 1))
        // 1000 + 2000 = 3000
        assertEquals(3_000L, s.moneyOut)
        // Six days, so six daily bars.
        assertEquals(6, s.buckets.size)
        // Compared with the six days before: 27–31 Jul holds the 111.
        assertEquals(LocalDate.of(2026, 7, 26), s.comparedTo!!.start)
        assertTrue(s.hasPrevious)
    }

    // ---------------------------------------------------------------- R2: what a bar says

    @Test
    fun `R2 - each bar carries its money in as well as its money out`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 1_000, fee = 50),     // week 1–7: 1050 out
            income(id = 2, day = 3, amount = 5_000, balance = null), // week 1–7: 5000 in
            income(id = 3, day = 9, amount = 700, balance = null),   // week 8–14: 700 in
        )
        val b = summarise(rows, august, accra, LocalDate.of(2026, 9, 10)).buckets
        assertEquals(1_050L, b[0].amount)
        assertEquals(5_000L, b[0].moneyIn)
        assertEquals(0L, b[1].amount)
        assertEquals(700L, b[1].moneyIn)
        // The bars still add up to the headline.
        assertEquals(5_700L, b.sumOf { it.moneyIn })
    }

    @Test
    fun `R2 - only the bar containing today is so far`() {
        val today = LocalDate.of(2026, 8, 10) // inside 8–14 Aug
        val b = summarise(listOf(out(1, 2, 100, 0)), august, accra, today).buckets
        assertEquals(listOf(false, true, false, false, false), b.map { it.inProgress })
        // A finished month has no running bar at all.
        assertTrue(summarise(listOf(out(1, 2, 100, 0)), august, accra, LocalDate.of(2026, 9, 2))
            .buckets.none { it.inProgress })
    }

    /**
     * ⚠ M5 inside the bar. On 10 Aug the week 8–14 Aug has three days in it, so its readout
     * compares with 8–10 Jul, not all of 8–14 Jul. The pale bar keeps the whole week.
     */
    @Test
    fun `R2 - the running bar is compared with the same days of its slot last period`() {
        val rows = listOf(
            out(id = 1, day = 9, amount = 300, fee = 0, month = 7),   // inside 8–10 Jul
            out(id = 2, day = 13, amount = 900, fee = 0, month = 7),  // 11–14 Jul: whole week only
            out(id = 3, day = 9, amount = 500, fee = 0),              // this week so far
        )
        val bar = summarise(rows, august, accra, LocalDate.of(2026, 8, 10)).buckets[1]
        // 300 + 900 = 1200 for the pale bar, 300 for the comparison.
        assertEquals(1_200L, bar.previous)
        assertEquals(300L, bar.compareTo)
        assertEquals("8–10 Jul", bar.compareTitle)
        assertTrue(bar.comparePartly)
        // 500 − 300 = +200
        assertEquals(200L, bar.change)
    }

    @Test
    fun `R2 - a finished bar is compared with its whole slot`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 400, fee = 0, month = 7),
            out(id = 2, day = 3, amount = 1_000, fee = 0),
        )
        val bar = summarise(rows, august, accra, LocalDate.of(2026, 9, 2)).buckets[0]
        assertEquals(400L, bar.compareTo)
        assertEquals("1–7 Jul", bar.compareTitle)
        assertEquals(600L, bar.change)
    }

    /** Before the first MoMo text there is nothing to compare with — not a zero. */
    @Test
    fun `R2 - with nothing on record before, a bar has no change at all`() {
        val bar = summarise(listOf(out(1, 3, 1_000, 0)), august, accra, LocalDate.of(2026, 9, 2))
            .buckets[0]
        assertNull(bar.compareTitle)
        assertNull(bar.change)
    }

    // ---------------------------------------------------------------- R3: detail sections

    @Test
    fun `R3 - fees and tax are summed exactly, and an unstated tax is counted, not zeroed`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 1_000, fee = 50, tax = 10),
            out(id = 2, day = 3, amount = 2_000, fee = 75, tax = null), // MTN wrote "-"
            out(id = 3, day = 4, amount = 500, fee = 0, tax = 0),
            income(id = 4, day = 5, amount = 9_000, balance = null),
        )
        val s = summarise(rows, august, accra)
        // 50 + 75 + 0 = 125 fees; 10 + 0 = 10 tax
        assertEquals(125L, s.feesPaid)
        assertEquals(10L, s.taxPaid)
        // Row 2 only. Row 3 said 0, which is a statement; row 4 is money in.
        assertEquals(1, s.taxUnstated)
    }

    @Test
    fun `R3 - payees group by name, ignoring case and spacing, biggest first`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 1_000, fee = 50).copy(counterparty = "KFC OSU"),
            out(id = 2, day = 9, amount = 2_000, fee = 0).copy(counterparty = "kfc  osu "),
            out(id = 3, day = 4, amount = 4_000, fee = 0).copy(counterparty = "SPORTYBET"),
            // A different branch stays a different payee: no guessing.
            out(id = 4, day = 5, amount = 100, fee = 0).copy(counterparty = "KFC ACCRA MALL"),
            // Money back from SportyBet is shown beside it, not netted off.
            income(id = 5, day = 6, amount = 1_500, balance = null).copy(counterparty = "SPORTYBET"),
            // Someone who only ever sent money in is not a payee.
            income(id = 6, day = 7, amount = 9_999, balance = null).copy(counterparty = "AUNTIE AMA"),
        )
        val p = summarise(rows, august, accra).payees
        assertEquals(listOf("SPORTYBET", "KFC OSU", "KFC ACCRA MALL"), p.map { it.key })
        assertEquals(4_000L, p[0].moneyOut)
        assertEquals(1_500L, p[0].moneyIn)
        // 1000 + 50 fee + 2000 = 3050, two payments, named as MTN wrote it last.
        assertEquals(3_050L, p[1].moneyOut)
        assertEquals(2, p[1].payments)
        assertEquals("kfc  osu", p[1].name)
    }

    @Test
    fun `R3 - the full list is every row in the period, newest first`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 100, fee = 0),
            out(id = 2, day = 20, amount = 100, fee = 0),
            out(id = 3, day = 9, amount = 100, fee = 0),
            out(id = 4, day = 9, amount = 100, fee = 0, month = 7),
        )
        assertEquals(listOf(2L, 3L, 1L), summarise(rows, august, accra).rows.map { it.id })
    }

    // ---------------------------------------------------------------- R4: balance line

    @Test
    fun `R4 - the balance line starts from the last balance before the period`() {
        val rows = listOf(
            income(id = 1, day = 28, amount = 100, balance = 5_000, month = 7),
            income(id = 2, day = 30, amount = 100, balance = 6_000, month = 7), // the opening
            income(id = 3, day = 4, amount = 100, balance = 6_100),
            out(id = 4, day = 2, amount = 300, fee = 0).copy(balanceAfter = 5_700),
        )
        val line = summarise(rows, august, accra).balanceLine
        assertEquals(listOf(6_000L, 5_700L, 6_100L), line.map { it.balance }) // oldest first
        assertTrue(line[0].opening)
        assertEquals(
            august.start.atStartOfDay(accra).toInstant().toEpochMilli(),
            line[0].at,
        )
        assertFalse(line[1].opening)
    }

    @Test
    fun `R4 - only printed balances are drawn, and a gap is marked as a jump`() {
        val rows = listOf(
            out(id = 1, day = 2, amount = 300, fee = 0).copy(balanceAfter = 5_000),
            out(id = 2, day = 3, amount = 300, fee = 0), // no balance printed: skipped
            out(id = 3, day = 5, amount = 300, fee = 0)
                .copy(balanceAfter = 9_000, reconciled = Reconciled.GAP),
        )
        val line = summarise(rows, august, accra).balanceLine
        assertEquals(listOf(5_000L, 9_000L), line.map { it.balance })
        assertEquals(listOf(false, true), line.map { it.jump })
        // Nothing before August, so no opening point is invented.
        assertTrue(line.none { it.opening })
    }

    // ---------------------------------------------------------------- R5 past reports

    @Test
    fun `R5 - lists only months, years and named semesters that have transactions, newest first`() {
        val rows = listOf(
            out(id = 1, day = 3, amount = 1_000, fee = 50, month = 8),
            out(id = 2, day = 9, amount = 2_000, fee = 0, month = 8),
            out(id = 3, day = 1, amount = 500, fee = 0, month = 10), // September is empty
            income(id = 4, day = 2, amount = 9_000, balance = null, month = 10),
            out(id = 5, day = 1, amount = 1, fee = 0, month = 11, ok = false), // review queue only
        )
        val first = Period.namedSemester("First semester", LocalDate.of(2026, 8, 1), LocalDate.of(2026, 9, 1))
        val empty = Period.namedSemester("Vacation", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 10, 1))
        val list = pastReports(rows, listOf(first, empty), accra, today = LocalDate.of(2026, 10, 20))

        assertEquals(listOf("October 2026", "August 2026"), list.months.map { it.period.label })
        assertEquals(listOf("2026"), list.years.map { it.period.label })
        assertEquals(listOf("First semester"), list.semesters.map { it.period.label })
        // August: 1,000 + 50 fee + 2,000, two transactions; October counts the income row too.
        assertEquals(3_050L, list.months[1].moneyOut)
        assertEquals(2, list.months[1].transactions)
        assertEquals(2, list.months[0].transactions)
        assertEquals(500L, list.months[0].moneyOut)
        // The year's total is the same sum the report would show.
        assertEquals(3_550L, list.years[0].moneyOut)
        assertEquals(4, list.years[0].transactions)
    }

    @Test
    fun `R5 - each figure in the list is exactly the report it opens`() {
        val rows = listOf(
            out(id = 1, day = 3, amount = 1_000, fee = 50, tax = 10),
            out(id = 2, day = 20, amount = 700, fee = 0),
        )
        val list = pastReports(rows, emptyList(), accra, today = LocalDate.of(2026, 12, 6))
        val entry = list.months.single()
        assertEquals(summarise(rows, entry.period, accra).moneyOut, entry.moneyOut)
        assertFalse(entry.running) // August, seen from December
    }

    @Test
    fun `R5 - the stretch that is still running is marked so far, and an empty ledger lists nothing`() {
        val rows = listOf(out(id = 1, day = 3, amount = 1_000, fee = 0))
        val list = pastReports(rows, emptyList(), accra, today = LocalDate.of(2026, 8, 10))
        assertTrue(list.months.single().running)
        assertTrue(list.years.single().running)
        assertTrue(pastReports(emptyList(), emptyList(), accra).isEmpty)
    }

    private fun millis(y: Int, m: Int, d: Int): Long =
        LocalDateTime.of(y, m, d, 12, 0).atZone(accra).toInstant().toEpochMilli()

    private fun out(
        id: Long,
        day: Int,
        amount: Long,
        fee: Long,
        tax: Long? = null,
        label: String? = null,
        shape: Shape = Shape.PAYMENT_MADE,
        month: Int = 8,
        ok: Boolean = true,
    ) = row(id, day, month, Direction.OUT, amount, fee, tax, label, shape, null, ok)

    private fun income(id: Long, day: Int, amount: Long, balance: Long?, month: Int = 8) =
        row(id, day, month, Direction.IN, amount, 0, null, null, Shape.PAYMENT_RECEIVED, balance, true)

    // ---------------------------------------------------------------- remembered money
    //
    // ⚠ **The only figures in this app that no message proves.** Mutalib chose on 2026-09-03
    // to let an explained gap count toward a category, on the condition that it is marked
    // rather than folded in silently. These tests hold him to both halves of that: the money
    // must arrive in the total, AND `fromBalance` must say how much of it is remembered.

    /**
     * A row flagged as a gap where [amount] pesewas LEFT with no message, and where it was filed.
     *
     * ⚠ Stored NEGATIVE since review S4 (2026-12-06): `gapAmount` is signed, and money that
     * left is a balance lower than expected. The four tests below kept their meaning; only
     * this helper learned the sign.
     */
    private fun gap(id: Long, day: Int, amount: Long, category: String?, month: Int = 8) =
        row(id, day, month, Direction.OUT, 0, 0, null, null, Shape.PAYMENT_MADE, null, true)
            .copy(
                reconciled = Reconciled.GAP,
                gapAmount = -amount,
                gapCategory = category,
            )

    /** A gap where [amount] pesewas ARRIVED with no message: the balance is higher. */
    private fun arrivedGap(id: Long, day: Int, amount: Long, category: String?) =
        gap(id, day, 0, category).copy(gapAmount = amount)

    @Test
    fun `S4 - money that arrived with no message is never counted as spending`() {
        // Even filed under a spending category, a positive gap must not reach moneyOut or a
        // slice: it is a missed "received" text or a refund, not a purchase.
        val s = summarise(
            listOf(
                out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"),
                arrivedGap(2, 5, 900, "Food"),
            ),
            august, accra,
        )
        assertEquals(2000L, s.moneyOut)
        assertEquals(0L, s.fromBalance)
        assertEquals(2000L, s.slices.single { it.label == "Food" }.amount)
    }

    @Test
    fun `an explained gap counts toward its category and is marked as remembered`() {
        // Measured: GHS 20.00 Food. Remembered: GHS 5.00 filed under Food.
        // Food should read 2000 + 500 = 2500, of which 500 is from the balance.
        val s = summarise(
            listOf(out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"), gap(2, 5, 500, "Food")),
            august, accra,
        )
        val food = s.slices.single { it.label == "Food" }
        assertEquals(2500L, food.amount)
        assertEquals(500L, food.fromBalance)
        assertTrue(food.hasRemembered)
        assertEquals(2500L, s.moneyOut)
        assertEquals(500L, s.fromBalance)
    }

    /**
     * ⚠ A gap nobody has filed must change nothing at all — the behaviour before this feature
     * existed, and the state almost every gap will be in.
     */
    @Test
    fun `an unexplained gap stays out of every total`() {
        val s = summarise(
            listOf(out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"), gap(2, 5, 500, null)),
            august, accra,
        )
        assertEquals(2000L, s.moneyOut)
        assertEquals(0L, s.fromBalance)
        assertEquals(0L, s.slices.single { it.label == "Food" }.fromBalance)
    }

    /**
     * ⚠ **A category whose only spending is a remembered gap still has to appear.** Filing
     * money under a heading that is then missing from the screen is worse than not filing it:
     * the money looks lost twice.
     */
    @Test
    fun `a category with only remembered money still appears`() {
        val s = summarise(
            listOf(out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"), gap(2, 5, 700, "Transport")),
            august, accra,
        )
        val transport = s.slices.single { it.label == "Transport" }
        assertEquals(700L, transport.amount)
        assertEquals(700L, transport.fromBalance)
        // 2000 + 700 = 2700, so Transport is 700/2700 of the month.
        assertEquals(700f / 2700f, transport.share, 0.0001f)
    }

    /**
     * ⚠ Guards the DAO's promise from the other side: a gap with a category but no amount is
     * an in-between state that reconciliation has not filled in yet, and it must not be read
     * as GHS 0.00 of spending.
     */
    @Test
    fun `a gap with no amount yet contributes nothing`() {
        val s = summarise(
            listOf(out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"), gap(2, 5, 0, "Food")),
            august, accra,
        )
        assertEquals(2000L, s.moneyOut)
        assertEquals(0L, s.fromBalance)
    }

    // ------------------------------------- the monthly report's honesty (2026-12-06)

    @Test
    fun `an unlabelled ordinary payment is counted as unlabelled, not only cash-outs`() {
        // The note said "Every cedi this month is accounted for" under "73% has no category",
        // because it only ever looked at cash-outs.
        val s = summarise(
            listOf(
                out(id = 1, day = 3, amount = 2000, fee = 0, label = null),
                out(id = 2, day = 4, amount = 500, fee = 0, label = "Food"),
            ),
            august, accra,
        )
        assertEquals(0L, s.unlabelledCashOut)
        assertEquals(2000L, s.unlabelledOut)
    }

    @Test
    fun `money that left with no message and was never filed is named, not hidden`() {
        val s = summarise(
            listOf(out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"), gap(2, 5, 700, null)),
            august, accra,
        )
        assertEquals(700L, s.unexplainedGapOut)
        assertEquals(2000L, s.moneyOut)
    }

    @Test
    fun `the bars add up to the total, remembered money included`() {
        val s = summarise(
            listOf(out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"), gap(2, 5, 700, "Food")),
            august, accra,
        )
        assertEquals(s.moneyOut, s.buckets.sumOf { it.amount })
    }

    @Test
    fun `last month's remembered money is in the comparison too`() {
        val s = summarise(
            listOf(
                out(id = 1, day = 3, amount = 2000, fee = 0, label = "Food"),
                gap(2, 10, 700, "Food", month = 7),
                out(id = 3, day = 12, amount = 300, fee = 0, label = "Food", month = 7),
            ),
            august, accra,
        )
        assertEquals(1000L, s.slices.single { it.label == "Food" }.previousAmount)
    }

    private fun row(
        id: Long,
        day: Int,
        month: Int,
        dir: Direction,
        amount: Long,
        fee: Long,
        tax: Long?,
        label: String?,
        shape: Shape,
        balance: Long?,
        ok: Boolean,
    ) = TransactionEntity(
        id = id,
        txId = "tx$id",
        // Midday, so no plausible zone shift can move a row into a neighbouring month and
        // make these tests fail for a reason that has nothing to do with the arithmetic.
        occurredAt = LocalDateTime.of(2026, month, day, 12, 0)
            .atZone(accra).toInstant().toEpochMilli(),
        direction = dir,
        shape = shape,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = "test",
        reference = null,
        balanceAfter = balance,
        label = label,
        rawBody = "",
        parsedOk = ok,
    )
}
