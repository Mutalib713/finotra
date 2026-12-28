package gh.mutalib.sika

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.ReadCheck
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Activity
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-6 — the Activity tab: its filters, its date ranges, its search, and what a row's
 * details say about how it was checked. Placeholder values only.
 */
class ActivityTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 20)

    private fun at(date: LocalDate, hour: Int = 12) =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, 0)).atZone(accra).toInstant().toEpochMilli()

    private fun tx(
        id: Long,
        date: LocalDate,
        amount: Long,
        dir: Direction = Direction.OUT,
        wallet: Wallet = Wallet.MTN,
        who: String = "TEST SHOP",
        txId: String = "${wallet.name}:$id",
        balance: Long? = null,
    ) = TransactionEntity(
        id = id,
        txId = txId,
        occurredAt = at(date),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = 0,
        tax = 0,
        counterparty = who,
        reference = null,
        balanceAfter = balance,
        rawBody = "",
        wallet = wallet,
    )

    private val paid = tx(1, today, 1_100, who = "TEST CHOP BAR", txId = "90000000011")
    private val got = tx(2, today.minusDays(1), 2_300, dir = Direction.IN, wallet = Wallet.TELECEL, who = "TEST SENDER")
    private val moveOut = tx(3, today.minusDays(3), 1_700).copy(moveWith = "TELECEL:4")
    private val moveIn = tx(4, today.minusDays(3), 1_700, dir = Direction.IN, wallet = Wallet.TELECEL).copy(moveWith = "3")
    private val unmoved = tx(5, today.minusDays(10), 1_300, wallet = Wallet.GCB).copy(reconciled = Reconciled.UNMOVED)
    private val guessed = tx(6, LocalDate.of(2026, 11, 28), 900, wallet = Wallet.OTHER, who = "TEST PAY")
        .copy(shape = Shape.AUTO_READ, readCheck = ReadCheck.GUESSED, sender = "TESTPAY")
    private val gap = tx(7, LocalDate.of(2026, 11, 2), 500).copy(reconciled = Reconciled.GAP, gapAmount = -200)

    private val rows = listOf(paid, got, moveOut, moveIn, unmoved, guessed, gap)
    private val cashOut = CashEntryEntity(id = 1, uid = "c", occurredAt = at(today), direction = Direction.OUT, amount = 400, createdAt = 0, note = "test kenkey")

    private fun run(
        kind: Activity.Kind = Activity.Kind.ALL,
        window: Period? = null,
        query: String = "",
        choice: AccountChoice = AccountChoice.All,
    ) = Activity.filter(rows, listOf(cashOut), choice, kind, window, query, accra)

    // ---- the kind chips ------------------------------------------------------------------------

    @Test
    fun `each chip keeps its own rows`() {
        assertEquals(listOf(2L), run(Activity.Kind.MONEY_IN).rows.map { it.id })
        // Money out: the payment, the greyed debit, the guessed one and the gap row - never a move.
        assertEquals(setOf(1L, 5L, 6L, 7L), run(Activity.Kind.MONEY_OUT).rows.map { it.id }.toSet())
        assertEquals(setOf(3L, 4L), run(Activity.Kind.MOVES).rows.map { it.id }.toSet())
        // Needs a look: guessed, didn't move, doesn't add up.
        assertEquals(setOf(5L, 6L, 7L), run(Activity.Kind.NEEDS_A_LOOK).rows.map { it.id }.toSet())
    }

    @Test
    fun `cash he typed is money out or in, never a move or a thing to look at`() {
        assertEquals(1, run(Activity.Kind.ALL).cash.size)
        assertEquals(1, run(Activity.Kind.MONEY_OUT).cash.size)
        assertEquals(0, run(Activity.Kind.MONEY_IN).cash.size)
        assertEquals(0, run(Activity.Kind.MOVES).cash.size)
        assertEquals(0, run(Activity.Kind.NEEDS_A_LOOK).cash.size)
    }

    @Test
    fun `the counts on the chips ignore the chip but follow everything else`() {
        val r = run(Activity.Kind.MONEY_IN)
        assertEquals(8, r.counts[Activity.Kind.ALL]) // 7 rows + 1 cash entry
        assertEquals(1, r.counts[Activity.Kind.MONEY_IN])
        assertEquals(5, r.counts[Activity.Kind.MONEY_OUT]) // 4 rows + the cash
        assertEquals(2, r.counts[Activity.Kind.MOVES])
        assertEquals(3, r.counts[Activity.Kind.NEEDS_A_LOOK])
        // Narrowed to this month, the November guess and gap drop out of the count.
        assertEquals(1, run(window = Period.monthOf(today)).counts[Activity.Kind.NEEDS_A_LOOK])
    }

    @Test
    fun `the chosen account narrows the list`() {
        val telecel = run(choice = AccountChoice.One(Wallet.TELECEL))
        assertEquals(setOf(2L, 4L), telecel.rows.map { it.id }.toSet())
        assertTrue("a wallet has no typed cash", telecel.cash.isEmpty())
        val onlyCash = run(choice = AccountChoice.Cash)
        assertTrue(onlyCash.rows.isEmpty())
        assertEquals(1, onlyCash.cash.size)
    }

    // ---- dates ---------------------------------------------------------------------------------

    @Test
    fun `the date filters cover the days they say`() {
        fun ids(range: Activity.Range) =
            run(window = Activity.window(range, today)).rows.map { it.id }.toSet()
        assertEquals(setOf(1L), ids(Activity.Range.TODAY))
        assertEquals(setOf(2L), ids(Activity.Range.YESTERDAY))
        // Today and the six days before it.
        assertEquals(setOf(1L, 2L, 3L, 4L), ids(Activity.Range.LAST_7_DAYS))
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L), ids(Activity.Range.THIS_MONTH))
        assertEquals(setOf(6L, 7L), ids(Activity.Range.LAST_MONTH))
        assertNull(Activity.window(Activity.Range.ALL_TIME, today))
        val custom = Activity.window(Activity.Range.CUSTOM, today, LocalDate.of(2026, 11, 28) to LocalDate.of(2026, 12, 10))
        assertEquals(setOf(5L, 6L), run(window = custom).rows.map { it.id }.toSet())
    }

    @Test
    fun `last month in January is December of the year before`() {
        val w = Activity.window(Activity.Range.LAST_MONTH, LocalDate.of(2027, 1, 5))!!
        assertEquals(LocalDate.of(2026, 12, 1), w.start)
        assertEquals(LocalDate.of(2027, 1, 1), w.endExclusive)
    }

    // ---- search --------------------------------------------------------------------------------

    @Test
    fun `search finds a name, an amount and an id, and cash by its note`() {
        assertEquals(listOf(1L), run(query = "chop bar").rows.map { it.id })
        assertEquals(listOf(2L), run(query = "23").rows.map { it.id })
        assertEquals(listOf(1L), run(query = "90000000011").rows.map { it.id })
        assertEquals(1, run(query = "kenkey").cash.size)
        assertEquals(0, run(query = "kenkey").rows.size)
    }

    // ---- a row's details -----------------------------------------------------------------------

    @Test
    fun `how a row was checked, in his words`() {
        assertEquals("Amount checked against your balance", RowFacts.checked(paid.copy(reconciled = Reconciled.OK)))
        assertEquals(
            "Amount checked against your balance",
            RowFacts.checked(guessed.copy(readCheck = ReadCheck.AMOUNT_AND_DIRECTION, reconciled = Reconciled.OK)),
        )
        assertEquals("Guessed — not checked", RowFacts.checked(guessed))
        assertEquals("Doesn't add up against the balance before it", RowFacts.checked(gap))
        assertEquals("Not counted: the balance didn't change", RowFacts.checked(unmoved))
        assertEquals("Not checked: this text has no balance", RowFacts.checked(paid))
        assertEquals("Not checked yet: nothing before it to compare with", RowFacts.checked(paid.copy(balanceAfter = 100)))
    }

    @Test
    fun `the id is the sender's own, partly hidden, and absent when the sender wrote none`() {
        assertEquals("90000000011", RowFacts.id(paid))
        assertEquals("•••• 0011", RowFacts.maskedId(paid))
        assertEquals("0000000000000123", RowFacts.id(paid.copy(wallet = Wallet.TELECEL, txId = "TELECEL:0000000000000123")))
        assertEquals("ABC9", RowFacts.id(paid.copy(wallet = Wallet.OTHER, sender = "TEST PAY", txId = "OTHER:TEST PAY:ABC9")))
        assertEquals("ABC9", RowFacts.maskedId(paid.copy(wallet = Wallet.OTHER, sender = "TEST PAY", txId = "OTHER:TEST PAY:ABC9")))
        // GCB writes no id: Sika's key is a fingerprint, which is not an id to show.
        assertNull(RowFacts.id(paid.copy(wallet = Wallet.GCB, txId = "GCB:XXXX0001|2026-12-01 09:00|DEBIT|100|200|TEST")))
        assertNull(RowFacts.maskedId(paid.copy(wallet = Wallet.GCB, txId = "GCB:XXXX0001|x")))
    }
}
