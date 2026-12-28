package gh.mutalib.sika.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet

// The table of payments: one row for each money text.

/** Where a row's label came from. Kept so the app never overwrites a human's decision. */
enum class LabelSource {
    /** Nothing has labelled it yet. */
    NONE,

    /** A learned counterparty rule applied it. Safe to re-apply if the rule changes. */
    AUTO_RULE,

    /** Mutalib set it by hand. **Never overwritten by a rule.** */
    MANUAL,

    /** Answered from the cash-out notification. Also a human decision. */
    PROMPT,

    /**
     * Guessed from a word in the reference or the counterparty — see [gh.mutalib.sika.ledger.Keywords].
     *
     * ⚠ **The weakest source there is, and the only one derived from language rather than
     * from a decision.** It may only ever fill a row that has no label at all: a rule, a
     * hand-set label and a prompt answer all outrank it.
     */
    AUTO_KEYWORD,
}

/** Whether this row's arithmetic agrees with the balance MoMo reported. Sacred Rule 3. */
enum class Reconciled {
    /** Not checked yet — a new row before the pass runs. */
    UNCHECKED,

    /** `previous − amount − fee == balanceAfter`. Exact, because money is integer pesewas. */
    OK,

    /** It does not add up. Something is missing or misread, and the app says so. */
    GAP,

    /**
     * PLAN W2-4, his decision 2026-12-19: a bank said "debited", but the balance it printed is
     * the SAME as the previous alert's on that account, so by the bank's own figures no money
     * left. Not counted as spending unless he taps "Count it" ([TransactionEntity.countAnyway]).
     *
     * ⚠ Stored by name: an older build reads it as UNCHECKED (Backup) and the next pass sets it
     * again, because it is worked out from the texts every time, never typed.
     */
    UNMOVED,
}

