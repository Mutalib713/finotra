package gh.mutalib.sika.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import gh.mutalib.sika.parser.Direction

// The table for who owes whom.

/**
 * What one line of a debt says happened (PLAN D1, schema 12).
 *
 * Two kinds OPEN a debt and two pay one back, in each direction:
 *  * [LENT] — he gave someone money; they owe him. Closed by [REPAID_TO_ME].
 *  * [BORROWED] — someone gave him money; he owes them. Closed by [REPAID_BY_ME].
 *
 * ⚠ Stored by NAME, like every enum here, so reordering these can never turn a loan into a
 * repayment on a phone that already has rows.
 *
 * @param momoDirection which way a MoMo payment has to go to carry this kind: lending and paying
 * back what he owes are money OUT; being paid back and borrowing are money IN.
 */
enum class DebtKind(val momoDirection: Direction) {
    LENT(Direction.OUT),
    BORROWED(Direction.IN),
    REPAID_TO_ME(Direction.IN),
    REPAID_BY_ME(Direction.OUT),
}

/**
 * One line in the record of who owes whom (PLAN D1, schema 12).
 *
 * His plan, 2026-12-07: mark a payment as lent or borrowed, match it when the money comes back,
 * and share a bill with friends. One table holds all of it, one row per thing that happened:
 * "lent Ama GHS 40", "Ama paid back GHS 20". What a person owes is worked out from their rows
 * (`ledger/Debts.kt`): lent − paid back to him, and borrowed − paid back by him, each never
 * below zero.
 *
 * ⚠ **Two sources, and every screen says which.** [txId] set: the line came from a MoMo payment
 * he marked ("I lent this"), and that part of the payment leaves his spending (or his money in).
 * [txId] null: he typed it — cash lent, money borrowed, a debt from before Sika — and it is marked
 * "Typed", like C1's cash. A typed line moves no total and no pocket: it is a record.
 *
 * ⚠ **Linked by MTN's [txId], never by the local row id**, so a backup restored onto another
 * phone (where the same payment gets a different id) still finds the payment it belongs to.
 *
 * ⚠ **[uid] is the backup's dedupe key**, as for cash and goals: made once, never changed, so
 * restoring the same file twice adds nothing the second time.
 *
 * Money is pesewas. [amount] is always more than zero.
 */
@Entity(
    tableName = "debts",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["txId"]),
    ],
)
data class DebtEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Random, made when saved. What a backup matches on. */
    val uid: String,
    /** Who — "Ama", "Kofi Mensah". His words, trimmed. Matched without case or extra spaces. */
    val person: String,
    val kind: DebtKind,
    /** Pesewas, always more than zero. */
    val amount: Long,
    /** When it happened: the MoMo payment's own time when linked, else the day he typed. */
    val occurredAt: Long,
    /** MTN's id of the MoMo payment this part of, or null when typed by hand. */
    val txId: String? = null,
    /** Optional: "for the trotro", "shared kenkey". */
    val note: String? = null,
    val createdAt: Long,
)
