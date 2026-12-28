package gh.mutalib.sika.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import gh.mutalib.sika.parser.Direction

// The tables for categories, learned rules, announced limits and split items.

/**
 * The learn-once table. Label `MTN AIRTIME` as Airtime once and every later message from
 * that counterparty labels itself.
 *
 * This is what stops label rot — risk #2. The correcting work has to shrink toward zero on
 * its own, or the reports quietly stop meaning anything by week five.
 */
@Entity(tableName = "rules", primaryKeys = ["counterparty", "direction"])
data class RuleEntity(
    /** The counterparty, exactly as MoMo writes it. Half the key; [direction] is the other half. */
    val counterparty: String,
    val label: String,
    val createdAt: Long,
    /**
     * Which way the money goes for this rule to apply (PLAN I1, schema 7).
     *
     * ⚠ **One rule per party PER DIRECTION.** Seven people on his phone are both paid and paid
     * by (measured 2026-12-06), and a rule keyed on the name alone filed money he RECEIVED from
     * them under the category he had chosen for paying them: 3 incoming rows read "Airtime",
     * 4 read "Other". Every rule written before schema 7 was taught on a payment, so the
     * migration makes them all [Direction.OUT].
     */
    val direction: Direction = Direction.OUT,
)

/**
 * A spending category. **A table, not a hardcoded list**, so the `+` button can add one
 * from anywhere a category is chosen.
 */
@Entity(
    tableName = "categories",
    // ⚠ Unique per list, not across both (schema 7): spending and money in each have an
    // "Other", and a money-in "Work" must not be refused because a spending "Work" exists.
    indices = [Index(value = ["forMoneyIn", "name"], unique = true)],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Drag order. Also decides the four quick options on the cash-out notification. */
    val sortOrder: Int,
    /** True for the nine seeded on first run. */
    val isDefault: Boolean = false,
    /** True only for `Other`: it cannot be renamed or deleted, and absorbs deletions. */
    val isProtected: Boolean = false,

    /**
     * Put away: still a real category, just no longer offered when labelling.
     *
     * ⚠ **This exists because deleting was the wrong idea, and Mutalib said so first**
     * (2026-09-01): *"if a user deletes a category when it's already being used it can cause
     * problems"*. He is right, and the plan before this was worse than he realised — it would
     * have moved every transaction to `Other`, which does not lose the money but does lose the
     * only record of what the money was for. Destroying information to tidy a list is a bad
     * trade, and it is not undoable.
     *
     * Hiding costs nothing and reverses in one tap. A hidden category:
     *   * disappears from the picker and from the cash-out notification's quick options,
     *   * keeps every transaction already filed under it, untouched,
     *   * still appears in reports, because the money was still spent.
     *
     * Deleting outright survives only for a category that has never labelled anything — see
     * `CategoryDao.deleteIfUnused`. Nothing can be lost by removing a name nothing points at.
     */
    val isHidden: Boolean = false,

    /**
     * True for a money-in label (Allowance, From family…), false for a spending category
     * (PLAN I1, schema 7). The two lists never mix: a payment is never offered "Allowance", and
     * money received is never offered "Food".
     *
     * ⚠ Labels are stored on a transaction by NAME, so both lists can hold an "Other". What
     * tells them apart on a row is the row's own direction, never the name.
     */
    @ColumnInfo(defaultValue = "0")
    val forMoneyIn: Boolean = false,

    /**
     * The most Mutalib wants to spend on this category in one calendar month, in pesewas, or
     * null for no limit (PLAN B1, schema 9). PROFILE §4 item 11: "am I overspending?"
     *
     * ⚠ **On the category row, not in a table of its own**, so a limit can never point at a
     * category that is gone: deleting the category deletes its limit with it, and nothing can
     * rename a category out from under it.
     *
     * ⚠ Spending categories only. Money in is not spending, so a money-in label never carries
     * one (`CategoryDao.setLimit` refuses it).
     *
     * ⚠ Null and "no limit" are the same thing, and a limit is always more than zero. A limit of
     * zero would put every payment over it, which is not a limit anyone sets on purpose.
     */
    val monthlyLimit: Long? = null,
)

/**
 * One budget alert already handled: [category] reached [level] percent of its limit in
 * [month] (PLAN B1, schema 9).
 *
 * ⚠ **This table is the whole "never twice" promise.** The primary key is the three columns
 * together and the insert is `IGNORE`, so a second attempt to record the same crossing returns
 * -1 and posts nothing. That holds even when the live SMS receiver and the inbox sweep check at
 * the same moment, which a flag in SharedPreferences could not promise.
 *
 * ⚠ **A row here means "this crossing has been dealt with", not "a notification was seen".**
 * It is written even when notifications are off, so switching them on later does not deliver a
 * pile of alerts about crossings that happened weeks ago.
 *
 * Not in the backup on purpose: it is a record of notifications on one phone. A restore marks
 * whatever is already crossed as handled instead (`BudgetAlert.check` with `notify = false`).
 */
@Entity(tableName = "budget_alerts", primaryKeys = ["month", "category", "level"])
data class BudgetAlertEntity(
    /** `2026-12`: `YearMonth.toString()`. Months run from the 1st to the last day. */
    val month: String,
    /** The spending category's name, as on [CategoryEntity.name]. */
    val category: String,
    /** 80 or 100 — see `ledger/Budget.kt`. */
    val level: Int,
)

/**
 * One EXTRA thing a payment bought, when Mutalib splits it (PLAN S1, schema 8).
 *
 * His words, 2026-12-07: *"i send 30 but i bought two different things"*.
 *
 * ⚠ **The payment row is always the FIRST item, and this table holds only the others.** The
 * first item is the transaction's own [TransactionEntity.label] (its category) and
 * [TransactionEntity.note] (what it was, "Rice"), and its amount is never stored: it is the
 * payment's amount minus every extra item here (`ledger/Split.kt`). Two things follow:
 *  * a payment that was never split has no rows here and behaves exactly as it did before
 *    schema 8 — every screen that reads `label` keeps working untouched;
 *  * a split **cannot** fail to add up, because the one amount that could disagree is worked
 *    out rather than typed. His answer, 2026-12-07: "the first item takes the rest".
 *
 * ⚠ **MTN's fee stays with the first item** (his answer, 2026-12-07). Items add up to
 * `amount`, never to `amount + fee`; the report puts the fee and tax under the first item's
 * category, so the categories still add up to Total spent.
 *
 * ⚠ **Keyed on the transaction's local [transactionId], with no SQL foreign key.** Deleting a
 * transaction deletes its items in the same DAO call ([ItemDao]); a backup writes MTN's txId
 * instead, because local ids mean nothing on another install.
 */
@Entity(
    tableName = "items",
    indices = [Index(value = ["transactionId"])],
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    /** 1, 2, 3… in the order he added them. The payment itself is item 0. */
    val position: Int,
    /** What it was — "Trotro". Optional: null means he did not say. */
    val name: String? = null,
    /** A spending category name, like [TransactionEntity.label]. Always set on an item. */
    val label: String,
    /** Pesewas, always more than zero. */
    val amount: Long,
)
