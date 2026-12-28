package gh.mutalib.sika

import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.SimSplit
import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.LineState
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.RawSms
import gh.mutalib.sika.sms.ReadGate
import gh.mutalib.sika.sms.Sims
import gh.mutalib.sika.ui.accounts.SeveralAccountsWords
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** PLAN A2-4: what the screens show and store about a sender's accounts. Every name, figure and id is made up. */
class SeveralAccountsTest {

    @After fun forget() = AccountNames.set(emptyList(), emptyList())

    // ---- setup: one row per SIM ---------------------------------------------------------------------------

    private fun cedis(pesewas: Long) = "%d.%02d".format(pesewas / 100, pesewas % 100)

    private var made = 0

    /** [n] MTN payments of 1 cedi each, from [balance] down, on [sim]. */
    private fun texts(sim: Int?, balance: Long, n: Int, from: Int): List<RawSms> = (1..n).map { i ->
        RawSms(
            MTN_SENDER,
            "Payment for GHS1.00 to SAMPLE SHOP  .Current Balance: GHS ${cedis(balance - 100L * i)}. " +
                "Transaction Id: 9000${1_000_000 + ++made}. Fee charged: GHS0.00,Tax Charged 0.",
            (from + 2L * i) * 60_000L, sim,
        )
    }

    private fun simName(sims: Set<Int>) = "SIM " + sims.joinToString()

    private fun scan(texts: List<RawSms>, known: Map<String, SenderEntity> = emptyMap(), inPhone: Set<Int> = setOf(1, 2)) =
        FindAccounts.scan(texts.asSequence().map { it.address to it.body }, known)
            .let { r -> r.copy(found = r.found.flatMap { SimSplit.split(it, texts, inPhone, ::simName) }) }

    private val twoSims get() = texts(1, 90_000, 8, from = 0) + texts(2, 20_000, 3, from = 1)

    @Test fun `two SIMs with their own balances are two rows, each with its own count`() {
        val report = scan(twoSims)
        assertEquals(listOf("mobilemoney" to 8, "mobilemoney#1" to 3), report.found.map { it.key to it.possible })
        assertEquals(listOf("SIM 1", "SIM 2"), report.found.map { it.line?.simName })
        assertEquals(listOf("MTN MoMo", "MTN MoMo 2"), report.found.map { FindFlow.name(it, typed = null, said = null) })
        assertEquals(2, FindFlow.chosen(report, emptyMap()).size)
        assertEquals(1, FindFlow.chosen(report, mapOf("mobilemoney#1" to false)).size)
    }

    @Test fun `one SIM, no SIM, or a replaced one is one row as before`() {
        assertNull(scan(texts(1, 90_000, 8, 0)).found.single().line)
        assertNull(scan(texts(null, 90_000, 8, 0)).found.single().line)
        assertNull(scan(texts(1, 90_000, 4, 0) + texts(7, 89_600, 4, 20), inPhone = setOf(7)).found.single().line)
    }

    @Test fun `a sender he already has is not split by a scan, the ledger does that`() {
        val known = FindAccounts.builtIn(MTN_SENDER)
        assertNull(scan(twoSims, mapOf(known.key to known)).found.single().line)
    }

    @Test fun `saving stores the sender once, and each account with his tick and name`() {
        val report = scan(twoSims)
        val ticks = mapOf("mobilemoney#1" to false)
        val names = mapOf("mobilemoney" to "Sample line", "mobilemoney#1" to "MTN MoMo 2")
        val sender = FindAccounts.save(report, emptyMap(), 1L, ticks, FindFlow.identified(emptyMap(), names)).single()
        assertEquals("mobilemoney" to true, sender.key to sender.ticked)
        assertEquals(11, sender.possible)
        assertNull("his name is one account's, not the sender's", sender.displayName)
        assertEquals(
            listOf(
                LineEntity("MTN", 0, name = "Sample line", sims = setOf(1)),
                LineEntity("MTN", 1, name = null, ticked = false, sims = setOf(2)),
            ),
            SimSplit.lines(report.found, ticks, names),
        )
        assertFalse(FindAccounts.save(report, emptyMap(), 1L, ticks + ("mobilemoney" to false)).single().ticked)
        assertEquals(emptyList<LineEntity>(), SimSplit.lines(scan(texts(1, 90_000, 8, 0)).found, ticks, names))
    }

    // ---- leaving out one account ----------------------------------------------------------------------------

