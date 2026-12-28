package gh.mutalib.sika

import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The arithmetic behind Sacred Rule 3, tested on the JVM against handmade sequences.
 *
 * These matter more than they look. Reconciliation is the thing that turns "the app says
 * you spent GHS 640" into "the app says you spent GHS 640 *and can show its working*". If it
 * is wrong, it is worse than absent: it would either cry wolf on clean rows or stay silent
 * on real holes.
 */
class ReconcilerTest {

    @Test
    fun `a clean chain reconciles, using the real figures from shape 4`() {
        // Balance 207.95, then GHS 5.00 out with a 50p fee, leaving 202.45 — the arithmetic
        // from Mutalib's own "Payment made" message.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 500, fee = 50, balance = 20_795),
                row(id = 2, at = 200, dir = Direction.OUT, amount = 500, fee = 50, balance = 20_245),
            ),
        )
        // The first row has nothing before it, so it can never be checked.
        assertEquals(Reconciled.UNCHECKED, checks[0].state)
        assertEquals(Reconciled.OK, checks[1].state)
    }

    @Test
    fun `money in adds to the balance`() {
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 18_135),
                // GHS 100.00 received, no fee: 181.35 + 100.00 = 281.35
                row(id = 2, at = 200, dir = Direction.IN, amount = 10_000, fee = 0, balance = 28_135),
            ),
        )
        assertEquals(Reconciled.OK, checks[1].state)
    }

    @Test
    fun `fee and tax are both deducted`() {
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                // 100.00 − 10.00 − 0.50 − 0.25 = 89.25
                row(id = 2, at = 200, dir = Direction.OUT, amount = 1000, fee = 50, tax = 25, balance = 8_925),
            ),
        )
        assertEquals(Reconciled.OK, checks[1].state)
    }

    @Test
    fun `a missing message costs exactly one gap, never a cascade`() {
        // ⚠ The property that decides whether this feature is usable at all.
        //
        // MTN does not always send an SMS. If one transaction is missing, the row after the
        // hole cannot be explained — but every row after THAT must still reconcile, or a
        // single missing message on 12 June would paint the whole rest of the year red and
        // the warning would become noise nobody reads.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                // …a GHS 20.00 transaction happened here and MTN sent nothing…
                row(id = 2, at = 200, dir = Direction.OUT, amount = 1000, fee = 0, balance = 7_000),
                row(id = 3, at = 300, dir = Direction.OUT, amount = 1000, fee = 0, balance = 6_000),
                row(id = 4, at = 400, dir = Direction.OUT, amount = 500, fee = 0, balance = 5_500),
            ),
        )
        assertEquals(Reconciled.UNCHECKED, checks[0].state)
        assertEquals("the row after the hole cannot be explained", Reconciled.GAP, checks[1].state)
        assertEquals("but the chain must re-synchronise immediately", Reconciled.OK, checks[2].state)
        assertEquals(Reconciled.OK, checks[3].state)

        // And the gap says how far out it was: expected 90.00, actually 70.00.
        assertEquals(9_000L, checks[1].expected)
        assertEquals(7_000L, checks[1].actual)
        assertEquals(-2_000L, checks[1].difference)
    }

    @Test
    fun `a row with no stated balance is unchecked, not a gap`() {
        // Unknown is not the same as wrong. Flagging it would be crying wolf.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                row(id = 2, at = 200, dir = Direction.OUT, amount = 1000, fee = 0, balance = null),
                row(id = 3, at = 300, dir = Direction.OUT, amount = 1000, fee = 0, balance = 8_000),
            ),
        )
        assertEquals(Reconciled.UNCHECKED, checks[1].state)
        assertNull(checks[1].expected)
        // The anchor stays at the last KNOWN balance, so row 3 is measured from 100.00.
        assertEquals(Reconciled.OK, checks[2].state)
    }

    @Test
    fun `the comparison is exact, with no tolerance`() {
        // One pesewa out is out. A tolerance is exactly where a real discrepancy would hide.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                row(id = 2, at = 200, dir = Direction.OUT, amount = 1000, fee = 0, balance = 8_999),
            ),
        )
        assertEquals(Reconciled.GAP, checks[1].state)
        assertEquals(-1L, checks[1].difference)
    }

    @Test
    fun `review-queue rows are excluded entirely`() {
        // Unparsed rows carry zeroes for every money field. Including them would corrupt the
        // chain with figures that were never real.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                row(id = 2, at = 150, dir = Direction.OUT, amount = 0, fee = 0, balance = null, ok = false),
                row(id = 3, at = 200, dir = Direction.OUT, amount = 1000, fee = 0, balance = 9_000),
            ),
        )
        assertEquals("the unparsed row must not appear at all", 2, checks.size)
        assertEquals(Reconciled.OK, checks[1].state)
    }

    @Test
    fun `each wallet is its own chain, so a Telecel balance is no hole in MTN's`() {
        // PLAN W2-4. A Telecel balance of GHS 7.15 between two MTN rows is not a GHS 92.85 hole
        // in MTN's balance: each wallet is walked on its own, and both chains here add up.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                row(id = 2, at = 150, dir = Direction.OUT, amount = 300, fee = 0, balance = 1_015).telecel(),
                row(id = 3, at = 200, dir = Direction.OUT, amount = 1000, fee = 0, balance = 9_000),
                row(id = 4, at = 250, dir = Direction.OUT, amount = 300, fee = 0, balance = 715).telecel(),
            ),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), checks.map { it.id })
        assertEquals(Reconciled.UNCHECKED, checks[1].state) // Telecel's first row is its own anchor
        assertEquals(Reconciled.OK, checks[2].state)
        assertEquals(Reconciled.OK, checks[3].state)
    }

    @Test
    fun `a gap on one wallet never involves another`() {
        val rows = listOf(
            row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
            row(id = 2, at = 150, dir = Direction.OUT, amount = 300, fee = 0, balance = 1_000).telecel(),
            row(id = 3, at = 200, dir = Direction.OUT, amount = 300, fee = 0, balance = 500).telecel(), // 200 missing
            row(id = 4, at = 300, dir = Direction.OUT, amount = 1000, fee = 0, balance = 9_000),
        )
        val checks = Reconciler.reconcile(rows).associateBy { it.id }
        assertEquals(Reconciled.GAP, checks.getValue(3).state)
        assertEquals(-200L, checks.getValue(3).difference)
        assertEquals(Reconciled.OK, checks.getValue(4).state)
        // ⚠ And the window the gap could have happened in opens at Telecel's last balance,
        // never at the MTN row that sits between them in time.
        val starts = Reconciler.windowStarts(rows)
        assertEquals(150L, starts[3])
        assertEquals(100L, starts[4])
    }

    @Test
    fun `two accounts at one bank are two chains`() {
        // His two GCB accounts each keep their own balance.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.IN, amount = 0, fee = 0, balance = 50_000).gcb("XXXX0001"),
                row(id = 2, at = 110, dir = Direction.IN, amount = 0, fee = 0, balance = 2_000).gcb("XXXX0002"),
                row(id = 3, at = 120, dir = Direction.OUT, amount = 1_000, fee = 0, balance = 49_000).gcb("XXXX0001"),
                row(id = 4, at = 130, dir = Direction.IN, amount = 1_000, fee = 0, balance = 3_000).gcb("XXXX0002"),
            ),
        ).associateBy { it.id }
        assertEquals(Reconciled.UNCHECKED, checks.getValue(2).state)
        assertEquals(Reconciled.OK, checks.getValue(3).state)
        assertEquals(Reconciled.OK, checks.getValue(4).state)
    }

    @Test
    fun `a bank debit whose balance did not move is UNMOVED, not a gap`() {
        // His decision, 2026-12-19: GCB said debited, the balance it printed is the previous
        // alert's, so by the bank's own figures nothing left. Listed greyed, not counted.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.IN, amount = 0, fee = 0, balance = -870).gcb("XXXX0001"),
                row(id = 2, at = 200, dir = Direction.OUT, amount = 2_400, fee = 0, balance = -870).gcb("XXXX0001", Shape.GCB_DEBITED),
                row(id = 3, at = 300, dir = Direction.OUT, amount = 2_400, fee = 0, balance = -870).gcb("XXXX0001", Shape.GCB_DEBITED),
                row(id = 4, at = 400, dir = Direction.IN, amount = 2_600, fee = 0, balance = 1_730).gcb("XXXX0001", Shape.GCB_CREDITED),
            ),
        ).associateBy { it.id }
        assertEquals(Reconciled.UNMOVED, checks.getValue(2).state)
        assertEquals(Reconciled.UNMOVED, checks.getValue(3).state)
        assertEquals("the chain carries on from the unchanged balance", Reconciled.OK, checks.getValue(4).state)
    }

    @Test
    fun `only a bank debit can be UNMOVED`() {
        // An MTN payment printing an unchanged balance is a real disagreement: it stays a gap.
        val mtn = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                row(id = 2, at = 200, dir = Direction.OUT, amount = 1_000, fee = 0, balance = 10_000),
            ),
        )
        assertEquals(Reconciled.GAP, mtn[1].state)
        // ...and so is a bank CREDIT that changed nothing.
        val credit = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.IN, amount = 0, fee = 0, balance = 10_000).gcb("XXXX0001"),
                row(id = 2, at = 200, dir = Direction.IN, amount = 1_000, fee = 0, balance = 10_000).gcb("XXXX0001", Shape.GCB_CREDITED),
            ),
        )
        assertEquals(Reconciled.GAP, credit[1].state)
    }

    @Test
    fun `a bank debit that moved the balance by its amount is ordinary`() {
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.IN, amount = 0, fee = 0, balance = 10_000).gcb("XXXX0001"),
                row(id = 2, at = 200, dir = Direction.OUT, amount = 1_000, fee = 0, balance = 9_000).gcb("XXXX0001", Shape.CALBANK_DEBITED),
            ),
        )
        assertEquals(Reconciled.OK, checks[1].state)
    }

    @Test
    fun `a reversal that also returned the fee of the debit it undid adds up`() {
        // GCB took back a debit AND its fee, while the reversal text states only the amount.
        val debit = row(id = 2, at = 200, dir = Direction.OUT, amount = 88_000, fee = 880, balance = 11_120)
            .gcb("XXXX0001", Shape.GCB_DEBITED).copy(counterparty = "B2W MTN 0200000000")
        val reversal = row(id = 3, at = 300, dir = Direction.IN, amount = 88_000, fee = 0, balance = 100_000)
            .gcb("XXXX0001", Shape.GCB_DEBIT_REVERSED).copy(counterparty = "B2W MTN  0200000000")
        val checks = Reconciler.reconcile(
            listOf(row(id = 1, at = 100, dir = Direction.IN, amount = 0, fee = 0, balance = 100_000).gcb("XXXX0001"), debit, reversal),
        )
        assertEquals(Reconciled.OK, checks[2].state)
        // ⚠ Only by exactly that fee: one pesewa more is still a gap.
        val off = Reconciler.reconcile(
            listOf(
                row(id = 1, at = 100, dir = Direction.IN, amount = 0, fee = 0, balance = 100_000).gcb("XXXX0001"),
                debit,
                reversal.copy(balanceAfter = 100_001),
            ),
        )
        assertEquals(Reconciled.GAP, off[2].state)
    }

    @Test
    fun `rows sharing a timestamp are ordered by insertion`() {
        // Android's SMS timestamp has one-second resolution, so two transactions can tie.
        // Insertion order is the best remaining guess at what happened first.
        val checks = Reconciler.reconcile(
            listOf(
                row(id = 3, at = 100, dir = Direction.OUT, amount = 1000, fee = 0, balance = 8_000),
                row(id = 1, at = 100, dir = Direction.OUT, amount = 0, fee = 0, balance = 10_000),
                row(id = 2, at = 100, dir = Direction.OUT, amount = 1000, fee = 0, balance = 9_000),
            ),
        )
        assertEquals(listOf(1L, 2L, 3L), checks.map { it.id })
        assertEquals(Reconciled.OK, checks[1].state)
        assertEquals(Reconciled.OK, checks[2].state)
    }

    private fun row(
        id: Long,
        at: Long,
        dir: Direction,
        amount: Long,
        fee: Long,
        balance: Long?,
        tax: Long? = null,
        ok: Boolean = true,
    ) = TransactionEntity(
        id = id,
        txId = "tx$id",
        occurredAt = at,
        direction = dir,
        shape = Shape.PAYMENT_MADE,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = "test",
        reference = null,
        balanceAfter = balance,
        rawBody = "",
        parsedOk = ok,
    )

    private fun TransactionEntity.telecel() = copy(wallet = Wallet.TELECEL, txId = "TELECEL:$txId")

    private fun TransactionEntity.gcb(account: String, shape: Shape = this.shape) =
        copy(wallet = Wallet.GCB, account = account, shape = shape, txId = "GCB:$account:$txId")
}
