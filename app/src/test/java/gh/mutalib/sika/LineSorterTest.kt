package gh.mutalib.sika

import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.LineState
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.LineSorter
import gh.mutalib.sika.ledger.LineSorter.split
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** PLAN A2-3 and A2-5: which of a sender's accounts each text is on. Every figure and id is made up. */
class LineSorterTest {

    /** An account that writes texts: it keeps its own balance, as a real one does. */
    private inner class Account(var balance: Long, val sim: Int?, val wallet: Wallet = Wallet.MTN, val sender: String? = null) {
        fun pay(amount: Long, at: Int, fee: Long = 0) = text(-amount, fee, at)
        fun get(amount: Long, at: Int) = text(amount, 0, at)

        /** A payment whose text never came: the balance moves, nothing is written. */
        fun miss(amount: Long) { balance -= amount }

        private fun text(signed: Long, fee: Long, at: Int): TransactionEntity {
            balance += signed - fee
            return row(++made, at, signed, fee, balance, sim, wallet, sender).also { owner[it.id] = this }
        }
    }

    private var made = 0L
    private val owner = HashMap<Long, Account>()

    private fun row(
        id: Long, at: Int, signed: Long, fee: Long, balance: Long?, sim: Int?,
        wallet: Wallet = Wallet.MTN, sender: String? = null,
    ) = TransactionEntity(
        id = id, txId = "t$id", occurredAt = at * 60_000L,
        direction = if (signed < 0) Direction.OUT else Direction.IN,
        shape = if (wallet == Wallet.OTHER) Shape.AUTO_READ else Shape.PAYMENT_MADE,
        amount = kotlin.math.abs(signed), fee = fee, tax = null, counterparty = "SAMPLE SHOP", reference = null,
        balanceAfter = balance, rawBody = "text $id", wallet = wallet, sender = sender ?: wallet.sender, simId = sim,
    )

    /** Sorts, and puts the answer on the rows as LinePass does. */
    private fun sorted(
        rows: List<TransactionEntity>, lines: List<LineEntity> = emptyList(), inPhone: Set<Int> = emptySet(),
    ): Pair<List<TransactionEntity>, List<LineEntity>> {
        val r = LineSorter.sort(rows, lines, inPhone)
        val at = r.placed.associateBy { it.id }
        return rows.map { row -> at[row.id]?.let { row.copy(line = it.line, lineBy = it.by) } ?: row } to r.lines
    }

    private fun List<LineEntity>.confirmed() = map { it.copy(state = LineState.KEPT) }
    private fun List<LineEntity>.joined() = map(LineSorter::joined)
    private fun gaps(rows: List<TransactionEntity>) =
        Reconciler.reconcile(rows).count { it.state == gh.mutalib.sika.data.Reconciled.GAP }

    // ---- one account stays one ----------------------------------------------------------------------------

    @Test fun `one SIM and one balance is left exactly as it was`() {
        val a = Account(50_000, 1)
        val rows = (1..30).map { if (it % 7 == 0) a.get(4_000, it) else a.pay(100L * it, it) }
        val r = LineSorter.sort(rows, emptyList())
        assertEquals(emptyList<LineSorter.Placed>(), r.placed)
        assertEquals(emptyList<LineEntity>(), r.lines)
    }

    @Test fun `a missing text on one account does not make it two`() {
        val a = Account(90_000, 1)
        val rows = (1..40).map { if (it % 9 == 0) a.miss(700); a.pay(100L * it, it) }
        assertEquals(emptyList<LineEntity>(), LineSorter.sort(rows, emptyList()).lines)
    }

    @Test fun `a replaced SIM that carries on the balance is the same account`() {
        val old = Account(50_000, 1)
        val before = (1..5).map { old.pay(1_000, it) }
        val new = Account(old.balance, 7)
        val after = (6..9).map { new.pay(500, it) }
        val r = LineSorter.sort(before + after, emptyList(), inPhone = setOf(7))
        assertEquals(emptyList<LineSorter.Placed>(), r.placed)
        assertEquals(emptyList<LineEntity>(), r.lines)
    }

    @Test fun `a replaced SIM with a text missing in between is asked about, not split`() {
        val old = Account(50_000, 1)
        val before = (1..5).map { old.pay(1_000, it) }
        val new = Account(old.balance - 2_500, 7)
        val (rows, lines) = sorted(before + (6..9).map { new.pay(500, it) }, inPhone = setOf(7))
        assertEquals(listOf(LineState.KEPT, LineState.MAYBE), lines.map { it.state })
        assertTrue(rows.all { it.line == 0 && it.lineBy == null })
        assertEquals("one gap, for the text that is missing", 1, gaps(rows))
    }

