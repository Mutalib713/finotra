package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.TransactionEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the one-tap widget asks (PLAN W3, 2026-12-22), worked out without Android.
 *
 * In plain words: the card shows the newest payment with no category and a few categories to
 * tap. One tap files it. The card then says what it did and offers Undo, because a home screen
 * is easy to touch by accident: the notification asks for a second tap for the same reason
 * (his request, 2026-08-31), and here the way back is Undo instead.
 */
object OneTap {

    /** The last payment filed from the card: what Undo would put back. */
    data class Filed(val rowId: Long, val label: String, val at: Long)

    sealed interface State {
        /** "What was it for?", with the categories to tap. */
        data class Ask(val rowId: Long, val name: String, val amountText: String, val detail: String) : State

        /** "Filed under Food", with Undo. [waiting] of this month's payments still need a category. */
        data class Done(
            val rowId: Long,
            val name: String,
            val amountText: String,
            val label: String,
            val waiting: Int,
        ) : State

        /** Nothing is waiting. */
        data object Clear : State
    }

    /** How long "Filed under Food" stays before the card moves on at its next redraw. */
    private const val UNDO_FOR_MS = 10 * 60 * 1000L

    fun state(
        all: List<TransactionEntity>,
        items: Map<Long, List<ItemEntity>>,
        debts: DebtBook,
        filed: Filed?,
        now: Long,
        today: LocalDate,
        zone: ZoneId,
    ): State {
        // This month's only, as Home counts them: "3 more waiting" here and "3 still need a
        // category" there must be the same three, not every payment since the first text.
        val month = Period.monthOf(today)
        val waiting = all
            .filter { month.contains(dayOf(it, zone)) && HomeFigures.needsCategory(it, debts) }
            .sortedWith(compareByDescending<TransactionEntity> { it.occurredAt }.thenByDescending { it.id })

        // A payment that arrived after the tap is the better question, so it replaces the answer.
        val answered = filed?.takeIf { f -> now - f.at in 0..UNDO_FOR_MS && waiting.none { it.occurredAt > f.at } }
            ?.let { f -> all.firstOrNull { canUndo(it, items[it.id].orEmpty(), f) } }
        if (answered != null) {
            return State.Done(
                answered.id, RowFacts.who(answered), WidgetFigures.signed(answered), answered.label!!, waiting.size,
            )
        }

        val row = waiting.firstOrNull() ?: return State.Clear
        val name = RowFacts.who(row)
        val detail = listOfNotNull(
            RowFacts.flag(row),
            WidgetFigures.walletFor(row, all).takeIf { it != name },
            WidgetFigures.whenText(row, today, zone),
            "What was it for?",
        ).joinToString(" · ")
        return State.Ask(row.id, name, WidgetFigures.signed(row), detail)
    }

    private fun dayOf(row: TransactionEntity, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(row.occurredAt).atZone(zone).toLocalDate()

    /**
     * Whether Undo may still clear [row]'s category: only while it is exactly what the tap left.
     * Changed since, or split into items, and it is a newer decision that Undo must not touch.
     */
    fun canUndo(row: TransactionEntity, extras: List<ItemEntity>, filed: Filed): Boolean =
        row.id == filed.rowId && row.label == filed.label && row.labelSource == LabelSource.PROMPT && extras.isEmpty()

    /** The categories on the buttons: the first few in his own order, as in the notification. */
    fun choices(categories: List<CategoryEntity>, count: Int): List<String> =
        categories.filter { !it.isHidden && !it.forMoneyIn }.sortedBy { it.sortOrder }.take(count).map { it.name }
}
