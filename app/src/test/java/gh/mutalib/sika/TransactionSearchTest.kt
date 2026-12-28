package gh.mutalib.sika

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.TransactionSearch
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PLAN K1: what the Transactions search box finds. */
class TransactionSearchTest {

    private fun row(
        who: String = "KFC OSU",
        amount: Long = 5_000,
        fee: Long = 0,
        label: String? = null,
        note: String? = null,
        reference: String? = null,
        txId: String = "90000000108",
    ) = TransactionEntity(
        txId = txId, occurredAt = 0L, direction = Direction.OUT, shape = Shape.PAYMENT_FOR,
        amount = amount, fee = fee, tax = null, counterparty = who, reference = reference,
        balanceAfter = null, label = label, note = note, rawBody = "",
    )

    private fun finds(r: TransactionEntity, q: String) = TransactionSearch.matches(r, q)

    @Test
    fun `words match the name, label, note, reference and MTN id, ignoring case`() {
        assertTrue(finds(row(who = "KFC OSU"), "kfc"))
        assertTrue(finds(row(label = "Food"), "foo"))
        assertTrue(finds(row(note = "Ama's birthday"), "birthday"))
        assertTrue(finds(row(reference = "hostel fees"), "hostel"))
        assertTrue(finds(row(txId = "90000000108"), "90000000108"))
        assertFalse(finds(row(), "sportybet"))
    }

    @Test
    fun `an amount matches exactly, not as digits inside an id`() {
        val fifty = row(amount = 5_000, txId = "85000000050")
        assertTrue(finds(fifty, "50"))
        assertTrue(finds(fifty, "50.00"))
        assertTrue(finds(fifty, "GHS 50"))
        assertTrue(finds(fifty, "gh¢50"))
        // Its id contains "5" and "0"; a GHS 5 search must still not find a GHS 50 payment.
        assertFalse(finds(fifty, "5"))
    }

    @Test
    fun `an amount also matches what it cost with the fee`() {
        // GHS 20 sent with a GHS 0.50 fee: people remember the total that left the wallet.
        val r = row(amount = 2_000, fee = 50)
        assertTrue(finds(r, "20"))
        assertTrue(finds(r, "20.50"))
    }

    @Test
    fun `a short number can still be part of a name`() {
        assertTrue(finds(row(who = "Merchant 104901", amount = 4_000), "104901"))
    }

    @Test
    fun `reading amounts`() {
        assertEquals(5_000L, TransactionSearch.amountOf("50"))
        assertEquals(5_050L, TransactionSearch.amountOf("50.5"))
        assertEquals(100_000L, TransactionSearch.amountOf("GHS 1,000.00"))
        assertNull(TransactionSearch.amountOf("kfc"))
        // Eleven digits is MTN's id, not an amount — searched as text instead.
        assertNull(TransactionSearch.amountOf("90000000108"))
    }

    @Test
    fun `an empty search finds everything`() {
        assertTrue(finds(row(), "   "))
    }
}