    // ---- two SIMs -----------------------------------------------------------------------------------------

    @Test fun `two SIMs in the phone with balances of their own are two accounts`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (rows, lines) = sorted(
            listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.get(5_000, 4), a.get(800, 5)), inPhone = setOf(1, 2),
        )
        assertEquals(listOf(0, 1, 0, 1, 0), rows.map { it.line })
        assertTrue(rows.all { it.lineBy == LineBy.SIM })
        assertEquals(listOf(LineState.KEPT to setOf(1), LineState.NEW to setOf(2)), lines.map { it.state to it.sims })
        assertEquals(0, gaps(rows))
        assertEquals(setOf("MTN", "MTN#1"), rows.map { Reconciler.chainOf(it) }.toSet())
    }

    @Test fun `the first text of a second SIM is split at once when both are in the phone`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (rows, _) = sorted(listOf(a.pay(1_000, 1), a.pay(2_000, 2), b.pay(300, 3)), inPhone = setOf(1, 2))
        assertEquals(listOf(0, 0, 1), rows.map { it.line })
        assertEquals("a second account's first text is not a gap", 0, gaps(rows))
    }

    @Test fun `two SIMs swapped in and out of one slot are two accounts`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (rows, _) = sorted(
            listOf(a.pay(1_000, 1), a.pay(100, 2), b.pay(300, 3), b.pay(200, 4), a.pay(500, 5)), inPhone = setOf(1),
        )
        assertEquals(listOf(0, 0, 1, 1, 0), rows.map { it.line })
    }

    @Test fun `it is asked only until the old SIM texts again`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val first = listOf(a.pay(1_000, 1), a.pay(100, 2), b.pay(300, 3))
        val (then, asked) = sorted(first, inPhone = setOf(2))
        assertEquals(LineState.MAYBE, asked.last().state)
        val (rows, lines) = sorted(then + a.pay(500, 4), asked, inPhone = setOf(2))
        assertEquals(listOf(0, 0, 1, 0), rows.map { it.line })
        assertEquals(LineState.NEW, lines.last().state)
    }

    @Test fun `it works the same for Telecel and for a sender he added`() {
        listOf(Wallet.TELECEL to null, Wallet.OTHER to "PAYAPP").forEach { (wallet, sender) ->
            val a = Account(50_000, 1, wallet, sender)
            val b = Account(9_000, 2, wallet, sender)
            val (rows, _) = sorted(
                listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.get(5_000, 4)), inPhone = setOf(1, 2),
            )
            assertEquals("$wallet", listOf(0, 1, 0, 1), rows.map { it.line })
        }
    }

    @Test fun `a printed account number wins over the SIM`() {
        val a = Account(50_000, 1, Wallet.GCB)
        val b = Account(9_000, 2, Wallet.GCB)
        val rows = listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3)).map { it.copy(account = "XXXX0001") }
        val r = LineSorter.sort(rows, emptyList(), inPhone = setOf(1, 2))
        assertTrue(r.placed.isEmpty() && r.lines.isEmpty())
    }

    @Test fun `three SIMs are three accounts`() {
        val all = listOf(Account(50_000, 1), Account(9_000, 2), Account(400_000, 3))
        val (rows, lines) = sorted((0..11).map { all[it % 3].pay(100L + it, it) }, inPhone = setOf(1, 2, 3))
        assertEquals((0..11).map { it % 3 }, rows.map { it.line })
        assertEquals(3, lines.split().size)
    }

    // ---- texts with no SIM --------------------------------------------------------------------------------

    @Test fun `old texts that lost their SIM are sorted by the balance`() {
        val a = Account(50_000, null)
        val b = Account(9_000, null)
        val old = listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.get(5_000, 4), a.pay(700, 5))
        val a2 = Account(a.balance, 1)
        val b2 = Account(b.balance, 2)
        val (rows, _) = sorted(old + listOf(a2.pay(10, 6), b2.pay(20, 7), a2.pay(30, 8)), inPhone = setOf(1, 2))
        assertEquals(listOf(0, 1, 0, 1, 0, 0, 1, 0), rows.map { it.line })
        assertTrue(rows.take(5).all { it.lineBy == LineBy.BALANCE })
        assertEquals(0, gaps(rows))
    }

    @Test fun `a text that fits neither balance and is never settled is a guess that still counts`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val known = listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.pay(100, 4))
        val lost = row(99, 5, -1_500, 0, 8_800, null)
        val (rows, _) = sorted(known + lost, inPhone = setOf(1, 2))
        assertEquals("nearest balance", 1, rows.last().line)
        assertEquals(LineBy.GUESS, rows.last().lineBy)
    }

    @Test fun `a later text settles an earlier guess`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val known = listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.pay(100, 4))
        val lost = row(99, 5, -1_500, 0, 45_000, null) // nearer to a, but it is b's after a big deposit went missing
        val (guessed, lines) = sorted(known + lost, inPhone = setOf(1, 2))
        assertEquals(0 to LineBy.GUESS, guessed.last().run { line to lineBy })
        // a carries on from its own old balance, so the lost one was not a's.
        val (rows, _) = sorted(guessed + a.pay(50, 6), lines, inPhone = setOf(1, 2))
        assertEquals(1 to LineBy.BALANCE, rows.first { it.id == 99L }.run { line to lineBy })
    }

    @Test fun `two texts that came in the wrong order do not look like the other account`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val start = listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.pay(100, 4))
        val first = a.pay(500, 5)
        val second = a.pay(600, 6)
        val lost = listOf(second.copy(occurredAt = first.occurredAt), first.copy(occurredAt = second.occurredAt), a.pay(10, 7))
            .map { it.copy(simId = null) }
        val (rows, _) = sorted(start + lost, inPhone = setOf(1, 2))
        assertEquals(listOf(0, 0, 0), rows.takeLast(3).map { it.line })
        assertTrue(rows.takeLast(3).all { it.lineBy == LineBy.BALANCE })
    }

    @Test fun `a text with no balance is placed by the one after it`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val start = listOf(a.pay(1_000, 1), b.pay(300, 2), a.pay(2_000, 3), b.pay(100, 4))
        val silent = b.pay(250, 5).copy(balanceAfter = null, simId = null)
        val (rows, _) = sorted(start + silent + a.pay(40, 6) + b.pay(60, 7), inPhone = setOf(1, 2))
        assertEquals(1 to LineBy.BALANCE, rows.first { it.id == silent.id }.run { line to lineBy })
    }

    // ---- one SIM, two accounts ----------------------------------------------------------------------------

    private fun oneSimTwoAccounts(): List<TransactionEntity> {
        val a = Account(50_000, 1, Wallet.OTHER, "SAMPLE BANK")
        val b = Account(9_000, 1, Wallet.OTHER, "SAMPLE BANK")
        return (1..16).map { if (it % 2 == 0) b.pay(10L + it, it) else a.pay(100L + it, it) }
    }

    @Test fun `two balances on one SIM are asked about, and nothing is split`() {
        val (rows, lines) = sorted(oneSimTwoAccounts())
        assertEquals(listOf(LineState.KEPT, LineState.MAYBE), lines.map { it.state })
        assertTrue(rows.all { it.line == 0 })
    }

    @Test fun `once he says they are two, the balance alone keeps them apart`() {
        val (asked, lines) = sorted(oneSimTwoAccounts())
        val (rows, after) = sorted(asked, lines.confirmed())
        assertEquals((1..16).map { if (it % 2 == 0) 1 else 0 }, rows.map { it.line })
        assertEquals(0, gaps(rows))
        assertEquals("and the same answer again next time", rows to after, sorted(rows, after))
    }

    @Test fun `his correction on a shared SIM moves one text, not the whole SIM`() {
        val (asked, lines) = sorted(oneSimTwoAccounts())
        val (rows, now) = sorted(asked, lines.confirmed())
        val moved = rows.map { if (it.id == 16L) it.copy(line = 0, lineBy = LineBy.HIM) else it }
        val (again, _) = sorted(moved, now)
        assertEquals(rows.map { it.line }.dropLast(1), again.map { it.line }.dropLast(1))
        assertEquals(0 to LineBy.HIM, again.last().run { line to lineBy })
    }

    // ---- his answers --------------------------------------------------------------------------------------

    @Test fun `It's one account puts everything back and never asks again`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (split, lines) = sorted((1..12).map { if (it % 2 == 0) b.pay(300, it) else a.pay(100, it) }, inPhone = setOf(1, 2))
        val (rows, after) = sorted(split, lines.joined(), setOf(1, 2))
        assertTrue(rows.all { it.line == 0 && it.lineBy == null })
        assertEquals(LineState.JOINED, after.last().state)
        assertEquals(rows to after, sorted(rows, after, setOf(1, 2)))
    }

    @Test fun `It's one account keeps his names and reads every SIM again`() {
        val two = listOf(LineEntity("MTN", 0, name = "Home line", ticked = false, sims = setOf(1)), LineEntity("MTN", 1, name = "Shop line", sims = setOf(2)))
        val one = two.joined()
        assertEquals(listOf("Home line", "Shop line"), one.map { it.name })
        assertEquals(listOf(LineState.KEPT, LineState.JOINED), one.map { it.state })
        assertTrue(gh.mutalib.sika.sms.ReadGate.offSims(one).values.all { it.isEmpty() })
    }

    @Test fun `It's one account can be taken back`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (split, lines) = sorted((1..12).map { if (it % 2 == 0) b.pay(300, it) else a.pay(100, it) }, inPhone = setOf(1, 2))
        val (one, joined) = sorted(split, lines.joined(), setOf(1, 2))
        assertEquals(split, sorted(one, joined.confirmed(), setOf(1, 2)).first)

        val (asked, maybe) = sorted(oneSimTwoAccounts())
        val (still, kept) = sorted(asked, maybe.joined())
        val (rows, _) = sorted(still, kept.confirmed())
        assertEquals((1..16).map { if (it % 2 == 0) 1 else 0 }, rows.map { it.line })
    }

    @Test fun `after two SIMs were joined, a third with its own balance is still found`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (split, lines) = sorted((1..6).map { if (it % 2 == 0) b.pay(300, it) else a.pay(100, it) }, inPhone = setOf(1, 2))
        val c = Account(777_000, 3)
        val (rows, after) = sorted(split + c.pay(10, 7) + a.pay(10, 8), lines.joined(), setOf(1, 3))
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 2, 0), rows.map { it.line })
        assertEquals(LineState.NEW, after.last().state)
    }

    @Test fun `a line he left out at setup is remembered though it has no rows`() {
        val out = LineEntity("MTN", 1, ticked = false, sims = setOf(2))
        val here = LineEntity("MTN", 0, sims = setOf(1))
        assertEquals(listOf(here, out), LineSorter.sort(emptyList(), listOf(here, out)).lines)
        val a = Account(50_000, 1)
        assertEquals(listOf(here, out), LineSorter.sort(listOf(a.pay(100, 1)), listOf(here, out)).lines)
    }

    // ---- a new phone --------------------------------------------------------------------------------------

    @Test fun `on a new phone each SIM is matched to its account again by the balance`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (old, lines) = sorted((1..10).map { if (it % 2 == 0) b.pay(300, it) else a.pay(100, it) }, inPhone = setOf(1, 2))
        // A backup carries no SIM numbers. On the new phone they are the other way round.
        val restored = old.map { it.copy(simId = null) }
        val a2 = Account(a.balance, 2)
        val b2 = Account(b.balance, 1)
        val (rows, now) = sorted(
            restored + b2.pay(40, 11) + a2.pay(60, 12) + b2.get(900, 13), lines.confirmed().map { it.copy(sims = emptySet()) }, setOf(1, 2),
        )
        assertEquals(listOf(1, 0, 1), rows.takeLast(3).map { it.line })
        assertEquals(listOf(setOf(2), setOf(1)), now.map { it.sims })
        assertTrue(rows.takeLast(3).all { it.lineBy == LineBy.SIM })
    }

    @Test fun `on a new phone one correction from him settles that SIM for good`() {
        val a = Account(50_000, 1)
        val b = Account(9_000, 2)
        val (old, lines) = sorted((1..10).map { if (it % 2 == 0) b.pay(300, it) else a.pay(100, it) }, inPhone = setOf(1, 2))
        val restored = old.map { it.copy(simId = null) }
        val b2 = Account(b.balance + 38_000, 5) // much came in while no phone was on: now nearer to a's balance
        val (guessed, now) = sorted(restored + b2.pay(40, 11), lines.confirmed().map { it.copy(sims = emptySet()) }, setOf(5))
        assertEquals(0 to LineBy.GUESS, guessed.last().run { line to lineBy })
        val (rows, after) = sorted(
            guessed.dropLast(1) + guessed.last().copy(line = 1, lineBy = LineBy.HIM) + b2.pay(70, 12), now, setOf(5),
        )
        assertEquals(1 to LineBy.SIM, rows.last().run { line to lineBy })
        assertEquals(setOf(5), after.last().sims)
    }

    // ---- many made-up ledgers -----------------------------------------------------------------------------

    /** How a batch of made-up ledgers came out. */
    private data class Score(val all: Int, val sure: Int, val sureButWrong: Int, val guessed: Int, val guessedRight: Int)

    /**
     * 200 ledgers of two accounts, 150 texts each. [missing] and [swapped] are out of 1,000 texts: never sent, and
     * arrived after the one that followed it. [noSim] texts from the start have no SIM. [round] keeps every
     * amount and balance to small whole cedis, where two accounts often hold the same by accident.
     */
    private fun score(missing: Int, swapped: Int, noSim: Int, round: Boolean = false): Score {
        var s = Score(0, 0, 0, 0, 0)
        repeat(200) { seed ->
            val r = Random(seed)
            fun money(from: Long, until: Long) = if (round) r.nextLong(1, 40) * 100 else r.nextLong(from, until)
            val both = noSim >= 150 // then nothing but the balance tells them apart
            val a = Account(money(20_000, 900_000), 1)
            val b = Account(money(20_000, 900_000), if (both) 1 else 2)
            val texts = (1..150).map { at ->
                val one = if (r.nextInt(100) < 60) a else b
                val amount = money(50, 9_000)
                val fee = if (round) 0 else r.nextLong(0, 60)
                if (one.balance < amount + fee || r.nextInt(3) == 0) one.get(amount, at) else one.pay(amount, at, fee)
            }.toMutableList()
            for (i in 1 until texts.size) if (r.nextInt(1000) < swapped) {
                val (first, second) = texts[i - 1] to texts[i]
                texts[i - 1] = second.copy(occurredAt = first.occurredAt)
                texts[i] = first.copy(occurredAt = second.occurredAt)
            }
            val rows = texts.filter { r.nextInt(1000) >= missing }
                .map { if (it.occurredAt < noSim * 60_000L && !both) it.copy(simId = null) else it }
            val lines = if (!both) emptyList() else listOf(LineEntity("MTN", 0, sims = setOf(1)), LineEntity("MTN", 1, sims = setOf(1)))
            val done = sorted(rows, lines, inPhone = setOf(1, 2)).first
            // Which number an account got is only a name: the one most of its sure texts have.
            val lineOfA = done.filter { owner[it.id] === a && it.lineBy != LineBy.GUESS }
                .groupingBy { it.line }.eachCount().maxByOrNull { it.value }?.key ?: 0
            for (row in done) {
                val right = (row.line == lineOfA) == (owner[row.id] === a)
                val guess = row.lineBy == LineBy.GUESS
                s = Score(
                    s.all + 1, s.sure + if (guess) 0 else 1, s.sureButWrong + if (!guess && !right) 1 else 0,
                    s.guessed + if (guess) 1 else 0, s.guessedRight + if (guess && right) 1 else 0,
                )
            }
        }
        println("sorter: missing=$missing swapped=$swapped noSim=$noSim round=$round $s")
        return s
    }

    @Test fun `what Finotra is sure of is right, at the rate texts really go missing`() {
        // Measured on a real MTN ledger, 2026-12-30: 3 texts of 152 did not follow the one before.
        listOf(score(20, 5, noSim = 100), score(20, 5, noSim = 150)).forEach {
            assertEquals("wrong while sure", 0, it.sureButWrong)
            assertTrue("$it", it.sure > it.all * 95 / 100)
        }
    }

    @Test fun `with one text in ten missing it says it is guessing, and mostly guesses right`() {
        val s = score(100, 20, noSim = 100)
        assertEquals("wrong while sure", 0, s.sureButWrong)
        assertTrue("$s", s.guessedRight > s.guessed * 90 / 100)
    }

    @Test fun `with every text on a known SIM there is nothing to guess`() {
        val s = score(100, 50, noSim = 0)
        assertEquals(0, s.sureButWrong + s.guessed)
    }

    /** Two accounts with a few cedis each hold the same amount all the time. That must cost certainty, not truth. */
    @Test fun `small round balances rarely fool it`() {
        val s = score(20, 5, noSim = 100, round = true)
        assertTrue("$s", s.sureButWrong * 100 < s.all)
    }
}
