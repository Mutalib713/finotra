package gh.mutalib.sika

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.ledger.Me
import gh.mutalib.sika.ledger.OwnMoves
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.sms.SecondHalf
import gh.mutalib.sika.sms.SecondHalf.asStored
import org.junit.Assert.assertEquals
import org.junit.Test

/** PLAN A2-2, Sacred Rule 4: one ID as money out and as money in is two entries. Everything here is made up. */
class SecondHalfTest {

    private val out = "Payment made for GHS 10.00 to KOFI SAMPLE Current Balance: GHS 90.00 . " +
        "Available Balance: GHS 90.00. Reference: 1. Transaction ID: 90000000001. Fee charged: GHS0.00 Tax charged: 0. " +
        "Download the MoMo App for a Faster & Easier Experience. Click here: https://mtnmymomo.onelink.me/XJOt/MoMo"
    private val into = "Payment received for GHS 10.00 from KOFI SAMPLE  Current Balance: GHS 64.10 . " +
        "Available Balance: GHS 64.10. Reference: 1. Transaction ID: 90000000001. TRANSACTION FEE: 0.00"

    private fun row(body: String, at: Long, id: Long = 0): TransactionEntity =
        (MomoParser.parse(body, MTN_SENDER) as ParseResult.Parsed).transaction.toEntity(at, body, MTN_SENDER).copy(id = id)

    /** What a sweep would store, on top of what is there. */
    private fun sweep(stored: List<TransactionEntity>, vararg inbox: TransactionEntity): List<TransactionEntity> {
        val have = stored.map { it.txId }.toMutableSet()
        return stored + SecondHalf.keyed(inbox.toList(), stored.map { it.asStored() }).filter { have.add(it.txId) }
    }

    @Test fun `both halves are kept, and reading them again adds nothing`() {
        val once = sweep(emptyList(), row(into, 2_000), row(out, 1_000))
        assertEquals(listOf("90000000001", "90000000001|in"), once.map { it.txId })
        assertEquals(once, sweep(once, row(into, 2_000), row(out, 1_000)))
        assertEquals(once, sweep(once, row(out, 1_000), row(into, 2_000)))
    }

    @Test fun `the half that was stored first keeps its key, whichever it was`() {
        val stored = listOf(row(into, 2_000))
        val after = sweep(stored, row(into, 2_000), row(out, 1_000))
        assertEquals(listOf("90000000001", "90000000001|out"), after.map { it.txId })
        assertEquals(after, sweep(after, row(into, 2_000), row(out, 1_000)))
    }

    @Test fun `the same text twice is one entry, even with other spacing`() {
        val stored = listOf(row(out, 1_000))
        assertEquals(stored, sweep(stored, row(out, 1_000), row(out.replace(" . ", "  . "), 1_500)))
    }

    @Test fun `a second text about the same payment, leaving the same balance, is one entry`() {
        val stored = listOf(row(out, 1_000))
        assertEquals(stored, sweep(stored, row(into.replace("64.10", "90.00"), 1_500)))
    }

    @Test fun `a reading he turned round is not taken for the other half`() {
        val mine = row(out, 1_000)
        val turned = mine.copy(direction = mine.direction.opposite(), directionFlipped = true)
        assertEquals(1, sweep(listOf(turned), row(out, 1_000)).size)
        assertEquals(1, sweep(listOf(turned.copy(directionFlipped = false)), row(out, 1_000)).size)
    }

    @Test fun `the two halves are one move once they are on two accounts`() {
        val hours = 5 * 3_600_000L // the second text came late: the ID still ties them
        val a = row(out, 1_000, id = 1)
        val b = row(into, 1_000 + hours, id = 2).copy(txId = "90000000001|in")
        assertEquals(emptyList<Any>(), OwnMoves.match(listOf(a, b), Me()))
        assertEquals(listOf(1L to 2L), OwnMoves.match(listOf(a, b.copy(line = 1)), Me()).map { it.first.id to it.second.id })
    }

    @Test fun `the ending never shows on screen`() {
        assertEquals("90000000001", RowFacts.id(row(into, 1).copy(txId = "90000000001|in")))
    }
}
