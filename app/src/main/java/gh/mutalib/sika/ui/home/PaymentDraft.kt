package gh.mutalib.sika.ui.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Split
import gh.mutalib.sika.notify.PromptRules
import gh.mutalib.sika.parser.parseMoney
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.asPlainCedis

/** The one category that explains nothing by itself, so it is the one that always asks for words. */
private const val OTHER = "Other"

/**
 * What he has changed on a payment's sheet and not saved yet, and whether it can be saved.
 *
 * ⚠ **Nothing here writes. Only Save does.** Until 2026-09-01 every tap on a chip wrote straight
 * through: he tapped six times looking for a confirm, and each tap silently relabelled every row from
 * that name. A label is the one thing the SMS inbox can't rebuild, so it must not be one stray tap away.
 *
 * The current [row] and [items] are passed to each question instead of being kept, because the row can
 * change while the sheet is open: answering a gap on it saves at once.
 */
@Stable
internal class PaymentDraft(row: TransactionEntity, items: List<ItemEntity>) {
    var category by mutableStateOf(row.label)

    /** What was bought. On a split payment it is also the first item's name. */
    var note by mutableStateOf(row.note.orEmpty())

    /** The box for [note] hides behind a link until asked for: a box on every payment is paperwork. */
    private var noteOpened by mutableStateOf(!row.note.isNullOrBlank())

    /** The EXTRA items only. The first is [category] + [note], and takes what they leave. */
    val extras = mutableStateListOf<ItemDraft>().apply {
        addAll(items.sortedBy { it.position }.map { ItemDraft(it.amount.asPlainCedis(), it.label, it.name.orEmpty()) })
    }

    val splitting: Boolean get() = extras.isNotEmpty()
    val noteShown: Boolean get() = category == OTHER || noteOpened

    fun openNote() {
        noteOpened = true
    }

    /** Dropped when its box isn't on the screen, so the ledger never holds words he can't see. */
    val keptNote: String? get() = if (noteShown) note.trim().ifEmpty { null } else null

    fun firstAmount(row: TransactionEntity): Long = Split.firstAmount(row.amount, extras.map { it.pesewas ?: 0L })

    /** Why a split can't be saved yet, in words. Null when it can, or when there is no split. */
    fun splitProblem(row: TransactionEntity): String? = when {
        !splitting -> null
        category == null -> "Pick a category for the first item"
        extras.any { (it.pesewas ?: 0L) <= 0L } -> "Type an amount for each item"
        extras.any { it.label == null } -> "Pick a category for each item"
        firstAmount(row) <= 0L -> "The items come to more than ${row.amount.asCedis()}"
        else -> null
    }

    /** True when the split itself has to be written, including one that just lost its last extra item. */
    fun splitChanged(row: TransactionEntity, items: List<ItemEntity>): Boolean {
        if (!splitting && items.isEmpty()) return false
        val now = extras.map { Triple(it.pesewas, it.label, it.name.trim()) }
        val before = items.sortedBy { it.position }.map { Triple(it.amount, it.label, it.name.orEmpty()) }
        return category != row.label || now != before || note.trim() != row.note.orEmpty()
    }

    /**
     * Whether Save has anything to do.
     *
     * @param always the "Always label … this way" box, ticked and offered. Ticking it on a row that
     *   already has its category is worth saving, but not when a rule already says exactly this.
     */
    fun canSave(row: TransactionEntity, items: List<ItemEntity>, always: Boolean): Boolean {
        if (splitChanged(row, items)) return splitProblem(row) == null
        return (category != null && category != row.label) ||
            (noteShown && note.trim() != row.note.orEmpty()) ||
            (always && !splitting && PromptRules.tickTeachesSomething(row.label, row.labelSource, category))
    }

    /** What the Save button says. ⚠ "Pick a category" is a lie when one is already picked. */
    fun saveWords(row: TransactionEntity, items: List<ItemEntity>, canSave: Boolean): String {
        val problem = splitProblem(row)
        return when {
            canSave -> "Save"
            problem != null && splitChanged(row, items) -> problem
            splitting && category != null -> "Saved"
            category != null -> "Saved as $category"
            row.direction == Direction.IN -> "Pick where it came from"
            else -> "Pick a category, or write what it was"
        }
    }

    fun itemsFor(rowId: Long): List<ItemEntity> = extras.mapIndexed { i, item ->
        ItemEntity(
            transactionId = rowId,
            position = i + 1,
            name = item.name.trim().ifEmpty { null },
            label = item.label.orEmpty(),
            amount = item.pesewas ?: 0L,
        )
    }
}

/** One extra item while the sheet is open. Text, not pesewas, because it is what is being typed. */
@Stable
internal class ItemDraft(amount: String = "", label: String? = null, name: String = "") {
    var amount by mutableStateOf(amount)
    var label by mutableStateOf(label)
    var name by mutableStateOf(name)

    /** Read with the same rules as an amount in a money text. Null until it is an amount. */
    val pesewas: Long? get() = parseMoney(amount.trim().ifEmpty { null })
}
