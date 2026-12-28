package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.Section
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.BudgetProgress
import gh.mutalib.sika.notify.BudgetAlert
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
 * PLAN B1: a monthly limit per spending category, an alert at 80% and once more at 100%, never
 * twice for the same category and month. Every figure here is worked by hand in the comments.
 */
class BudgetTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 7)

    private fun at(month: Int, day: Int, hour: Int = 12, minute: Int = 0, year: Int = 2026) =
        LocalDateTime.of(year, month, day, hour, minute).atZone(accra).toInstant().toEpochMilli()

    private fun pay(
        id: Long,
        amount: Long,
        label: String? = "Food",
        fee: Long = 0,
        tax: Long? = 0,
        occurredAt: Long = at(12, 3),
        direction: Direction = Direction.OUT,
    ) = TransactionEntity(
        id = id,
        txId = "B1-$id",
        occurredAt = occurredAt,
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
    )

    private fun cat(name: String, limit: Long?, hidden: Boolean = false, moneyIn: Boolean = false) =
        CategoryEntity(name = name, sortOrder = 0, monthlyLimit = limit, isHidden = hidden, forMoneyIn = moneyIn)

    private fun progress(
        rows: List<TransactionEntity>,
        cats: List<CategoryEntity>,
        items: Map<Long, List<ItemEntity>> = emptyMap(),
        on: LocalDate = today,
    ) = Budget.thisMonth(rows, cats, on, accra, items)

    // ------------------------------------------------------------- the thresholds

    @Test
    fun `80 percent is exact to the pesewa`() {
        // GHS 300.00 limit: 80% is GHS 240.00 exactly.
        assertEquals(emptyList<Int>(), Budget.reached(23_999, 30_000))
        assertEquals(listOf(80), Budget.reached(24_000, 30_000))
        assertEquals(listOf(80), Budget.reached(29_999, 30_000))
    }

    @Test
    fun `spending exactly the limit is the 100 percent alert`() {
        assertEquals(listOf(80, 100), Budget.reached(30_000, 30_000))
        assertEquals(listOf(80, 100), Budget.reached(45_000, 30_000))
    }

    @Test
    fun `no limit or a zero limit never alerts`() {
        assertEquals(emptyList<Int>(), Budget.reached(99_999, 0))
        assertEquals(emptyList<BudgetProgress>(), progress(listOf(pay(1, 50_000)), listOf(cat("Food", null))))
    }

    @Test
    fun `percent rounds down so 80 is never shown for 79 point 9`() {
        assertEquals(79, BudgetProgress("Food", 30_000, 23_999).percent)
        assertEquals(80, BudgetProgress("Food", 30_000, 24_000).percent)
        assertNull(BudgetProgress("Food", 30_000, 23_999).level)
        assertEquals(80, BudgetProgress("Food", 30_000, 24_000).level)
    }

    // ------------------------------------------------------------- what counts

    @Test
    fun `fees and tax count, money in never does`() {
        // Food: 200.00 + 1.00 fee + 0.50 tax = 201.50. The 500.00 that came IN is not spending.
        val rows = listOf(
            pay(1, 20_000, fee = 100, tax = 50),
            pay(2, 50_000, label = "Food", direction = Direction.IN),
        )
        val p = progress(rows, listOf(cat("Food", 30_000))).single()
        assertEquals(20_150L, p.spent)
    }

    @Test
    fun `a split payment counts under each item's own category, fee with the first`() {
        // GHS 30.00 to a shop, fee 0.30, tax 0.15: Food (first item) 20.00 + 0.45 = 20.45,
        // Transport (extra item) 10.00. Exactly the report's Breakdown.
        val rows = listOf(pay(1, 3_000, fee = 30, tax = 15))
        val items = mapOf(1L to listOf(ItemEntity(transactionId = 1, position = 1, label = "Transport", amount = 1_000)))
        val got = progress(rows, listOf(cat("Food", 10_000), cat("Transport", 1_000)), items)
            .associate { it.category to it.spent }
        assertEquals(2_045L, got["Food"])
        assertEquals(1_000L, got["Transport"])
        // And Transport is at 100% of a GHS 10.00 limit on the item alone.
        assertEquals(100, Budget.reached(got.getValue("Transport"), 1_000).max())
    }

    @Test
    fun `months run from the 1st to the last day, Accra time`() {
        val rows = listOf(
            pay(1, 10_000, occurredAt = at(11, 30, 23, 59)), // last minute of November: out
            pay(2, 1_000, occurredAt = at(12, 1, 0, 0)), // first minute of December: in
            pay(3, 2_000, occurredAt = at(12, 31, 23, 59)), // last minute of December: in
            pay(4, 40_000, occurredAt = at(1, 1, 0, 0, year = 2027)), // next year: out
        )
        val p = progress(rows, listOf(cat("Food", 30_000)), on = LocalDate.of(2026, 12, 31)).single()
        assertEquals(3_000L, p.spent)
        // On 1 January it is a fresh month: only the January row counts.
        val jan = progress(rows, listOf(cat("Food", 30_000)), on = LocalDate.of(2027, 1, 1)).single()
        assertEquals(40_000L, jan.spent)
    }

    @Test
    fun `put-away categories and money-in labels are not measured`() {
        val rows = listOf(pay(1, 50_000, label = "Printing"), pay(2, 50_000, label = "Allowance", direction = Direction.IN))
        val got = progress(rows, listOf(cat("Printing", 10_000, hidden = true), cat("Allowance", 10_000, moneyIn = true)))
        assertEquals(emptyList<BudgetProgress>(), got)
    }

    @Test
    fun `a label differing only in case still counts toward the category`() {
        val got = progress(listOf(pay(1, 1_000, label = "food"), pay(2, 2_000, label = "Food")), listOf(cat("Food", 30_000)))
        assertEquals(3_000L, got.single().spent)
    }

    @Test
    fun `remembered gap money counts as in the report, and stays marked`() {
        // Food 100.00 by message, plus GHS 20.00 that left with no message and was filed under Food.
        val gap = pay(2, 500, label = "Transport").copy(
            reconciled = Reconciled.GAP, gapAmount = -2_000, gapCategory = "Food",
        )
        val p = progress(listOf(pay(1, 10_000), gap), listOf(cat("Food", 15_000))).single()
        assertEquals(12_000L, p.spent)
        assertEquals(2_000L, p.remembered)
        assertEquals(80, p.level)
    }

    // ------------------------------------------------------------- once, and only once

    @Test
    fun `80 percent alerts once, 100 percent once more, never again that month`() {
        val cats = listOf(cat("Food", 30_000))
        val told = mutableSetOf<Pair<String, Int>>()
        fun step(spent: Long): List<Budget.Due> {
            val due = Budget.due(progress(listOf(pay(1, spent)), cats), told)
            due.forEach { d -> d.record.forEach { told += d.progress.category to it } }
            return due
        }
        assertEquals(emptyList<Budget.Due>(), step(20_000)) // 67%
        assertEquals(listOf(80), step(25_000).map { it.level }) // 83%
        assertEquals(emptyList<Budget.Due>(), step(27_000)) // 90%: already told about 80
        assertEquals(listOf(100), step(31_000).map { it.level }) // 103%
        assertEquals(emptyList<Budget.Due>(), step(40_000)) // further over: nothing new
        // A payment relabelled away drops Food back under 80%, then it climbs again: still silent.
        assertEquals(emptyList<Budget.Due>(), step(10_000))
        assertEquals(emptyList<Budget.Due>(), step(35_000))
    }

    @Test
    fun `jumping straight past the limit sends one alert and records both levels`() {
        val due = Budget.due(progress(listOf(pay(1, 36_000)), listOf(cat("Food", 30_000))), emptySet()).single()
        assertEquals(100, due.level)
        assertEquals(listOf(80, 100), due.record)
    }

    @Test
    fun `a record is matched without case`() {
        val due = Budget.due(progress(listOf(pay(1, 25_000)), listOf(cat("Food", 30_000))), setOf("food" to 80))
        assertEquals(emptyList<Budget.Due>(), due)
    }

    @Test
    fun `each category is alerted on its own`() {
        val rows = listOf(pay(1, 25_000, label = "Food"), pay(2, 5_000, label = "Data"))
        val due = Budget.due(progress(rows, listOf(cat("Food", 30_000), cat("Data", 5_000))), setOf("Food" to 80))
        assertEquals(listOf("Data" to 100), due.map { it.progress.category to it.level })
    }

    @Test
    fun `records are kept per month`() {
        assertEquals("2026-12", Budget.monthKey(LocalDate.of(2026, 12, 31)))
        assertEquals("2027-01", Budget.monthKey(LocalDate.of(2027, 1, 1)))
    }

    // ------------------------------------------------------------- the words

    @Test
    fun `the alert says the figures, what is left and how much month is left`() {
        val due = Budget.Due(BudgetProgress("Food", 30_000, 24_600), 80, listOf(80))
        assertEquals("Food is at 82% of its limit", BudgetAlert.title(due))
        assertEquals(
            "GHS 246.00 of GHS 300.00 spent in December. GHS 54.00 left. December ends in 24 days.",
            BudgetAlert.body(due, today),
        )
    }

    @Test
    fun `over the limit says how far over, on the last day too`() {
        val due = Budget.Due(BudgetProgress("Food", 30_000, 31_200, remembered = 1_500, rememberedFrom = "MTN"), 100, listOf(100))
        assertEquals("Food is over its limit", BudgetAlert.title(due))
        assertEquals(
            "GHS 312.00 of GHS 300.00 spent in December, GHS 12.00 over. Today is the last day of December." +
                " GHS 15.00 of it had no message from MTN.",
            BudgetAlert.body(due, LocalDate.of(2026, 12, 31)),
        )
        val exact = Budget.Due(BudgetProgress("Food", 30_000, 30_000), 100, listOf(80, 100))
        assertEquals("Food has reached its limit", BudgetAlert.title(exact))
        assertEquals(
            "GHS 300.00 of GHS 300.00 spent in December. December ends in 1 day.",
            BudgetAlert.body(exact, LocalDate.of(2026, 12, 30)),
        )
    }

    @Test
    fun `the screen line reads left, nothing left, or over`() {
        assertEquals("62% of GHS 300.00 · GHS 114.00 left", Budget.line(BudgetProgress("Food", 30_000, 18_600)))
        assertEquals("100% of GHS 300.00 · nothing left", Budget.line(BudgetProgress("Food", 30_000, 30_000)))
        assertEquals("104% of GHS 300.00 · GHS 12.00 over", Budget.line(BudgetProgress("Food", 30_000, 31_200)))
    }

    @Test
    fun `the 100 percent alert replaces the 80 percent one in the shade`() {
        // One id per category per month: both levels post under it, so the second replaces
        // the first, and next month's Food is a different notification.
        val dec = BudgetAlert.notificationId("2026-12", "Food")
        assertEquals(dec, BudgetAlert.notificationId("2026-12", "food"))
        assertTrue(dec != BudgetAlert.notificationId("2027-01", "Food"))
    }

    // ------------------------------------------------------------- the backup

    @Test
    fun `limits survive a backup round trip`() {
        val cats = listOf(cat("Food", 30_000), cat("Data", null), cat("Allowance", null, moneyIn = true))
        val back = Backup.read(Backup.write(emptyList(), cats, emptyList()))
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(listOf(30_000L, null, null), back.categories.map { it.monthlyLimit })
    }

    @Test
    fun `a format-6 file restores every category with no limit`() {
        val v6 = "SIKA BACKUP,6\n[categories]\nname,sortOrder,isDefault,isProtected,isHidden,forMoneyIn\n" +
            "Food,0,1,0,0,0\n"
        val back = Backup.read(v6)
        assertNull(back.fatal)
        assertEquals("Food", back.categories.single().name)
        assertNull(back.categories.single().monthlyLimit)
    }

    @Test
    fun `a damaged or impossible limit is read as no limit, never guessed`() {
        val text = "SIKA BACKUP,7\n[categories]\nname,sortOrder,isDefault,isProtected,isHidden,forMoneyIn,monthlyLimit\n" +
            "Food,0,1,0,0,0,lots\nData,1,1,0,0,0,-500\nAllowance,0,1,0,0,1,9000\nTransport,2,1,0,0,0,12000\n"
        val back = Backup.read(text)
        assertEquals(listOf(null, null, null, 12_000L), back.categories.map { it.monthlyLimit })
    }

    /** The guard BackupTest has for transactions, for categories: a new column must reach the file. */
    @Test
    fun `every category column is in the backup`() {
        val fields = CategoryEntity::class.java.declaredFields
            .map { it.name }
            .filterNot { it.contains("$") || it == "id" }
            .toSet()
        val missing = fields - Section.CATEGORIES.header.toSet()
        assertTrue("CategoryEntity has field(s) the backup does not carry: $missing", missing.isEmpty())
    }
}
