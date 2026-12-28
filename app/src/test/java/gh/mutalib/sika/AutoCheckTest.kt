package gh.mutalib.sika

import gh.mutalib.sika.data.ReadCheck
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.ledger.AutoCheck
import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-8 — Sacred Rule 7 for automatic readings: CONFIRMED (amount and direction only) when
 * the sender's balance chain agrees, GUESSED otherwise. Placeholder values only.
 */
class AutoCheckTest {

    private val t0 = 1_766_000_000_000L
    private val minute = 60_000L

    /** A row as it is stored: through the automatic reader and the real row mapper. */
    private fun read(id: Long, body: String, at: Long, sender: String = "SampleBank"): TransactionEntity {
        val r = AutoReader.read(body, at)
        assertTrue("$r", r is ParseResult.Parsed)
        return (r as ParseResult.Parsed).transaction.toEntity(at, body, sender).copy(id = id)
    }

    private fun row(
        id: Long,
        direction: Direction,
        amount: Long,
        balance: Long?,
        fee: Long = 0L,
        shape: Shape = Shape.AUTO_READ,
        sender: String = "SampleBank",
    ) = TransactionEntity(
        id = id, txId = "OTHER:$sender:$id", occurredAt = t0 + id * minute, direction = direction, shape = shape,
        amount = amount, fee = fee, tax = null, counterparty = "", reference = null, balanceAfter = balance,
        rawBody = "raw", wallet = Wallet.OTHER, sender = sender,
        readCheck = if (shape.isAuto) ReadCheck.GUESSED else null,
    )

    private fun after(rows: List<TransactionEntity>) = AutoCheck.check(rows).rows.associateBy { it.id }

    @Test
    fun anAutomaticRowStartsAsAGuess() {
        val r = read(1, "You paid GHS 47.17 to SAMPLE FOODS via PayApp. Txn Ref: PA00001234.", t0)
        assertEquals(ReadCheck.GUESSED, r.readCheck)
        assertEquals(Wallet.OTHER, r.wallet)
        assertEquals("OTHER:SampleBank:PA00001234", r.txId)
    }

    @Test
    fun theFirstTextIsAGuessAndTheNextIsConfirmedWhenTheChainAgrees() {
        val rows = listOf(
            read(1, "You received GHS 28.53 from AMA SERWAA. Wallet balance: GHS 173.39.", t0),
            read(2, "You have sent GHS 23.47 to KOFI MENSAH. Fee: GHS 0.37. Your new balance is GHS 149.55.", t0 + minute),
        )
        val out = after(rows)
        assertEquals(ReadCheck.GUESSED, out.getValue(1).readCheck)
        assertEquals(ReadCheck.AMOUNT_AND_DIRECTION, out.getValue(2).readCheck)
        assertFalse(out.getValue(2).directionFlipped)
    }

    @Test
    fun aWrongDirectionIsTurnedRoundWhenOnlyTheOtherWayAddsUp() {
        val rows = listOf(
            row(1, Direction.OUT, 2347L, balance = 6183L),
            // Read as money OUT, but 61.83 + 19.87 = 81.70: it came IN.
            row(2, Direction.OUT, 1987L, balance = 8170L),
        )
        val result = AutoCheck.check(rows)
        val second = result.rows.single { it.id == 2L }
        assertEquals(Direction.IN, second.direction)
        assertTrue(second.directionFlipped)
        assertEquals(ReadCheck.AMOUNT_AND_DIRECTION, second.readCheck)
        assertEquals(AutoCheck.Change(2L, Direction.IN, true, ReadCheck.AMOUNT_AND_DIRECTION), result.changes.single { it.id == 2L })

        // Running the pass again changes nothing: the flip is remembered, not re-done.
        assertTrue(AutoCheck.check(result.rows).changes.isEmpty())
    }

    @Test
    fun noWayAddingUpLeavesTheGuessAsReadAndFlagged() {
        val out = after(listOf(row(1, Direction.OUT, 2347L, 6183L), row(2, Direction.OUT, 1987L, 1234L)))
        assertEquals(Direction.OUT, out.getValue(2).direction)
        assertFalse(out.getValue(2).directionFlipped)
        assertEquals(ReadCheck.GUESSED, out.getValue(2).readCheck)
    }

    @Test
    fun aTextWithNoBalanceIsAlwaysAGuess() {
        val out = after(listOf(row(1, Direction.OUT, 2347L, 6183L), row(2, Direction.OUT, 1987L, null)))
        assertEquals(ReadCheck.GUESSED, out.getValue(2).readCheck)
    }

    @Test
    fun aLearnedWordingIsNeverTurnedRound() {
        val out = after(
            listOf(
                row(1, Direction.OUT, 2347L, 6183L, shape = Shape.AUTO_TEMPLATE),
                row(2, Direction.OUT, 1987L, 8170L, shape = Shape.AUTO_TEMPLATE),
            ),
        )
        assertEquals(Direction.OUT, out.getValue(2).direction)
        assertEquals(ReadCheck.GUESSED, out.getValue(2).readCheck)
    }

    @Test
    fun twoSendersAreTwoChains() {
        val out = after(
            listOf(
                row(1, Direction.OUT, 2347L, 6183L, sender = "SampleBank"),
                // Would add up against SampleBank's balance, but it is another sender.
                row(2, Direction.OUT, 2347L, 3836L, sender = "PayApp"),
            ),
        )
        assertEquals(ReadCheck.GUESSED, out.getValue(2).readCheck)
    }

    @Test
    fun aHandReadRowIsNeverTouched() {
        val hand = row(1, Direction.OUT, 2347L, 6183L, shape = Shape.GCB_DEBITED).copy(wallet = Wallet.GCB)
        val result = AutoCheck.check(listOf(hand, hand.copy(id = 2, txId = "x", balanceAfter = 7759L)))
        assertTrue(result.changes.isEmpty())
        assertNull(result.rows.first().readCheck)
    }
}
