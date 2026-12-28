package gh.mutalib.sika

import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.ui.home.ItemDraft
import gh.mutalib.sika.ui.home.PaymentDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The payment sheet's unsaved changes: when Save is lit, what it says, and what it writes. */
class PaymentDraftTest {

    private fun row(label: String? = null, note: String? = null, source: LabelSource = LabelSource.NONE, incoming: Boolean = false) =
        TransactionEntity(
            id = 7, rawBody = "raw", occurredAt = 0, shape = Shape.PAYMENT_MADE, fee = 0, tax = null, reference = null, balanceAfter = null,
            direction = if (incoming) Direction.IN else Direction.OUT, txId = "1", amount = 50_00,
            counterparty = "SHOP", label = label, labelSource = source, note = note, reconciled = Reconciled.OK,
        )

    private val none = emptyList<ItemEntity>()
    private fun draft(row: TransactionEntity, items: List<ItemEntity> = none) = PaymentDraft(row, items)
    private fun item(position: Int, amount: Long, label: String = "Food", name: String? = null) =
        ItemEntity(transactionId = 7, position = position, name = name, label = label, amount = amount)

    @Test
    fun `an unlabelled payment waits for a category`() {
        val row = row()
        val draft = draft(row)
        assertFalse(draft.canSave(row, none, always = false))
        assertEquals("Pick a category, or write what it was", draft.saveWords(row, none, false))
        assertEquals("Pick where it came from", draft(row(incoming = true)).saveWords(row(incoming = true), none, false))
        draft.category = "Food"
        assertTrue(draft.canSave(row, none, always = false))
        assertEquals("Save", draft.saveWords(row, none, true))
    }

    @Test
    fun `picking the category it already has is not a change, ticking always is`() {
        val row = row("Food", source = LabelSource.MANUAL)
        val draft = draft(row)
        draft.category = "Food"
        assertFalse(draft.canSave(row, none, always = false))
        assertEquals("Saved as Food", draft.saveWords(row, none, false))
        assertTrue(draft.canSave(row, none, always = true))
        val taught = row("Food", source = LabelSource.AUTO_RULE)
        assertFalse("a rule already says this", draft(taught).canSave(taught, none, always = true))
    }

    @Test
    fun `words are kept only while their box is on the screen`() {
        val row = row("Food")
        val draft = draft(row)
        draft.category = "Other"
        draft.note = " Laptop repair "
        assertEquals("Laptop repair", draft.keptNote)
        draft.category = "Food"
        assertNull("the box is gone, so the words go too", draft.keptNote)
        draft.openNote()
        assertEquals("Laptop repair", draft.keptNote)
        assertTrue(draft.canSave(row, none, always = false))
    }

    @Test
    fun `a split says what is missing, in order`() {
        val row = row()
        val draft = draft(row)
        draft.extras.add(ItemDraft())
        assertEquals("Pick a category for the first item", draft.splitProblem(row))
        draft.category = "Food"
        assertEquals("Type an amount for each item", draft.splitProblem(row))
        draft.extras[0].amount = "60"
        assertEquals("Pick a category for each item", draft.splitProblem(row))
        draft.extras[0].label = "Transport"
        assertEquals("The items come to more than GHS 50.00", draft.splitProblem(row))
        assertFalse(draft.canSave(row, none, always = false))
        draft.extras[0].amount = "12.50"
        assertNull(draft.splitProblem(row))
        assertTrue(draft.canSave(row, none, always = false))
        assertEquals(37_50L, draft.firstAmount(row))
        assertEquals(listOf(item(1, 12_50, "Transport")), draft.itemsFor(7))
    }

    @Test
    fun `a saved split opens unchanged, and losing its last item is a change`() {
        val row = row("Food")
        val items = listOf(item(2, 5_00, "Data"), item(1, 10_00, "Transport", "Taxi"))
        val draft = draft(row, items)
        assertEquals(listOf("Transport", "Data"), draft.extras.map { it.label })
        assertFalse(draft.canSave(row, items, always = false))
        assertEquals("Saved", draft.saveWords(row, items, false))
        draft.extras.clear()
        assertTrue(draft.splitChanged(row, items))
        assertTrue(draft.canSave(row, items, always = false))
        assertEquals(none, draft.itemsFor(7))
    }
}