    @Test fun `the SIM of an account he left out is not read, and nothing else changes`() {
        val gate = ReadGate(offSims = ReadGate.offSims(listOf(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, ticked = false, sims = setOf(2)))))
        assertTrue(gate.approves(MTN_SENDER, 1))
        assertFalse(gate.approves(MTN_SENDER, 2))
        assertTrue("a text with no SIM could be either", gate.approves(MTN_SENDER, null))
        assertTrue("another sender on that SIM", gate.approves(Wallet.TELECEL.sender, 2))
        val shared = ReadGate.offSims(listOf(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, ticked = false, sims = setOf(1))))
        assertTrue(ReadGate(offSims = shared).approves(MTN_SENDER, 1))
    }

    @Test fun `a SIM is called what the phone calls it`() {
        assertEquals("SIM 1", Sims.label(true, listOf(1)))
        assertEquals("SIM 1 and 2", Sims.label(true, listOf(1, 2)))
        assertEquals("Older SIM", Sims.label(true, emptyList()))
        assertNull(Sims.label(false, emptyList()))
    }

    // ---- names --------------------------------------------------------------------------------------------

    private fun row(id: Long, line: Int = 0, amount: Long = -100, balance: Long? = null, by: LineBy? = LineBy.SIM, wallet: Wallet = Wallet.MTN) =
        TransactionEntity(
            id = id, txId = "t$id", occurredAt = id * 60_000L, direction = if (amount < 0) Direction.OUT else Direction.IN,
            shape = Shape.PAYMENT_MADE, amount = kotlin.math.abs(amount), fee = 0, tax = null, counterparty = "SAMPLE SHOP",
            reference = null, balanceAfter = balance, rawBody = "x", wallet = wallet, sender = wallet.sender, line = line, lineBy = by,
        )

    @Test fun `his names reach every account, and one account keeps the name it had`() {
        val first = row(1)
        val second = row(2, line = 1)
        assertEquals("MTN MoMo", Accounts.label(AccountChoice.of(first)))
        assertEquals("MTN", Accounts.sentTo(first))
        AccountNames.set(emptyList(), listOf(LineEntity("MTN", 0), LineEntity("MTN", 1)))
        assertEquals(listOf("MTN MoMo", "MTN MoMo 2"), listOf(first, second).map { Accounts.name(AccountChoice.of(it)) })
        AccountNames.set(emptyList(), listOf(LineEntity("MTN", 0, "My line"), LineEntity("MTN", 1, "Shop line")))
        assertEquals("Shop line", Accounts.short(second))
        assertEquals("MTN", Accounts.sentBy(second))
        assertEquals("MTN (Shop line)", Accounts.sentTo(second))
        assertEquals("Shop line, guessed", RowFacts.account(second.copy(lineBy = LineBy.GUESS)))
    }

    @Test fun `each account has its own card and choice, and a saved choice still opens`() {
        val rows = listOf(row(1, balance = 5_000), row(2, line = 1, balance = 900), row(3, balance = 4_900))
        val cards = Accounts.cards(rows, CashBook.EMPTY, cashOffered = false)
        assertEquals(listOf(4_900L, 900L), cards.map { it.balance })
        assertEquals(5_800L, Accounts.leftNow(cards, AccountChoice.All).total)
        assertEquals(1, Accounts.view(rows, CashBook.EMPTY, cards[1].choice).rows.size)
        cards.forEach { assertEquals(it.choice, AccountChoice.fromKey(it.choice.key)) }
        assertEquals("a choice saved before there were two", cards[0].choice, AccountChoice.fromKey("ONE|MTN||"))
        assertEquals(AccountChoice.All, AccountChoice.fromKey("ONE#x|MTN||"))
    }

    // ---- what the card, the sheet and Settings are told -----------------------------------------------------

    @Test fun `the card says two, asks when it can't tell, and is gone once he answered`() {
        val rows = listOf(row(1, balance = 5_000), row(2, line = 1, balance = 900))
        fun of(vararg lines: LineEntity) = SenderAccounts.from(lines.toList(), rows, ::simName).single()
        val new = of(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, state = LineState.NEW, sims = setOf(2)))
        assertTrue(new.isNew && new.several && !new.asks)
        assertEquals("MTN MoMo" to MTN_SENDER, new.sender to new.address)
        assertEquals(listOf("SIM 1" to 5_000L, "SIM 2" to 900L), new.accounts.map { it.sim to it.balance })
        val asks = of(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, state = LineState.MAYBE, sims = setOf(2)))
        assertTrue(asks.asks && !asks.several)
        val jumps = of(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, state = LineState.MAYBE, sims = setOf(1)))
        assertTrue(jumps.asks && jumps.otherSimSince == null)
        val kept = of(LineEntity("MTN", 0, "My line", sims = setOf(1)), LineEntity("MTN", 1, sims = setOf(1)))
        assertFalse(kept.isNew || kept.asks)
        assertEquals("two on one SIM: the SIM says nothing", listOf(null, null), kept.accounts.map { it.sim })
        assertEquals(listOf(true, false), kept.accounts.map { it.named })
        assertTrue("so they are read or left out together", kept.accounts.all { it.tied })
        assertFalse(new.accounts.any { it.tied })
        val joined = of(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, state = LineState.JOINED, sims = setOf(2)))
        assertTrue(joined.joined && !joined.several)
    }

    @Test fun `the card asks the way a person would`() {
        val today = LocalDate.of(2026, 12, 28)
        fun at(day: LocalDate) = day.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        fun ask(wallet: Wallet, chain: String, second: LineEntity, changed: LocalDate): SeveralAccountsWords {
            val rows = listOf(
                row(1, balance = 5_000, by = null, wallet = wallet).copy(simId = 1, occurredAt = at(changed.minusDays(7))),
                row(2, balance = 900, by = null, wallet = wallet).copy(simId = 2, occurredAt = at(changed)),
                row(3, balance = 800, by = null, wallet = wallet).copy(simId = 2, occurredAt = at(changed.plusDays(3))),
            )
            return SeveralAccountsWords.of(SenderAccounts.from(listOf(LineEntity(chain, 0, sims = setOf(1)), second), rows, ::simName).single(), today)
        }
        val other = ask(Wallet.TELECEL, "TELECEL", LineEntity("TELECEL", 1, state = LineState.MAYBE, sims = setOf(2)), LocalDate.of(2026, 1, 9))
        assertEquals("Do you have two Telecel SIMs?", other.title)
        assertEquals("Since 9 January, your Telecel Cash texts have come in on a different SIM. If you only changed your SIM, tap “No, just one”.", other.why)
        assertEquals("No, just one" to "Yes, two", other.one to other.several)
        val lastYear = ask(Wallet.MTN, "MTN", LineEntity("MTN", 1, state = LineState.MAYBE, sims = setOf(2)), LocalDate.of(2025, 3, 2))
        assertTrue(lastYear.why.startsWith("Since 2 March 2025, your MTN MoMo texts"))
        val bank = ask(Wallet.CALBANK, "CALBANK:", LineEntity("CALBANK:", 1, state = LineState.MAYBE, sims = setOf(2)), LocalDate.of(2026, 1, 9))
        assertEquals("a bank has accounts, not SIMs", "Do you have two CalBank accounts?", bank.title)
        val jumps = ask(Wallet.MTN, "MTN", LineEntity("MTN", 1, state = LineState.MAYBE, sims = setOf(1)), LocalDate.of(2026, 1, 9))
        assertEquals("one SIM can't be asked about as two", "Do you have two MTN MoMo accounts?", jumps.title)
        assertTrue(jumps.why.startsWith("The balance in your MTN MoMo texts keeps jumping"))
        val found = ask(Wallet.MTN, "MTN", LineEntity("MTN", 1, state = LineState.NEW, sims = setOf(2)), LocalDate.of(2026, 1, 9))
        assertEquals("You have two MTN SIMs" to "Name them", found.title to found.several)
    }

    @Test fun `a guessed payment counts as spent, but its balance is never an account's balance`() {
        val rows = listOf(row(1, balance = 5_000), row(2, line = 1, balance = 900), row(3, balance = 77_700, by = LineBy.GUESS))
        assertEquals(listOf(5_000L, 900L), Accounts.cards(rows, CashBook.EMPTY, cashOffered = false).map { it.balance })
        val lines = listOf(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, sims = setOf(2)))
        assertEquals(listOf(5_000L, 900L), SenderAccounts.from(lines, rows, ::simName).single().accounts.map { it.balance })
        assertEquals(2, Accounts.view(rows, CashBook.EMPTY, AccountChoice.of(rows[0])).rows.size)
    }

    // ---- a guess in the balance check -----------------------------------------------------------------------

    private fun states(vararg rows: TransactionEntity) = Reconciler.reconcile(rows.toList()).map { it.state }

    @Test fun `a text whose account is a guess never says money is missing`() {
        val lost = row(3, balance = 70_000, by = LineBy.GUESS)
        assertEquals(
            listOf(Reconciled.UNCHECKED, Reconciled.OK, Reconciled.UNCHECKED, Reconciled.OK),
            states(row(1, balance = 5_000), row(2, balance = 4_900), lost, row(4, balance = 4_800)),
        )
    }

    @Test fun `a right guess is carried on from, and a real gap after a guess is still found`() {
        val guess = row(3, balance = 3_000, by = LineBy.GUESS)
        assertEquals(Reconciled.OK, states(row(1, balance = 5_000), guess, row(4, balance = 2_900)).last())
        val checks = Reconciler.reconcile(listOf(row(1, balance = 5_000), guess, row(4, balance = 1_000)))
        assertEquals(Reconciled.GAP, checks.last().state)
        assertEquals("measured from the last sure balance", 1_000L - 4_900L, checks.last().difference)
        val noBalance = row(4, balance = null)
        assertEquals("a sure text with no balance in between", Reconciled.OK, states(row(1, balance = 5_000), guess, noBalance, row(5, balance = 4_800)).last())
        assertEquals("nothing sure before it", Reconciled.UNCHECKED, states(guess, row(4, balance = 1_000)).last())
    }
}
