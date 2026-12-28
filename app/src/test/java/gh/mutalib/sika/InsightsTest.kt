package gh.mutalib.sika

import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.ledger.Insights.Kind
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PeriodMode
import gh.mutalib.sika.ledger.PeriodSummary
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * PLAN N1: every insight sentence, and the edges the brief named — the first month ever, zero
 * spend, a period still running, a category that went to zero, a category new this period, and
 * tiny amounts. Every figure is worked by hand in the comment beside it.
 *
 * "Today" is Monday 7 December 2026, so December is running and is compared with 1–7 November
 * (review M5), and November is finished and is compared with the whole of October.
 */
class InsightsTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 7)
    private val december = Period.monthOf(today)
    private val november = Period.monthOf(LocalDate.of(2026, 11, 1))

    private var nextId = 1L

    private fun at(month: Int, day: Int, year: Int = 2026) =
        LocalDateTime.of(year, month, day, 12, 0).atZone(accra).toInstant().toEpochMilli()

    private fun pay(
        amount: Long,
        month: Int,
        day: Int,
        label: String? = "Food",
        fee: Long = 0,
        tax: Long? = 0,
        direction: Direction = Direction.OUT,
        gap: Long? = null,
        gapCategory: String? = null,
    ): TransactionEntity {
        val id = nextId++
        return TransactionEntity(
            id = id,
            txId = "N1-$id",
            occurredAt = at(month, day),
            direction = direction,
            shape = if (direction == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
            amount = amount,
            fee = fee,
            tax = tax,
            counterparty = "SHOP $id",
            reference = null,
            balanceAfter = null,
            label = label,
            labelSource = if (label == null) LabelSource.NONE else LabelSource.MANUAL,
            rawBody = "",
            reconciled = if (gap != null) Reconciled.GAP else Reconciled.UNCHECKED,
            gapAmount = gap,
            gapCategory = gapCategory,
        )
    }

    private fun income(amount: Long, month: Int, day: Int) =
        pay(amount, month, day, label = null, direction = Direction.IN)

    private fun dec(rows: List<TransactionEntity>, on: LocalDate = today, items: Map<Long, List<ItemEntity>> = emptyMap()) =
        summarise(rows, december, accra, on, items)

    private fun kinds(s: PeriodSummary, on: LocalDate = today) = Insights.of(s, on).map { it.kind }

    // ------------------------------------------------------------------ TOTAL

    @Test
    fun `a running month is compared with the same days last month, and says so far`() {
        // 1–7 Nov: 100.00 + 100.00 = 200.00. The 20 Nov payment is outside the window.
        // December so far: 230.00. (230 − 200) / 200 = 15%.
        val rows = listOf(
            pay(10_000, 11, 3), pay(10_000, 11, 5, "Transport"), pay(50_000, 11, 20),
            pay(23_000, 12, 2),
        )
        assertEquals(
            "You've spent GHS 230.00 so far this month, 15% more than the same days last month " +
                "(1–7 Nov: GHS 200.00).",
            Insights.total(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a finished month is compared with the whole of the month before, with no so far`() {
        // November: 100 + 100 + 500 = 700.00. October: 750.00. (700 − 750) / 750 = −6.67% → 7% less.
        val rows = listOf(
            pay(75_000, 10, 10),
            pay(10_000, 11, 3), pay(10_000, 11, 5, "Transport"), pay(50_000, 11, 20),
        )
        assertEquals(
            "You spent GHS 700.00 in November 2026, 7% less than last month (1–31 Oct: GHS 750.00).",
            Insights.total(summarise(rows, november, accra, today), today)?.text,
        )
    }

    @Test
    fun `the first month ever compares with nothing, and the pace still shows`() {
        // Nothing before December, so no comparison sentence of any kind.
        val rows = listOf(pay(23_000, 12, 2), pay(5_000, 12, 3, "Printing"))
        assertEquals(listOf(Kind.PACE), kinds(dec(rows)))
    }

    @Test
    fun `zero spend this month against spending last month is said plainly`() {
        // Only money in this December; 1–7 Nov spent 120.00.
        val rows = listOf(pay(12_000, 11, 2), income(50_000, 12, 1))
        assertEquals(
            "Nothing spent so far this month, against GHS 120.00 in the same days last month (1–7 Nov).",
            Insights.total(dec(rows), today)?.text,
        )
        // No pace on nothing.
        assertNull(Insights.pace(dec(rows), today))
    }

    @Test
    fun `nothing spent on either side says nothing at all`() {
        val rows = listOf(income(10_000, 11, 2), income(50_000, 12, 1))
        assertEquals(emptyList<Insights.Insight>(), Insights.of(dec(rows), today))
    }

    @Test
    fun `a window with only money in is nothing spent, not a percentage`() {
        val rows = listOf(income(10_000, 11, 3), pay(23_000, 12, 2))
        assertEquals(
            "You've spent GHS 230.00 so far this month, and nothing in the same days last month (1–7 Nov).",
            Insights.total(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a tiny base gets both amounts and no percentage`() {
        // 1–7 Nov spent 12.00, under the GHS 20 floor: "+1817%" would be true and useless.
        val rows = listOf(pay(1_200, 11, 2), pay(23_000, 12, 2))
        assertEquals(
            "You've spent GHS 230.00 so far this month, against GHS 12.00 in the same days last month (1–7 Nov).",
            Insights.total(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a change that rounds to nothing is about the same`() {
        // (100.40 − 100.00) / 100.00 = 0.4% → 0.
        val rows = listOf(pay(10_000, 11, 2), pay(10_040, 12, 2))
        assertEquals(
            "You've spent GHS 100.40 so far this month, about the same as the same days last month " +
                "(1–7 Nov: GHS 100.00).",
            Insights.total(dec(rows), today)?.text,
        )
    }

    @Test
    fun `the total is the report's own, splits fees and tax included and money in left out`() {
        // One payment of 100.00 + 1.00 fee + 0.50 tax = 101.50, split Food 61.50 / Transport 40.00
        // (the fee and tax ride with the first item). 500.00 in is not spending.
        // 1–7 Nov: Food 50.00. (101.50 − 50) / 50 = 103%.
        val split = pay(10_000, 12, 2, fee = 100, tax = 50)
        val rows = listOf(pay(5_000, 11, 2), split, income(50_000, 12, 3))
        val items = mapOf(split.id to listOf(ItemEntity(transactionId = split.id, position = 1, label = "Transport", amount = 4_000)))
        val s = dec(rows, items = items)
        assertEquals(10_150L, s.moneyOut)
        assertEquals(
            "You've spent GHS 101.50 so far this month, 103% more than the same days last month " +
                "(1–7 Nov: GHS 50.00).",
            Insights.total(s, today)?.text,
        )
        // Transport exists only as an item, and is new against a window with real spending.
        assertEquals(
            "Transport: GHS 40.00 so far this month, and nothing in the same days last month (1–7 Nov).",
            Insights.newCategory(s, today)?.text,
        )
    }

    @Test
    fun `remembered gap money is counted, as the report counts it, and marked`() {
        // A Food payment of 72.50 that also caught a 15.00 gap filed under Food: 87.50 spent.
        // 1–7 Nov: 200.00. (87.50 − 200) / 200 = −56.25% → 56% less.
        val rows = listOf(pay(20_000, 11, 2), pay(7_250, 12, 2, gap = -1_500, gapCategory = "Food"))
        assertEquals(
            "You've spent GHS 87.50 so far this month, 56% less than the same days last month " +
                "(1–7 Nov: GHS 200.00). GHS 15.00 of it had no message from MTN.",
            Insights.total(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a running week names the days it is compared with`() {
        // Week of Mon 7 Dec, on its first day: compared with Mon 30 Nov only. 120 vs 100 = 20%.
        val week = Period.weekOf(today)
        val rows = listOf(pay(10_000, 11, 30), pay(12_000, 12, 7))
        assertEquals(
            "You've spent GHS 120.00 so far this week, 20% more than the same days last week " +
                "(30 Nov: GHS 100.00).",
            Insights.total(summarise(rows, week, accra, today), today)?.text,
        )
    }

    @Test
    fun `a custom range is compared with the days just before it, named by their dates`() {
        // 24–30 Nov: 150.00. The 7 days before, 17–23 Nov: 100.00. +50%.
        val range = Period.custom(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 30))
        val rows = listOf(pay(10_000, 11, 18), pay(15_000, 11, 25))
        assertEquals(
            "You spent GHS 150.00 in 24–30 Nov, 50% more than 17–23 Nov (GHS 100.00).",
            Insights.total(summarise(rows, range, accra, today), today)?.text,
        )
    }

    @Test
    fun `all time has nothing before it and gets no comparison`() {
        val all = Period(PeriodMode.ALL, LocalDate.of(2026, 11, 1), today.plusDays(1))
        val rows = listOf(pay(10_000, 11, 3), pay(23_000, 12, 2))
        assertNull(Insights.total(summarise(rows, all, accra, today), today))
        assertEquals(emptyList<Insights.Insight>(), Insights.of(summarise(rows, all, accra, today), today))
    }

    // ------------------------------------------------------------------ PACE

    @Test
    fun `the pace gives the average and the days, and multiplies out to the month`() {
        // 230.00 over 7 days = 32.857… → GHS 32.86 a day. × 31 days = GHS 1018.66. 31 − 7 = 24 left.
        val rows = listOf(pay(23_000, 12, 2))
        assertEquals(
            "24 days of December to go. At this pace (GHS 32.86 a day over the first 7 days), " +
                "December would come to about GHS 1018.66.",
            Insights.pace(dec(rows), today)?.text,
        )
    }

    @Test
    fun `no pace before a week of the month has passed`() {
        val rows = listOf(pay(23_000, 12, 2))
        val sixth = LocalDate.of(2026, 12, 6)
        assertNull(Insights.pace(dec(rows, on = sixth), sixth))
    }

    @Test
    fun `no pace on the last day, nor for a finished month, nor for other periods`() {
        val rows = listOf(pay(23_000, 12, 2), pay(10_000, 11, 3))
        val last = LocalDate.of(2026, 12, 31)
        assertNull(Insights.pace(dec(rows, on = last), last))
        assertNull(Insights.pace(summarise(rows, november, accra, today), today))
        assertNull(Insights.pace(summarise(rows, Period.yearOf(today), accra, today), today))
    }

    @Test
    fun `one day left is singular`() {
        val rows = listOf(pay(30_000, 12, 2))
        val thirtieth = LocalDate.of(2026, 12, 30)
        // 300.00 over 30 days = GHS 10.00 a day; × 31 = GHS 310.00.
        assertEquals(
            "1 day of December to go. At this pace (GHS 10.00 a day over the first 30 days), " +
                "December would come to about GHS 310.00.",
            Insights.pace(dec(rows, on = thirtieth), thirtieth)?.text,
        )
    }

    // ------------------------------------------------------------------ LIMIT_PACE

    private fun limits(rows: List<TransactionEntity>, vararg pairs: Pair<String, Long>, on: LocalDate = today) =
        Budget.thisMonth(rows, pairs.map { CategoryEntity(name = it.first, sortOrder = 0, monthlyLimit = it.second) }, on, accra)

    @Test
    fun `a limit at this pace names the day it would be reached`() {
        // Food 87.50 in 7 days, limit 300.00: 300 ÷ 87.50 × 7 = 24.0 → 24 Dec.
        val rows = listOf(pay(8_750, 12, 3))
        val out = Insights.limitPace(dec(rows), today, limits(rows, "Food" to 30_000))
        assertEquals(
            listOf("Food: GHS 87.50 in the first 7 days. At this pace it reaches its GHS 300.00 limit around 24 Dec."),
            out.map { it.text },
        )
    }

    @Test
    fun `a limit is only forecast inside the month, before it is reached, and after a week`() {
        // Food 20.00 in 7 days against 300.00: day 105 — not this month, so nothing.
        val slow = listOf(pay(2_000, 12, 3))
        assertEquals(0, Insights.limitPace(dec(slow), today, limits(slow, "Food" to 30_000)).size)
        // Already past the limit: the Limits card says "over", the sentence would only repeat it.
        val over = listOf(pay(40_000, 12, 3))
        assertEquals(0, Insights.limitPace(dec(over), today, limits(over, "Food" to 30_000)).size)
        // Exactly at the limit counts as reached (B1's rule), so no forecast either.
        val exact = listOf(pay(30_000, 12, 3))
        assertEquals(0, Insights.limitPace(dec(exact), today, limits(exact, "Food" to 30_000)).size)
        // Day 6: too early to call a pace.
        val sixth = LocalDate.of(2026, 12, 6)
        val early = listOf(pay(8_750, 12, 3))
        assertEquals(0, Insights.limitPace(dec(early, on = sixth), sixth, limits(early, "Food" to 30_000, on = sixth)).size)
        // A finished month never gets one.
        assertEquals(0, Insights.limitPace(summarise(early, november, accra, today), today, limits(early, "Food" to 30_000)).size)
    }

    @Test
    fun `at most two limits, soonest first`() {
        // Transport 50 of 100 → 100 ÷ 50 × 7 = 14 → 14 Dec. Data 10 of 20 → also 14 Dec.
        // Food 87.50 of 300 → 24 Dec, third, left out. Ties go by name: Data before Transport.
        val rows = listOf(pay(8_750, 12, 3), pay(5_000, 12, 3, "Transport"), pay(1_000, 12, 3, "Data"))
        val out = Insights.limitPace(
            dec(rows), today,
            limits(rows, "Food" to 30_000, "Transport" to 10_000, "Data" to 2_000),
        )
        assertEquals(listOf("Data", "Transport"), out.map { it.text.substringBefore(":") })
    }

    @Test
    fun `remembered money in a limit is marked`() {
        val rows = listOf(pay(7_250, 12, 3, gap = -1_500, gapCategory = "Food"))
        val out = Insights.limitPace(dec(rows), today, limits(rows, "Food" to 30_000))
        assertEquals(
            "Food: GHS 87.50 in the first 7 days. At this pace it reaches its GHS 300.00 limit around 24 Dec. " +
                "GHS 15.00 of it had no message from MTN.",
            out.single().text,
        )
    }

    // ------------------------------------------------------------------ BIGGEST_CHANGE

    @Test
    fun `the biggest change, running, with its percentage`() {
        // 1–7 Nov: Food 100, Transport 100. Dec: Food 230 (+130, +130%), Transport 100 (no move).
        val rows = listOf(
            pay(10_000, 11, 3), pay(10_000, 11, 4, "Transport"),
            pay(23_000, 12, 2), pay(10_000, 12, 3, "Transport"),
        )
        assertEquals(
            "Food is up GHS 130.00 (130%) against the same days last month (1–7 Nov), the biggest change so far.",
            Insights.biggestChange(dec(rows), today)?.text,
        )
    }

    @Test
    fun `the biggest change, finished, going down`() {
        // Oct: Food 500, Transport 100. Nov: Food 300 (−200, −40%), Transport 100.
        val rows = listOf(
            pay(50_000, 10, 3), pay(10_000, 10, 4, "Transport"),
            pay(30_000, 11, 3), pay(10_000, 11, 4, "Transport"),
        )
        assertEquals(
            "Food went down GHS 200.00 (40%) against last month (1–31 Oct), the biggest change.",
            Insights.biggestChange(summarise(rows, november, accra, today), today)?.text,
        )
    }

    @Test
    fun `a change on a tiny base keeps its amount and drops its percentage`() {
        // Food 10.00 → 60.00: +50.00, but a percentage on a 10.00 base is withheld.
        val rows = listOf(
            pay(1_000, 11, 3), pay(5_000, 11, 4, "Transport"),
            pay(6_000, 12, 2), pay(5_000, 12, 3, "Transport"),
        )
        assertEquals(
            "Food is up GHS 50.00 against the same days last month (1–7 Nov), the biggest change so far.",
            Insights.biggestChange(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a change under GHS 20 is not a sentence`() {
        val rows = listOf(pay(10_000, 11, 3), pay(11_000, 12, 2))
        assertNull(Insights.biggestChange(dec(rows), today))
    }

    // ------------------------------------------------------------------ NEW_CATEGORY

    @Test
    fun `a category new this period`() {
        val rows = listOf(pay(10_000, 11, 3), pay(23_000, 12, 2), pay(3_500, 12, 3, "Printing"))
        assertEquals(
            "Printing: GHS 35.00 so far this month, and nothing in the same days last month (1–7 Nov).",
            Insights.newCategory(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a tiny new category, or one new against almost nothing, is not a sentence`() {
        // Airtime 2.00 is new, and under the floor.
        val tiny = listOf(pay(10_000, 11, 3), pay(23_000, 12, 2), pay(200, 12, 3, "Airtime"))
        assertNull(Insights.newCategory(dec(tiny), today))
        // The window spent only 10.00, so "new" means little.
        val thin = listOf(pay(1_000, 11, 3), pay(3_500, 12, 3, "Printing"))
        assertNull(Insights.newCategory(dec(thin), today))
    }

    // ------------------------------------------------------------------ STOPPED

    @Test
    fun `a category that went to zero`() {
        val rows = listOf(pay(10_000, 11, 3), pay(10_000, 11, 5, "Transport"), pay(23_000, 12, 2))
        assertEquals(
            "Nothing on Transport so far this month, against GHS 100.00 in the same days last month (1–7 Nov).",
            Insights.stopped(dec(rows), today)?.text,
        )
    }

    @Test
    fun `a category that went to zero from a tiny amount, or Uncategorised, is not a sentence`() {
        val tiny = listOf(pay(10_000, 11, 3), pay(500, 11, 5, "Transport"), pay(23_000, 12, 2))
        assertNull(Insights.stopped(dec(tiny), today))
        val unlabelled = listOf(pay(10_000, 11, 3), pay(10_000, 11, 5, label = null), pay(23_000, 12, 2))
        assertNull(Insights.stopped(dec(unlabelled), today))
    }

    @Test
    fun `a category is matched without case, so food is not stopped when Food goes on`() {
        val rows = listOf(pay(10_000, 11, 3, "food"), pay(23_000, 12, 2, "Food"))
        assertNull(Insights.stopped(dec(rows), today))
    }

    // ------------------------------------------------------------------ the whole list

    @Test
    fun `too little labelled keeps the category sentences quiet, not the total`() {
        // Dec: 200.00 with no category, 50.00 Food → 80% uncategorised. Nov window: Transport 100.
        val rows = listOf(pay(10_000, 11, 3, "Transport"), pay(20_000, 12, 2, label = null), pay(5_000, 12, 3))
        assertTrue(dec(rows).tooLittleLabelledToBreakDown)
        assertEquals(listOf(Kind.TOTAL, Kind.PACE), kinds(dec(rows)))
    }

    @Test
    fun `an empty period has nothing to say`() {
        assertEquals(emptyList<Insights.Insight>(), Insights.of(dec(listOf(pay(10_000, 11, 3))), today))
    }

    @Test
    fun `every kind, in order, and Home takes only the month-level three`() {
        val rows = listOf(
            pay(10_000, 11, 3), pay(10_000, 11, 4, "Transport"), pay(5_000, 11, 5, "Data"),
            pay(23_000, 12, 2), pay(10_000, 12, 3, "Transport"), pay(3_500, 12, 4, "Printing"),
        )
        val s = dec(rows)
        val limits = limits(rows, "Transport" to 15_000)
        assertEquals(
            listOf(Kind.TOTAL, Kind.PACE, Kind.LIMIT_PACE, Kind.BIGGEST_CHANGE, Kind.NEW_CATEGORY, Kind.STOPPED),
            Insights.of(s, today, limits).map { it.kind },
        )
        assertEquals(
            listOf(Kind.TOTAL, Kind.PACE, Kind.LIMIT_PACE),
            Insights.forHome(s, today, limits).map { it.kind },
        )
    }
}
