package gh.mutalib.sika.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import gh.mutalib.sika.parser.Direction

// The tables for cash typed by hand.

/**
 * One amount of PHYSICAL cash, typed by Mutalib (PLAN C1, schema 10).
 *
 * His words, 2026-12-07: *"if i have physical cash is different from when i have momo"*. So cash
 * is a pocket of its own, and every row here is one he typed — no SMS stands behind any of them.
 *
 * ⚠ **A table of its own, never a row in `transactions`.** Everything MoMo-only reads that table
 * and nothing else: reconciliation (Sacred Rule 3), the gap card, the balance chart, MTN's fees,
 * the review queue, the inbox sweep and the txId dedupe (Sacred Rule 4). Keeping cash out of it
 * means none of them can ever see a cash row, by construction rather than by a filter each one
 * would have to remember. A cash row also has none of the things `transactions` requires — no
 * MTN id, no SMS body (Sacred Rule 6), no SMS timestamp (Sacred Rule 5) — and faking them would
 * be the first lie in a ledger whose point is that it does not lie.
 *
 * ⚠ **[uid] is the backup's dedupe key**, the job `txId` does for MoMo. It is made once, when
 * the entry is typed, and never changes, so restoring the same file twice adds nothing the
 * second time. The local [id] means nothing on another phone.
 *
 * Money is pesewas, like everywhere else. [amount] is always more than zero; [direction] says
 * whether it was spent (`OUT`) or received (`IN`).
 */
@Entity(
    tableName = "cash_entries",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["occurredAt"]),
    ],
)
data class CashEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Random, made when typed. What a backup matches on. */
    val uid: String,
    /** When the money moved, as he typed it (defaults to the moment he opened the form). */
    val occurredAt: Long,
    val direction: Direction,
    /** Pesewas, always more than zero. */
    val amount: Long,
    /**
     * Spent: a category from the SAME spending list MoMo uses, so cash counts toward Food the
     * way a MoMo payment does. Received: a money-in label when that Settings switch is on, else
     * null. A name, like [TransactionEntity.label].
     */
    val label: String? = null,
    /** What it was — "Rice", "Kenkey from the junction". Optional. */
    val note: String? = null,
    /** When the row was first saved. Not shown; kept so an edit history question can be answered. */
    val createdAt: Long,
)

/**
 * The cash he had when he started typing cash in (PLAN C1, schema 10). One row at most.
 *
 * ⚠ **What makes "cash left" possible, and the only reason it is a figure at all.** Sika cannot
 * count the notes in his pocket. Cash left is this amount plus every typed amount received,
 * minus every typed amount spent — arithmetic on what he typed, never a measurement, and the
 * screens say so.
 */
@Entity(tableName = "cash_start")
data class CashStartEntity(
    /** Always 1: there is one physical-cash pocket. */
    @PrimaryKey val id: Int = 1,
    /** Pesewas, zero or more. */
    val amount: Long,
    /** When he set it. Shown as "Starting cash, set 8 Dec". */
    val setAt: Long,
)