/**
 * One transaction: MTN MoMo, and since PLAN W2 (schema 13) Telecel Cash, GCB Bank or CalBank —
 * [wallet] says which.
 *
 * **[txId] carries a unique index, and that is the whole dedupe story** (Sacred Rule 4).
 * The inbox sweep re-reads every message on every launch, so without this one row would
 * become many and the totals would inflate silently.
 *
 * Every money field is pesewas — see `parser/Money.kt` for why it is not a Double.
 */
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["txId"], unique = true),
        // Every screen filters by time, and the reconciliation pass walks in this order.
        Index(value = ["occurredAt"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    /**
     * The dedupe key, scoped to the wallet (Sacred Rule 4, changed 2026-12-18) — see
     * [Wallet.dedupeKey]. For MTN it is MTN's own id, bare, exactly as before schema 13, so no
     * existing key, split item or debt line changed. For the others the wallet's name comes first:
     * `TELECEL:0000010000000001`, or a fingerprint where the sender writes no id:
     * `GCB:XXXX1234|2026-12-17 21:39|debited|1200|3152|ESERVICE BUNDLE CHARGE`.
     * Items, debts and backups point at a row by this, so it is never rewritten.
     */
    val txId: String,

    /**
     * Epoch millis, **from Android's timestamp on the SMS** — Sacred Rule 5. Only one of
     * the four known shapes carries a time in its text, so the message body is never
     * trusted for this.
     */
    val occurredAt: Long,

    val direction: Direction,
    val shape: Shape,

    /** Pesewas, always positive. [direction] carries the sign. */
    val amount: Long,
    val fee: Long,
    /** Null when the SMS wrote `-`. Not the same as zero. */
    val tax: Long?,

    val counterparty: String,
    val reference: String?,
    val balanceAfter: Long?,

    val label: String? = null,
    val labelSource: LabelSource = LabelSource.NONE,

    /**
     * What this particular payment was actually for, in Mutalib's own words.
     *
     * ⚠ **A note is not a category, and keeping them apart is the whole point.** His
     * distinction, 2026-09-01: the `+` is for things he pays for repeatedly; a laptop repair
     * or a birthday is a one-off that deserves a description without becoming a category.
     *
     * Before this the only ways to describe a transaction were to file it under `Other`,
     * which loses the information, or to invent a category, which then sits in the breakdown
     * forever holding a single transaction. Do that a few times and the category list stops
     * meaning anything.
     *
     * So a note belongs to exactly one row. It never appears in the breakdown, never becomes
     * a learn-once rule, and never affects a total.
     *
     * ⚠ **Since PLAN S1 (2026-12-07) this is also the first item's NAME** — "Rice" on a
     * payment filed under Food. His pick: one box, not two. It shows under every category now,
     * tucked behind an "Add what you bought" link, and stays open under Other as before.
     */
    val note: String? = null,

    /**
     * What the money that never got a message actually was, in Mutalib's own words.
     *
     * ⚠ **Only ever set on a row flagged [Reconciled.GAP]**, and it explains the *hole before
     * this row*, not this row itself. His instruction, 2026-09-01: *"if the user remembers he
     * can do something about it… I might remember what I did"*. He is right that an app which
     * says "GHS 20.00 is missing" and offers nothing else is only half useful.
     *
     * ⚠ **Writing this does NOT clear the gap, and does not move the money into any total.**
     * The flag is a fact about messages — MTN sent none — and remains true however well you
     * remember the purchase. Clearing it on an explanation would mean the reconciliation
     * check quietly passing on evidence that was typed rather than measured, which is the one
     * thing this app must never do. What the note buys is that Home stops asking, and that
     * six months later the amount has a name attached to it.
     *
     * Whether an explained gap should ALSO become a spendable amount in the category
     * breakdown was left open here until 2026-09-03. It is now [gapCategory]'s job.
     */
    val gapNote: String? = null,

    /**
     * How far the balance moved beyond what the messages account for, in pesewas.
     *
     * ⚠ **Persisted so the breakdown can use it, not because reconciliation needs it.** The
     * reconciler computes this difference every run and used to throw it away, keeping only
     * the GAP flag. Nothing that only reads transactions — `summarise` in particular — could
     * therefore see how *much* was missing, so a gap could never appear in a category total
     * however well it was explained.
     *
     * Always about the hole *before* this row. ⚠ **SIGNED since 2026-12-06 (review S4)**:
     * negative means the balance fell with no message (money left), positive means it rose
     * with none (money arrived). It used to be stored as a size only, which reported money
     * that arrived as money that left. Rows written before then are rewritten by the next
     * ReconcilePass.
     */
    val gapAmount: Long? = null,

    /**
     * Which category the remembered money should count toward, if the answer is known.
     *
     * ⚠ **This is the one place Sika lets a figure into a total that no message proves.**
     * Mutalib's decision, 2026-09-03, after being shown the trade: he took "count it and mark
     * it" over leaving the money out, and over counting it silently. The marking is the
     * condition on which it was agreed and is not decoration — see [PeriodSummary.fromBalance]
     * and `CategorySlice.fromBalance`, which carry it all the way to the screen so no total is
     * ever shown as measured when part of it is remembered.
     *
     * ⚠ **Setting this does NOT clear the GAP flag.** MTN still sent no message, and that
     * stays true however confidently the purchase is recalled. Reconciliation keeps reporting
     * it; what changes is only that the amount now has somewhere to go.
     *
     * ⚠ **Null and "no category" mean the same here**, deliberately: an explained gap with no
     * category chosen stays out of every total, exactly as before this column existed.
     */
    val gapCategory: String? = null,

    /**
     * The original SMS, kept verbatim — Sacred Rule 6.
     *
     * This is what makes a parser fix retroactive: correct a pattern, re-run it over
     * stored bodies, and every row it once got wrong is repaired. Without it a fix only
     * helps future messages and the bad history stays bad forever.
     */
    val rawBody: String,

    /** False means it sits in the review queue. Never guessed at — Sacred Rule 7. */
    val parsedOk: Boolean = true,

    val reconciled: Reconciled = Reconciled.UNCHECKED,

    /**
     * Which wallet this row belongs to (PLAN W2-1, schema 13). Every row before schema 13 is
     * MTN — the migration's default, and true, because MTN's was the only sender ever read.
     *
     * ⚠ **One wallet's balance is never the next step in another's.** Until PLAN W2-4 makes the
     * balance check per wallet, `Reconciler` walks MTN rows only.
     */
    @ColumnInfo(defaultValue = "MTN")
    val wallet: Wallet = Wallet.MTN,

    /**
     * The SMS address the text came from (`MobileMoney`, `T-CASH`, `GCB Bank`…), as Android
     * gave it. Null on rows written before schema 13 (all of them MTN's `MobileMoney`).
     * Needed for [Wallet.OTHER] (PLAN W2-8), where the sender is the only thing naming the
     * wallet, and to re-read a queued text with the right parser.
     */
    val sender: String? = null,

    /**
     * The account inside the wallet, masked as the sender writes it (`XXXX1234`), or null.
     * Banks only: he has two GCB accounts and each keeps its own balance.
     */
    val account: String? = null,

    /**
     * PLAN W2-4 (schema 14): he tapped "Count it" on a bank debit the chain marked
     * [Reconciled.UNMOVED], saying the money really did leave. Reversible: "Don't count it"
     * puts it back to false. Meaningless on any other row, and ignored there.
     */
    @ColumnInfo(defaultValue = "0")
    val countAnyway: Boolean = false,

    /**
     * PLAN W2-5 (schema 14): the dedupe key ([txId]) of the other half of an own move, "Moved
     * between my wallets" — an out on one wallet and the same amount in on another, minutes
     * apart, the in side naming him. Both rows carry the other's key. Null = not a move.
     *
     * ⚠ By `txId`, never by row id, like debts and split items: a restore on another phone
     * still finds the partner.
     */
    val moveWith: String? = null,

    /**
     * PLAN W2-5 (schema 14): he undid a "Moved between my wallets" match on this row. The
     * matcher never pairs this row again, so an undo cannot be silently re-done on the next
     * sweep. Set on both rows of the pair he undid.
     */
    @ColumnInfo(defaultValue = "0")
    val moveUndone: Boolean = false,

    /**
     * PLAN W2-8 (schema 15): how far an AUTOMATIC reading is trusted (Sacred Rule 7). Null on
     * every row a hand-written reader read — those are trusted as before. Set only on
     * [Shape.isAuto] rows, and worked out again by every balance pass (`ledger/AutoCheck`),
     * never typed.
     */
    val readCheck: ReadCheck? = null,

    /**
     * PLAN W2-8 (schema 15): the automatic reader guessed the direction, the balance chain only
     * added up the other way, so the row was turned round. Kept so the screen can say "Sika
     * turned this round because the balance only adds up that way", and so the next pass starts
     * from the reader's own guess again rather than from its own earlier flip.
     */
    @ColumnInfo(defaultValue = "0")
    val directionFlipped: Boolean = false,

    /**
     * PLAN A2 (schema 16): the SIM the text came in on, as this phone numbers it. Null when Android did not
     * say (a text moved from another phone, or a row from before schema 16 that has left the inbox).
     */
    val simId: Int? = null,

    /** PLAN A2: which of its sender's accounts this is on. 0 is the first, and the only one most people have. */
    @ColumnInfo(defaultValue = "0")
    val line: Int = 0,

    /** PLAN A2: how [line] is known. Null while the sender has one account. */
    val lineBy: LineBy? = null,
)

/**
 * How far an automatic reading is trusted (PLAN W2-8, Sacred Rule 7 changed 2026-12-18).
 *
 * ⚠ **There is no "confirmed" for the whole row, on purpose.** A balance that adds up proves the
 * amount and the direction (the arithmetic used them), and nothing else: the name, the reference
 * and the label are still the reader's guess (PLAN W2, point 4). The name of the value says so.
 */
enum class ReadCheck {
    /** Counted, but flagged on screen and editable: the balance chain has not agreed (yet). */
    GUESSED,

    /** The sender's own balance chain agrees: the amount and direction are right. The name may not be. */
    AMOUNT_AND_DIRECTION,
}
