package gh.mutalib.sika

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.ReadCheck
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.HomeFigures
import gh.mutalib.sika.ledger.WidgetFigures
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W1 and W3 — what the home-screen cards say. The one-tap card's own rules are in OneTapTest,
 * and the Android side (manifest, colours, who redraws the cards) is in WidgetSetupTest.
 *
 * Every expected figure is added up by hand in a comment, as in DebtsTest and CashTest: a test
 * that works its expectation out the way the code does would agree with a bug.
 */
class WidgetTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 15)

    private fun at(day: Int, month: Int = 12, hour: Int = 12, minute: Int = 0) =
        LocalDateTime.of(2026, month, day, hour, minute).atZone(accra).toInstant().toEpochMilli()

    private fun momo(
        id: Long,
        day: Int,
        amount: Long,
        fee: Long = 0,
        dir: Direction = Direction.OUT,
        label: String? = null,
        who: String = "KWAME CHOP BAR",
        month: Int = 12,
        hour: Int = 12,
    ) = TransactionEntity(
        id = id,
        txId = "96$id",
        occurredAt = at(day, month, hour),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = fee,
        tax = 0,
        counterparty = who,
        reference = null,
        balanceAfter = null,
        label = label,
        rawBody = "",
    )

    private fun cash(id: Long, day: Int, amount: Long, label: String? = null, dir: Direction = Direction.OUT) =
        CashEntryEntity(
            id = id, uid = "c$id", occurredAt = at(day), direction = dir, amount = amount,
            label = label, createdAt = at(day),
        )

    private fun lent(id: Long, person: String, amount: Long, row: TransactionEntity, kind: DebtKind = DebtKind.LENT) =
        DebtEntity(
            id = id, uid = "d$id", person = person, kind = kind, amount = amount,
            occurredAt = row.occurredAt, txId = row.txId, createdAt = row.occurredAt,
        )

    private fun category(name: String, limit: Long? = null, hidden: Boolean = false, moneyIn: Boolean = false) =
        CategoryEntity(name = name, sortOrder = 1, monthlyLimit = limit, isHidden = hidden, forMoneyIn = moneyIn)

    private fun build(
        rows: List<TransactionEntity>,
        items: Map<Long, List<ItemEntity>> = emptyMap(),
        categories: List<CategoryEntity> = emptyList(),
        cashBook: CashBook = CashBook.EMPTY,
        debts: DebtBook = DebtBook.EMPTY,
    ) = WidgetFigures.build(rows, items, categories, cashBook, debts, today, accra)

    // The December of D1's emulator run: a GHS 120.00 bill (fee 0.75) of which 40 + 40 was lent,
    // an unlabelled GHS 50.00, money in, and GHS 35.00 of typed cash Food.
    private val bill = momo(1, day = 5, amount = 12_000, fee = 75, label = "Food")
    private val shop = momo(2, day = 9, amount = 5_000, who = "MELCOM")
    private val allowance = momo(3, day = 1, amount = 30_000, dir = Direction.IN, who = "MUM")
    private val november = momo(4, day = 28, month = 11, amount = 9_900, label = "Rent")
    private val rows = listOf(allowance, bill, shop, november)
    private val debts = DebtBook(listOf(lent(1, "Ama", 4_000, bill), lent(2, "Kofi", 4_000, bill)))
    private val cashBook = CashBook(listOf(cash(1, day = 10, amount = 3_500, label = "Food")))

    // ------------------------------------------------------------------ spent = Home's figure

    @Test
    fun `spent is Home's figure for the same data, cash in and lent money out`() {
        val w = build(rows, cashBook = cashBook, debts = debts)
        val home = HomeFigures.month(rows, today, accra, emptyMap(), cashBook, debts).moneyOut
        // MoMo out: 120.00 + 0.75 + 50.00 = 170.75; lent 80.00 → 90.75; typed cash 35.00 → 125.75.
        // November's 99.00 is not this month; money in is never spending.
        assertEquals(12_575L, w.spent)
        assertEquals(home, w.spent)
        assertEquals("GHS 125.75", w.spentText)
        assertEquals("SPENT IN DECEMBER", w.heading)
        assertEquals("DECEMBER", w.month)
    }

    @Test
    fun `Home and the widget read the same two functions`() {
        val home = File("src/main/java/gh/mutalib/sika/ui/home/HomeFold.kt").readText()
        assertTrue("Home must take its month from HomeFigures.month", home.contains("HomeFigures.month("))
        assertTrue("Home must count with HomeFigures.needsCategory", home.contains("HomeFigures.needsCategory("))
        val figures = File("src/main/java/gh/mutalib/sika/ledger/WidgetFigures.kt").readText()
        assertTrue(figures.contains("HomeFigures.month("))
        assertTrue(figures.contains("HomeFigures.needsCategory("))
        assertFalse("the widget must not add up spending its own way", figures.contains("summarise("))
        val cards = File("src/main/java/gh/mutalib/sika/widget/CardProvider.kt").readText()
        assertTrue(cards.contains("WidgetFigures.build("))
    }

    @Test
    fun `an empty ledger shows zero and nothing else`() {
        val w = build(emptyList())
        assertEquals(0L, w.spent)
        assertEquals("GHS 0.00", w.spentText)
        assertNull(w.newest)
        assertNull(w.limit)
        assertNull(w.notes)
        assertEquals("Spent this month", w.caption)
        // Seven flat days, not a crash on dividing by the biggest of seven zeros.
        assertEquals(List(7) { 0f }, w.days.map { it.share })
    }

    @Test
    fun `the figure is explained when cash is in it or lent money is left out`() {
        val w = build(rows, cashBook = cashBook, debts = debts)
        assertEquals("GHS 35.00 of it typed cash, not counting GHS 80.00 lent or paid back", w.notes)
        assertEquals("Spent this month, " + w.notes, w.caption)
        assertNull(build(rows).notes)
        assertEquals("Spent this month, GHS 35.00 of it typed cash", build(rows, cashBook = cashBook).caption)
    }

    @Test
    fun `last month's spending is not this month's, though it can be the newest`() {
        val w = build(listOf(november))
        assertEquals(0L, w.spent)
        val n = w.newest!!
        assertEquals("Rent · 28 Nov, 12:00PM", n.detail)
    }

    // ------------------------------------------------------------------ the newest transaction

    @Test
    fun `the newest transaction is the latest one, with Home's signs`() {
        val n = build(rows).newest!!
        // MELCOM on the 9th is the latest of the four.
        assertEquals("MELCOM", n.name)
        assertEquals("−GHS 50.00", n.amountText)
        assertEquals("9 Dec, 12:00PM", n.detail)

        val later = momo(5, day = 14, amount = 2_000, dir = Direction.IN, who = "AMA OWUSU")
        val n2 = build(rows + later).newest!!
        assertEquals("AMA OWUSU", n2.name)
        assertEquals("+GHS 20.00", n2.amountText)
    }

    @Test
    fun `an unlabelled payment out needs a category`() {
        val n = build(rows).newest!!
        assertTrue(n.needsCategory)
        assertEquals("Needs a category", n.lead)
    }

    @Test
    fun `a labelled payment shows its category`() {
        val n = build(listOf(shop.copy(label = "Provisions"))).newest!!
        assertFalse(n.needsCategory)
        assertNull(n.lead)
        assertEquals("Provisions · 9 Dec, 12:00PM", n.detail)
    }

    @Test
    fun `money in never needs a category`() {
        val n = build(listOf(allowance)).newest!!
        assertFalse(n.needsCategory)
        assertNull(n.lead)
        assertEquals("Money in · 1 Dec, 12:00PM", n.detail)
    }

    @Test
    fun `a payment lent in full doesn't need a category (D1)`() {
        val loan = momo(6, day = 12, amount = 5_000, who = "ESI MOMO")
        val book = DebtBook(listOf(lent(3, "Esi", 5_000, loan)))
        val n = build(listOf(loan), debts = book).newest!!
        assertFalse(n.needsCategory)
        assertEquals("Lent to Esi · 12 Dec, 12:00PM", n.detail)
        // And Home counts it the same way.
        assertFalse(HomeFigures.needsCategory(loan, book))
    }

    @Test
    fun `the part he kept of a partly lent payment still needs one`() {
        val loan = momo(6, day = 12, amount = 5_000, who = "ESI MOMO")
        val book = DebtBook(listOf(lent(3, "Esi", 2_000, loan)))
        val n = build(listOf(loan), debts = book).newest!!
        assertTrue(n.needsCategory)
        assertEquals("Needs a category", n.lead)
        assertEquals("Lent to Esi · 12 Dec, 12:00PM", n.detail)
    }

    @Test
    fun `a repayment to him says who paid back`() {
        val back = momo(7, day = 13, amount = 2_000, dir = Direction.IN, who = "AMA OWUSU")
        val book = DebtBook(listOf(lent(4, "Ama", 2_000, back, DebtKind.REPAID_TO_ME)))
        val n = build(listOf(back), debts = book).newest!!
        assertEquals("Ama paid you back · 13 Dec, 12:00PM", n.detail)
    }

    @Test
    fun `a split payment reads like the list does`() {
        val split = shop.copy(label = "Food")
        val items = mapOf(split.id to listOf(ItemEntity(transactionId = split.id, position = 1, label = "Transport", amount = 1_000)))
        val n = build(listOf(split), items = items).newest!!
        assertEquals("Food + Transport · 9 Dec, 12:00PM", n.detail)
    }

    @Test
    fun `today's payment shows the time alone`() {
        val n = build(rows + momo(9, day = 15, hour = 16, amount = 3_500, label = "Food")).newest!!
        assertEquals("Food · 4:00PM", n.detail)
    }

    @Test
    fun `a guessed reading says so before anything else (Sacred Rule 7)`() {
        val n = build(listOf(shop.copy(readCheck = ReadCheck.GUESSED))).newest!!
        assertTrue(n.guessed)
        assertEquals("Guessed — not checked", n.lead)
    }

    @Test
    fun `a bank debit that never moved the balance is not the newest payment`() {
        val unmoved = momo(10, day = 14, amount = 900, who = "GCB").copy(reconciled = Reconciled.UNMOVED)
        assertEquals("MELCOM", build(rows + unmoved).newest!!.name)
    }

    @Test
    fun `needsCategory is the rule Home used before W1`() {
        // The exact expression HomeViewModel held until this task, row by row.
        val book = DebtBook(listOf(lent(3, "Esi", 5_000, shop)))
        listOf(bill, shop, allowance, november, shop.copy(label = "Food")).forEach { row ->
            listOf(DebtBook.EMPTY, book).forEach { d ->
                val before = row.label == null && row.direction == Direction.OUT && d.partOf(row).total < row.amount
                assertEquals(before, HomeFigures.needsCategory(row, d))
            }
        }
    }

    // ------------------------------------------------------------------ closest to its limit

    private fun assertLimit(category: String, percent: Int, left: String, limit: WidgetFigures.Limit?) {
        assertEquals(listOf(category, percent, left), limit?.let { listOf(it.category, it.percent, it.leftText) })
    }

    @Test
    fun `no limits means no limit line`() {
        assertNull(build(rows, categories = listOf(category("Food"))).limit)
    }

    @Test
    fun `the limit line is the category with the biggest share, in Home's words`() {
        val cats = listOf(category("Food", limit = 30_000), category("Transport", limit = 10_000), category("Rent", 50_000))
        val bus = momo(8, day = 11, amount = 2_000, label = "Transport")
        // Food: 120.00 + 0.75 = 120.75 of 300.00 = 40%. Transport: 20.00 of 100.00 = 20%.
        // Rent: 0 this month (November's 99.00 is last month).
        val w = build(rows + bus, categories = cats)
        assertLimit("Food", 40, "GHS 179.25 left", w.limit)
        assertFalse(w.limit!!.alerting)
    }

    @Test
    fun `the limit counts cash and leaves out lent money, like Home's Limits card`() {
        val cats = listOf(category("Food", limit = 10_000))
        // Food: 120.75 − 80.00 lent = 40.75, + 35.00 typed cash = 75.75 of 100.00 = 75%.
        val w = build(rows, categories = cats, cashBook = cashBook, debts = debts)
        assertLimit("Food", 75, "GHS 24.25 left", w.limit)
        assertFalse(w.limit!!.alerting)
    }

    @Test
    fun `80 percent turns the line to a warning, 79 percent does not`() {
        val cats = listOf(category("Food", limit = 15_000))
        // 120.00 + 0.75 = 120.75 of 150.00 = 80.5% → 80%, alerting.
        val at80 = build(listOf(bill), categories = cats).limit!!
        assertLimit("Food", 80, "GHS 29.25 left", at80)
        assertTrue(at80.alerting)
        // Limit 152.00: 120.75 is 79.4%.
        val at79 = build(listOf(bill), categories = listOf(category("Food", limit = 15_200))).limit!!
        assertLimit("Food", 79, "GHS 31.25 left", at79)
        assertFalse(at79.alerting)
    }

    @Test
    fun `over the limit says over`() {
        val w = build(listOf(bill), categories = listOf(category("Food", limit = 10_000)))
        // 120.75 of 100.00 = 120%, 20.75 over.
        assertLimit("Food", 120, "GHS 20.75 over", w.limit)
        assertTrue(w.limit!!.alerting)
    }

    @Test
    fun `a put-away category or a money-in one is never the limit line`() {
        val cats = listOf(
            category("Food", limit = 10_000, hidden = true),
            category("Allowance", limit = 100, moneyIn = true),
            category("Transport", limit = 10_000),
        )
        val w = build(rows, categories = cats)
        assertLimit("Transport", 0, "GHS 100.00 left", w.limit)
    }

    // ------------------------------------------------------------------ the last seven days

    @Test
    fun `seven bars, today last, each counting what the month counts`() {
        // 9–15 December. MELCOM 50.00 on the 9th, typed cash 35.00 on the 10th, 20.00 today; the
        // bill on the 5th is outside the week and the money in is not spending.
        val w = build(rows + momo(9, day = 15, amount = 2_000, label = "Data"), cashBook = cashBook, debts = debts)
        assertEquals(listOf(5_000L, 3_500L, 0L, 0L, 0L, 0L, 2_000L), w.days.map { it.spent })
        // 9 December 2026 is a Wednesday.
        assertEquals("WTFSSMT", w.days.joinToString("") { it.letter })
        // The biggest day fills the height, the rest are shares of it: 35/50 and 20/50.
        assertEquals(listOf(1f, 0.7f, 0f, 0f, 0f, 0f, 0.4f), w.days.map { it.share })
    }

    @Test
    fun `the week crosses into last month on the first days of a month`() {
        // On 2 December the week is 26 November to 2 December, so November's 99.00 on the 28th
        // has a bar although the month's figure starts again from zero.
        val w = WidgetFigures.build(
            listOf(november), emptyMap(), emptyList(), CashBook.EMPTY, DebtBook.EMPTY, LocalDate.of(2026, 12, 2), accra,
        )
        assertEquals(0L, w.spent)
        assertEquals(listOf(0L, 0L, 9_900L, 0L, 0L, 0L, 0L), w.days.map { it.spent })
    }
}
