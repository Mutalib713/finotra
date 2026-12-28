package gh.mutalib.sika

import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.home.byDay
import gh.mutalib.sika.ui.home.homeState
import gh.mutalib.sika.ui.home.subtitle
import gh.mutalib.sika.ui.home.totalWords
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under Home's greeting, and the total at the top of Activity. Placeholder values. */
class HomeStateTest {

    private val now = today(ACCRA)
    private val at = now.atStartOfDay(ACCRA).toInstant().toEpochMilli()

    private fun row(id: Long, amount: Long, dir: Direction = Direction.OUT, gap: Boolean = false, answer: String? = null) =
        TransactionEntity(
            id = id, txId = "$id", occurredAt = at + id, direction = dir,
            shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
            amount = amount, fee = 0, tax = 0, counterparty = "SAMPLE SHOP", reference = null, balanceAfter = 10_000,
            rawBody = "", label = "Food", gapAmount = if (gap) -500L else null, gapCategory = answer,
            reconciled = if (gap) Reconciled.GAP else Reconciled.OK,
        )

    private fun greeting(vararg rows: TransactionEntity) = subtitle(homeState(rows.toList(), emptyMap()))

    private fun total(vararg rows: TransactionEntity) = totalWords(byDay(rows.toList(), emptyList(), now))

    @Test
    fun `a gap he has answered is not counted against the month`() {
        assertEquals("1 transaction doesn't add up", greeting(row(1, 100), row(2, 200, gap = true)))
        assertEquals("2 transactions, all accounted for", greeting(row(1, 100), row(2, 200, gap = true, answer = "Food")))
    }

    @Test
    fun `the list says what came in when nothing went out`() {
        assertEquals("−GHS 3.00", total(row(1, 100), row(2, 200), row(3, 900, Direction.IN)))
        assertEquals("+GHS 9.00", total(row(3, 900, Direction.IN)))
        assertEquals("GHS 0.00", total())
    }
}
