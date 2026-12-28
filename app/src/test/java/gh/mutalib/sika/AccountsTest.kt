package gh.mutalib.sika

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CashStartEntity
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.AccountChoiceStore
import gh.mutalib.sika.ledger.AccountGroup
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.HomeFigures
import gh.mutalib.sika.ledger.WidgetFigures
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-6 — the account switcher: what "All accounts" adds up to, what one account shows, and
 * that the choice is remembered. Every value is a placeholder; every expected figure is added up
 * by hand in a comment.
 */
class AccountsTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 20)

    private fun at(day: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 12, day, 12, minute).atZone(accra).toInstant().toEpochMilli()

    private fun tx(
        id: Long,
        day: Int,
        amount: Long,
        dir: Direction = Direction.OUT,
        fee: Long = 0,
        wallet: Wallet = Wallet.MTN,
        account: String? = null,
        sender: String? = null,
        balance: Long? = null,
        minute: Int = 0,
    ) = TransactionEntity(
        id = id,
        txId = "${wallet.name}:$id",
        occurredAt = at(day, minute),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = fee,
        tax = 0L,
        counterparty = "TEST SHOP",
        reference = null,
        balanceAfter = balance,
        rawBody = "",
        wallet = wallet,
        account = account,
        sender = sender,
    )

    // MTN: a 39.40 payment (fee 0.40), then 28.00 moved to his Telecel (fee 0.20).
    private val shop = tx(1, 5, 3_940, fee = 40, balance = 52_300)
    private val moveOut = tx(2, 6, 2_800, fee = 20, balance = 49_180).copy(moveWith = "TELECEL:3")
    // Telecel: the 28.00 arriving, then a 45.00 bundle.
    private val moveIn = tx(3, 6, 2_800, dir = Direction.IN, wallet = Wallet.TELECEL, balance = 6_410, minute = 1)
        .copy(moveWith = "MTN:2")
    private val bundle = tx(4, 7, 4_500, wallet = Wallet.TELECEL, balance = 1_910)
    // GCB first account: a 24.00 charge that moved nothing (greyed), then a 26.00 card payment.
    private val unmoved = tx(5, 8, 2_400, wallet = Wallet.GCB, account = "XXXX0001", balance = 8_800)
        .copy(reconciled = Reconciled.UNMOVED)
    private val card = tx(6, 9, 2_600, wallet = Wallet.GCB, account = "XXXX0001", balance = 6_200)
    // GCB second account: a 42.00 credit.
    private val credit = tx(7, 9, 4_200, dir = Direction.IN, wallet = Wallet.GCB, account = "XXXX0002", balance = 6_340)
    // CalBank: its text printed no balance.
    private val cal = tx(8, 10, 310, wallet = Wallet.CALBANK, account = "100*******009")

    private val rows = listOf(shop, moveOut, moveIn, bundle, unmoved, card, credit, cal)

    private val cash = CashBook(
        entries = listOf(
            CashEntryEntity(id = 1, uid = "c1", occurredAt = at(11), direction = Direction.OUT, amount = 700, createdAt = at(11)),
        ),
        start = CashStartEntity(amount = 3_000, setAt = at(1)),
    )

    // ---- the balance at the end of a report's period ---------------------------------------------

    @Test
    fun `a report's balance at the end is every account's newest balance before then`() {
        // End of 8 December: MTN 491.80 (the move), Telecel 19.10 (the bundle), GCB 0001 88.00
        // (the greyed charge still printed it). GCB 0002 and CalBank have no row yet; cash had
        // 30.00 (the 7.00 spent on the 11th had not happened).
        // 491.80 + 19.10 + 88.00 + 30.00 = 628.90
        val endOf8th = LocalDate.of(2026, 12, 9).atStartOfDay(accra).toInstant().toEpochMilli()
        val left = Accounts.leftAt(rows, cash, AccountChoice.All, endOf8th)
        assertEquals(62_890L, left.total)
        assertTrue(left.missing.isEmpty())
        // One account: only its own.
        assertEquals(8_800L, Accounts.leftAt(rows, cash, AccountChoice.One(Wallet.GCB, "XXXX0001"), endOf8th).total)
    }

    @Test
    fun `a report's balance at the end never makes one up`() {
        val end = LocalDate.of(2026, 12, 11).atStartOfDay(accra).toInstant().toEpochMilli()
        val cal = Accounts.leftAt(rows, cash, AccountChoice.One(Wallet.CALBANK, "100*******009"), end)
        assertNull(cal.total)
        assertEquals(listOf("CalBank ending 009"), cal.missing.map { Accounts.label(it.choice) })
    }

    // ---- the choice and its key ----------------------------------------------------------------

    @Test
    fun `every choice survives being saved and read back`() {
        val choices = listOf(
            AccountChoice.All,
            AccountChoice.Cash,
            AccountChoice.One(Wallet.MTN),
            AccountChoice.One(Wallet.GCB, "XXXX0002"),
            AccountChoice.One(Wallet.OTHER, null, "TESTBANK"),
            AccountChoice.One(Wallet.OTHER, "XXXX0009", "TEST PAY"),
        )
        choices.forEach { assertEquals(it, AccountChoice.fromKey(it.key)) }
    }

    @Test
    fun `the last choice is remembered across a restart`() {
        val disk = mutableMapOf<String, String>()
        val first = AccountChoiceStore(read = { disk["choice"] }, write = { disk["choice"] = it })
        first.save(AccountChoice.One(Wallet.GCB, "XXXX0002"))
        // A new store over the same storage: what a fresh launch does.
        val again = AccountChoiceStore(read = { disk["choice"] }, write = { disk["choice"] = it })
        assertEquals(AccountChoice.One(Wallet.GCB, "XXXX0002"), again.load())
    }

    @Test
    fun `nothing saved, or something unreadable, opens on All accounts`() {
        assertEquals(AccountChoice.All, AccountChoiceStore({ null }, {}).load())
        assertEquals(AccountChoice.All, AccountChoice.fromKey("ONE|AIRTELTIGO||"))
        assertEquals(AccountChoice.All, AccountChoice.fromKey("rubbish"))
        assertEquals(AccountChoice.All, AccountChoice.fromKey(""))
    }

    @Test
    fun `one account is one balance chain - his two GCB accounts are kept apart`() {
        val first = AccountChoice.One(Wallet.GCB, "XXXX0001")
        assertTrue(first.includes(card))
        assertTrue(first.includes(unmoved))
        assertFalse(first.includes(credit))
        assertFalse(first.includes(shop))
        assertEquals(first, AccountChoice.of(card))
        assertEquals(AccountChoice.One(Wallet.MTN), AccountChoice.of(shop))
    }

    @Test
    fun `names, endings and groups`() {
        assertEquals("All accounts", Accounts.label(AccountChoice.All))
        assertEquals("GCB Bank ending 0002", Accounts.label(AccountChoice.One(Wallet.GCB, "XXXX0002")))
        assertEquals("009", Accounts.ending(AccountChoice.of(cal)))
        assertEquals("MTN MoMo", Accounts.label(AccountChoice.One(Wallet.MTN)))
        assertEquals("TESTBANK", Accounts.label(AccountChoice.One(Wallet.OTHER, null, "TESTBANK")))
        assertEquals(AccountGroup.MOBILE_MONEY, Accounts.group(AccountChoice.One(Wallet.TELECEL)))
        assertEquals(AccountGroup.BANKS, Accounts.group(AccountChoice.of(cal)))
        assertEquals(AccountGroup.CASH, Accounts.group(AccountChoice.Cash))
    }

    // ---- the cards and "left now" --------------------------------------------------------------

    @Test
    fun `one card per account, in wallet order, then cash`() {
        val cards = Accounts.cards(rows, cash)
        assertEquals(
            listOf("MTN MoMo", "Telecel Cash", "GCB Bank", "GCB Bank", "CalBank", "Physical cash"),
            cards.map { it.name },
        )
        assertEquals(listOf(null, null, "0001", "0002", "009", null), cards.map { it.ending })
        // Each is the NEWEST balance printed for that account: MTN 491.80, Telecel 19.10,
        // GCB 0001 62.00 (the greyed row's 88.00 is older), GCB 0002 63.40, CalBank none,
        // cash 30.00 - 7.00 = 23.00.
        assertEquals(listOf(49_180L, 1_910L, 6_200L, 6_340L, null, 2_300L), cards.map { it.balance })
    }

    @Test
    fun `left now adds the known balances and names the missing one, never a made-up figure`() {
        val cards = Accounts.cards(rows, cash)
        val all = Accounts.leftNow(cards, AccountChoice.All)
        // 491.80 + 19.10 + 62.00 + 63.40 + 23.00 = 659.30. CalBank adds nothing.
        assertEquals(65_930L, all.total)
        assertEquals(listOf("CalBank"), all.missing.map { it.name })

        val calOnly = Accounts.leftNow(cards, AccountChoice.of(cal))
        assertNull("no balance printed: Not available", calOnly.total)
        assertEquals(6_340L, Accounts.leftNow(cards, AccountChoice.One(Wallet.GCB, "XXXX0002")).total)
    }

    @Test
    fun `cash he never typed is offered but is not a missing balance`() {
        val cards = Accounts.cards(listOf(shop), CashBook.EMPTY)
        assertEquals("Physical cash", cards.last().name)
        assertFalse(cards.last().tracked)
        val all = Accounts.leftNow(cards, AccountChoice.All)
        assertEquals(52_300L, all.total)
        assertTrue(all.missing.isEmpty())
        // Demo mode: no cash card at all.
        assertEquals(listOf("MTN MoMo"), Accounts.cards(listOf(shop), cash, cashOffered = false).map { it.name })
    }

    // ---- the totals Home shows -----------------------------------------------------------------

    private fun spent(choice: AccountChoice): Long {
        val view = Accounts.view(rows, cash, choice)
        return HomeFigures.month(view.rows, today, accra, cash = view.cash).moneyOut
    }

    private fun received(choice: AccountChoice): Long {
        val view = Accounts.view(rows, cash, choice)
        return HomeFigures.month(view.rows, today, accra, cash = view.cash).moneyIn
    }

    @Test
    fun `All accounts - a move between his wallets is never counted twice, the greyed debit not at all`() {
        // Out: shop 39.80 + move fee 0.20 + bundle 45.00 + card 26.00 + CalBank 3.10 + cash 7.00
        // = 121.10. Not the 28.00 moved (it is neither spending nor income), not the 24.00 that
        // moved nothing.
        assertEquals(12_110L, spent(AccountChoice.All))
        // In: the GCB credit 42.00 only. The 28.00 arriving on Telecel was his own MTN money.
        assertEquals(4_200L, received(AccountChoice.All))
    }

    @Test
    fun `one account shows only its own rows, and its half of a move is still not spending`() {
        // MTN: shop 39.80 + the move's fee 0.20 = 40.00.
        assertEquals(4_000L, spent(AccountChoice.One(Wallet.MTN)))
        // Telecel: the bundle 45.00; the 28.00 that arrived is not money in.
        assertEquals(4_500L, spent(AccountChoice.One(Wallet.TELECEL)))
        assertEquals(0L, received(AccountChoice.One(Wallet.TELECEL)))
        // GCB 0001: the card 26.00; the greyed 24.00 stays out.
        assertEquals(2_600L, spent(AccountChoice.One(Wallet.GCB, "XXXX0001")))
        // Cash only: 7.00, and no wallet row.
        assertEquals(700L, spent(AccountChoice.Cash))
        assertTrue(Accounts.view(rows, cash, AccountChoice.Cash).rows.isEmpty())
        // A wallet's view carries no cash.
        assertFalse(Accounts.view(rows, cash, AccountChoice.One(Wallet.MTN)).cash.inUse)
    }

    @Test
    fun `the accounts add up to All`() {
        val each = Accounts.cards(rows, cash).sumOf { spent(it.choice) }
        assertEquals(spent(AccountChoice.All), each)
    }

    // ---- the widget (W2-6 point 7) -------------------------------------------------------------

    @Test
    fun `the widget counts every wallet, a move once, and leaves the greyed debit out`() {
        val content = WidgetFigures.build(rows, emptyMap(), emptyList(), cash, gh.mutalib.sika.ledger.DebtBook.EMPTY, today, accra)
        assertEquals(spent(AccountChoice.All), content.spent)
        assertEquals(12_110L, content.spent)
    }

    @Test
    fun `the widget's newest line names its wallet`() {
        val content = WidgetFigures.build(rows, emptyMap(), emptyList(), CashBook.EMPTY, gh.mutalib.sika.ledger.DebtBook.EMPTY, today, accra)
        // The newest row is CalBank's.
        assertTrue(content.newest!!.detail, content.newest!!.detail.startsWith("CalBank · "))
    }

    @Test
    fun `a sender read automatically is named by its own name on the widget`() {
        // Found on the emulator: it said "The sender", the generic name of Wallet.OTHER.
        val payApp = tx(9, 11, 725, wallet = Wallet.OTHER, sender = "TESTPAY")
        val content = WidgetFigures.build(rows + payApp, emptyMap(), emptyList(), CashBook.EMPTY, gh.mutalib.sika.ledger.DebtBook.EMPTY, today, accra)
        assertTrue(content.newest!!.detail, content.newest!!.detail.startsWith("TESTPAY · "))
    }
}
