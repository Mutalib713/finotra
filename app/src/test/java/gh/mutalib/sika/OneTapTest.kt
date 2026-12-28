package gh.mutalib.sika

import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.OneTap
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PLAN W3 — what the one-tap card asks, what it says after a tap, and what Undo may touch. */
class OneTapTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 22)

    private fun at(hour: Int, minute: Int = 0, day: Int = 22) =
        today.withDayOfMonth(day).atTime(hour, minute).atZone(accra).toInstant().toEpochMilli()

    private fun row(
        id: Long,
        time: Long,
        label: String? = null,
        source: LabelSource = if (label == null) LabelSource.NONE else LabelSource.MANUAL,
        dir: Direction = Direction.OUT,
        who: String = "SHOP $id",
    ) = TransactionEntity(
        id = id, txId = "96$id", occurredAt = time, direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = 3_500, fee = 0, tax = 0, counterparty = who, reference = null, balanceAfter = null,
        label = label, labelSource = source, rawBody = "",
    )

    private fun state(
        rows: List<TransactionEntity>,
        filed: OneTap.Filed? = null,
        now: Long = at(13),
        items: Map<Long, List<ItemEntity>> = emptyMap(),
    ) = OneTap.state(rows, items, DebtBook.EMPTY, filed, now, today, accra)

    private val older = row(1, at(9))
    private val newer = row(2, at(12, 40))
    private val filedNewer = newer.copy(label = "Food", labelSource = LabelSource.PROMPT)
    private val filed = OneTap.Filed(rowId = 2, label = "Food", at = at(12, 55))

    @Test
    fun `it asks about the newest payment with no category`() {
        val sorted = row(3, at(12, 50), label = "Food")
        val moneyIn = row(4, at(12, 55), dir = Direction.IN)
        val ask = state(listOf(older, newer, sorted, moneyIn)) as OneTap.State.Ask
        assertEquals(2L, ask.rowId)
        assertEquals("SHOP 2", ask.name)
        assertEquals("−GHS 35.00", ask.amountText)
        assertEquals("12:40PM · What was it for?", ask.detail)
    }

    @Test
    fun `an older payment shows its date`() {
        val ask = state(listOf(row(1, at(9, day = 20)))) as OneTap.State.Ask
        assertEquals("20 Dec, 9:00AM · What was it for?", ask.detail)
    }

    @Test
    fun `last month's payments are not asked about or counted, as on Home`() {
        val november = row(9, LocalDate.of(2026, 11, 30).atTime(18, 0).atZone(accra).toInstant().toEpochMilli())
        assertEquals(OneTap.State.Clear, state(listOf(november)))
        assertEquals(1, (state(listOf(november, older, filedNewer), filed) as OneTap.State.Done).waiting)
    }

    @Test
    fun `nothing waiting is said plainly`() {
        assertEquals(OneTap.State.Clear, state(emptyList()))
        assertEquals(OneTap.State.Clear, state(listOf(row(1, at(9), label = "Food"))))
    }

    @Test
    fun `after a tap it says what it filed and how many still wait`() {
        val done = state(listOf(older, filedNewer), filed) as OneTap.State.Done
        assertEquals(listOf(2L, "SHOP 2", "Food", 1), listOf(done.rowId, done.name, done.label, done.waiting))
    }

    @Test
    fun `it moves on after ten minutes, or when a new payment arrives`() {
        // Filed 12:55; at 13:06 the ten minutes are over.
        assertEquals(1L, (state(listOf(older, filedNewer), filed, now = at(13, 6)) as OneTap.State.Ask).rowId)
        // A payment at 12:58 came after the tap, so it is the better question.
        val fresh = row(5, at(12, 58))
        assertEquals(5L, (state(listOf(older, filedNewer, fresh), filed) as OneTap.State.Ask).rowId)
    }

    @Test
    fun `undo only touches exactly what the tap left`() {
        assertTrue(OneTap.canUndo(filedNewer, emptyList(), filed))
        // He changed it in Sika to another category, or chose the same one by hand, or split it.
        assertFalse(OneTap.canUndo(filedNewer.copy(label = "Rent"), emptyList(), filed))
        assertFalse(OneTap.canUndo(filedNewer.copy(labelSource = LabelSource.MANUAL), emptyList(), filed))
        val split = listOf(ItemEntity(transactionId = 2, position = 1, label = "Transport", amount = 1_000))
        assertFalse(OneTap.canUndo(filedNewer, split, filed))
        assertFalse(OneTap.canUndo(older, emptyList(), filed))
        // And the card stops offering it: it goes back to asking.
        assertTrue(state(listOf(older, filedNewer.copy(label = "Rent")), filed) is OneTap.State.Ask)
    }

    @Test
    fun `the buttons are his first three categories, never a hidden or money-in one`() {
        fun cat(name: String, order: Int, hidden: Boolean = false, moneyIn: Boolean = false) =
            CategoryEntity(name = name, sortOrder = order, isHidden = hidden, forMoneyIn = moneyIn)
        val all = listOf(
            cat("Data", 4), cat("Food", 1), cat("Allowance", 0, moneyIn = true),
            cat("Rent", 2, hidden = true), cat("Transport", 3), cat("Other", 9),
        )
        assertEquals(listOf("Food", "Transport", "Data"), OneTap.choices(all, 3))
    }

    /** One request code each, or Android gives every button the last category drawn. */
    @Test
    fun `no two buttons of nearby payments share a code`() {
        val codes = (1L..50L).flatMap { id -> (0..CategoryPrompt.MAX_QUICK_CATEGORIES).map { CategoryPrompt.requestCode(id, it) } }
        assertEquals(codes.size, codes.toSet().size)
    }

    /** A tap on an old card must not change a payment he has sorted since. */
    @Test
    fun `the buttons write only where there is no category`() {
        val receiver = File("src/main/java/gh/mutalib/sika/widget/OneTapReceiver.kt").readText()
        val filing = receiver.substringAfter("fun fileUnder(").substringBefore("private suspend fun undoFiling(")
        assertTrue(filing.contains("setLabelIfUnset("))
        assertFalse(filing.contains(".setLabel("))
        assertTrue(receiver.substringAfter("fun undoFiling(").contains("OneTap.canUndo("))
    }
}
