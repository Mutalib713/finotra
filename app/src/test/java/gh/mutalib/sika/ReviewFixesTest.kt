package gh.mutalib.sika

import gh.mutalib.sika.accounts.FixForm
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ledger.CategorySlice
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.Pocket
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.WidgetFigures
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.ui.report.ringParts
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The bugs the whole-app review of 2026-12-23 found, one test each. Every value is a placeholder.
 */
class ReviewFixesTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 20)
    private val december = Period.monthOf(today)

    private fun at(month: Int, day: Int) =
        LocalDateTime.of(2026, month, day, 12, 0).atZone(accra).toInstant().toEpochMilli()

    private fun row(
        id: Long,
        at: Long,
        balance: Long? = null,
        wallet: Wallet = Wallet.MTN,
        sender: String? = null,
    ) = TransactionEntity(
        id = id, txId = "T$id", occurredAt = at, direction = Direction.OUT, shape = Shape.PAYMENT_MADE,
        amount = 1_100, fee = 0, tax = 0L, counterparty = "TEST SHOP", reference = null,
        balanceAfter = balance, rawBody = "", wallet = wallet, sender = sender,
    )

    @Test
    fun `two texts in one second keep the order they were saved in`() {
        // Handed over newest first, as the screen gets them.
        val rows = listOf(
            row(4, at(12, 5), balance = 2_300), row(3, at(12, 5), balance = 3_400),
            row(2, at(11, 28), balance = 4_500), row(1, at(11, 28), balance = 5_600),
        )
        val s = summarise(rows, december, accra, today)
        // The month opens on the later of November's two, then runs 34.00, 23.00.
        assertEquals(listOf(4_500L, 3_400L, 2_300L), s.balanceLine.map { it.balance })
        assertEquals(s.closingBalance, s.balanceLine.last().balance)
        assertEquals(listOf(4L, 3L), s.rows.map { it.id })
    }

    @Test
    fun `a sender that changes its capitals is still one account with its balance`() {
        val rows = listOf(
            row(1, at(12, 5), balance = 4_500, wallet = Wallet.OTHER, sender = "PayApp"),
            row(2, at(12, 6), balance = 3_400, wallet = Wallet.OTHER, sender = "PAYAPP"),
        )
        val cards = Accounts.cards(rows, CashBook.EMPTY, cashOffered = false)
        assertEquals(1, cards.size)
        listOf("PayApp", "PAYAPP").forEach { spelling ->
            val choice = AccountChoice.One(Wallet.OTHER, sender = spelling)
            assertEquals(3_400L, Accounts.leftNow(cards, choice).total)
        }
    }

    @Test
    fun `someone who only types cash never sees an MTN line`() {
        val book = CashBook(
            entries = listOf(CashEntryEntity(id = 1, uid = "a", occurredAt = at(11, 3), direction = Direction.OUT, amount = 700, createdAt = 0L)),
        )
        // December is empty, and November's cash says he uses cash.
        assertEquals(listOf(Pocket.CASH), summarise(emptyList(), december, accra, today, cash = book).pockets.map { it.pocket })
    }

    @Test
    fun `a corrected bank balance can pass a million cedis but a typed amount can't`() {
        val form = FixForm(Direction.OUT, amount = "11.00", fee = "", balance = "1,234,567.89", who = "TEST SHOP")
        assertNull(form.problem())
        assertEquals(123_456_789L, form.correction(row(1, at(12, 5)))!!.balanceAfter)
        assertNull(CashEntries.amountOf("1000000"))
        assertEquals(99_999_999L, CashEntries.amountOf("999,999.99"))
    }

    @Test
    fun `a report over New Year gives both years`() {
        val s = summarise(emptyList(), Period.custom(LocalDate.of(2025, 12, 28), LocalDate.of(2026, 1, 4)), accra, today)
        assertEquals("28 Dec 2025 – 4 Jan 2026", ReportPdfContent.from(s, accra, today).covers)
    }

    @Test
    fun `the widget names the sender when two automatic ones are read`() {
        val a = row(1, at(12, 5), wallet = Wallet.OTHER, sender = "PAYAPP")
        val b = row(2, at(12, 6), wallet = Wallet.OTHER, sender = "OTHERPAY")
        assertEquals("OTHERPAY", WidgetFigures.walletFor(b, listOf(a, b)))
        assertNull(WidgetFigures.walletFor(a, listOf(a)))
    }

    @Test
    fun `the ring never shows Other twice`() {
        fun slice(name: String, amount: Long) = CategorySlice(name, amount, share = 0f, previousAmount = null)
        val slices = listOf(
            slice("Food", 900), slice("Other", 800), slice("Rent", 700), slice("Data", 600),
            slice("Airtime", 500), slice("Transport", 400), slice("Printing", 300),
        )
        assertEquals(
            listOf("Food" to 900L, "Rent" to 700L, "Data" to 600L, "Airtime" to 500L, "Transport" to 400L, "Other" to 1_100L),
            ringParts(slices),
        )
    }
}
