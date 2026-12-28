package gh.mutalib.sika.parser

/** Which way the money went. */
enum class Direction {
    IN, OUT;

    /** The other way. The automatic reader's guess can be turned round by the balance chain (W2-8). */
    fun opposite(): Direction = if (this == IN) OUT else IN
}

/**
 * Which message shape produced this row.
 *
 * Kept on the row rather than thrown away after parsing: when MTN reword one alert, this
 * says exactly which shape stopped matching and which rows came from it.
 *
 * ⚠ **Since PLAN W2 (2026-12-18) one enum holds every wallet's shapes**, each named after its
 * sender (`TELECEL_…`, `GCB_…`, `CALBANK_…`); the row's `wallet` says which sender it came
 * from. Code that cares what KIND of move it was (an agent cash-out, an agent deposit) asks
 * [isCashOut] / [isCashIn], never `== CASH_OUT`, so a Telecel withdrawal is treated like an
 * MTN cash-out everywhere.
 *
 * ⚠ Stored by name. An older Sika build cannot read a row with a shape it does not know, so a
 * backup holding one restores only on this build or later.
 *
 * @param isCashOut money taken as notes at an agent: never auto-named, always asked about.
 * @param isCashIn notes handed in at an agent: the agent says nothing about where it came from.
 * @param isAuto read by the automatic reader or a learned correction (PLAN W2-8), not by a
 * hand-written shape: its reading is confirmed only by the balance chain (Sacred Rule 7).
 */
enum class Shape(val isCashOut: Boolean = false, val isCashIn: Boolean = false, val isAuto: Boolean = false) {
    /** `Payment made for GHS x to y …` — money sent to a person or a shop. */
    PAYMENT_MADE,

    /** `Payment received for GHS x from y …` — money arriving. */
    PAYMENT_RECEIVED,

    /** `Cash Out made for GHSx to y …` — cash taken at an agent. The blind spot. */
    CASH_OUT(isCashOut = true),

    /** `Your payment of GHS x to MTN AIRTIME has been completed …` — airtime, bundles, bills. */
    BILL_AIRTIME,

    /**
     * `Payment for GHSx to y .Current Balance: …` — the commonest outgoing shape in
     * Mutalib's real inbox (×20). Bank transfers, other networks, bills, bundles.
     */
    PAYMENT_FOR,

    /** `Cash In received for GHS x from y. Current Balance GHS …` — a deposit at an agent. */
    CASH_IN(isCashIn = true),

    /** `You have transferred GHS x to y from your mobile money account …` — cross-network. */
    TRANSFER,

    /** `Y'ello. You have Paid GHS x to Merchant nnn …` — MoMoPay at a till. */
    MERCHANT_PAY,

    /**
     * `An amount of GHS x has been credited to your mobile money account. Message:… Your new
     * balance: …` — money paid in by an organisation, e.g. a foundation paying a stipend.
     * Found on his Pixel 2026-12-19, sitting in the review queue. The payer's message is the
     * only thing naming who paid, so it becomes the counterparty.
     *
     * ⚠ Stored by name. An older Sika build cannot read a row with this shape (it does not
     * know the name), so restore a backup that holds one only on this build or later.
     */
    CREDITED,

    // ---- Telecel Cash, sender `T-CASH` (PLAN W2-2, his texts of 2026-12-18) ----
    // Every one but interest opens with Telecel's 16-digit id: `0000010000000001 confirmed.`

    /** `… Your bundle purchase request of GHSx on <date> has been received …` — out (×74). */
    TELECEL_BUNDLE,

    /** `… Your voice bundle purchase request of GHSx to <number> …` — out. */
    TELECEL_VOICE_BUNDLE,

    /** `… GHSx sent to <number> - <name> on …` — out, with `You were charged` and the E-levy. */
    TELECEL_SENT,

    /** `… You bought GHSx of airtime for <number> …` — out. */
    TELECEL_AIRTIME,

    /** `… GHSx paid to <merchant> on …` — out, with fee, E-levy and a Reference. */
    TELECEL_PAID,

    /** `… You have withdrawn GHSx from <agent> on …` — notes taken at an agent. */
    TELECEL_WITHDRAWN(isCashOut = true),

    /** `… You have received GHSx from <who> on …` — in; from MTN it names `Transfer From:`. */
    TELECEL_RECEIVED,

    /** `… You have received GHSx as payment from Quick Pay on …` — in. */
    TELECEL_QUICK_PAY,

    /** `… On <date> at <time>, a deposit of GHSx was made to your account from <who>.` — in. */
    TELECEL_DEPOSIT(isCashIn = true),

    /** `Dear customer, you have received GHSx from Telecel Cash as interest …` — in, NO id. */
    TELECEL_INTEREST,

    /** `… Sorry, your data bundle purchase was unsuccessful. Reversal of transaction …` — in. */
    TELECEL_REVERSAL,

    // ---- banks (PLAN W2-3). Neither writes a transaction id: the key is a fingerprint ----

    /** GCB `Hi … / Your A/C No:XXXX… / has been debited GHSx / Desc: … / Date: … / Bal: …` */
    GCB_DEBITED,

    /** The same GCB shape, `has been credited`. */
    GCB_CREDITED,

    /**
     * GCB `has been debited GHS-x` — a MINUS amount: a debit taken back, so money came IN.
     * Seen once, five minutes after the debit it undid, with the balance going up.
     */
    GCB_DEBIT_REVERSED,

    /** CalBank `A/C No.: … has been debited with GHS x on DD MON YYYY … Info: … Avail. bal: …` */
    CALBANK_DEBITED,

    /** The same CalBank shape, `has been credited with`. */
    CALBANK_CREDITED,

    // ---- senders with no hand-written reader (PLAN W2-8), always wallet OTHER ----

    /**
     * Read by the automatic reader ([AutoReader]): a guess, confirmed only when the sender's
     * balance chain agrees, and even then only its amount and direction (Sacred Rule 7).
     */
    AUTO_READ(isAuto = true),

    /**
     * Read by a correction he taught for this sender ("Fix this reading", [TemplateLearner]).
     * Still checked by the balance chain like any automatic reading; never turned round by it,
     * because the direction is his.
     */
    AUTO_TEMPLATE(isAuto = true),
}

/**
 * One transaction, read out of one SMS. **No date field on purpose** — Sacred Rule 5:
 * the date comes from Android's own timestamp on the message, because only one of the four
 * known shapes carries a time at all. The parser never sees a date and cannot invent one.
 *
 * Every money value is pesewas. See [parseMoney].
 */
data class ParsedTransaction(
    /**
     * The sender's own id — MTN's, Telecel's — or, for a sender that writes none (GCB,
     * CalBank, Telecel interest), the fingerprint the parser built from the text.
     *
     * ⚠ **Not yet the stored key.** The row's key is [wallet]'s `dedupeKey` of this (Sacred
     * Rule 4, scoped to the wallet): the same for MTN, `TELECEL:` and so on in front for the
     * rest. `toEntity` applies it.
     */
    val txId: String,
    val shape: Shape,
    val direction: Direction,
    /** Always positive. [direction] carries the sign. */
    val amount: Long,
    /** Zero when MoMo charged nothing. Never null: a missing fee would break reconciliation. */
    val fee: Long,
    /** Null when the message writes `-`, which shape 1 does. Not the same as zero. */
    val tax: Long?,
    /** "MTN AIRTIME", an agent number, a person's name. As written, not cleaned up. */
    val counterparty: String,
    /** Null when absent or literally `-`. A hint for labelling, never the category itself. */
    val reference: String?,
    /** The balance MoMo reports afterwards. The anchor reconciliation walks. May be below zero for an overdrawn bank account. */
    val balanceAfter: Long?,
    /** Which wallet the text came from — decided by its sender, never its wording. */
    val wallet: Wallet = Wallet.MTN,
    /**
     * The account inside the wallet, as the sender masks it (`XXXX1234`, `100*******123`), or
     * null for a mobile-money wallet. He has two GCB accounts, each with its own balance, so
     * PLAN W2-4's balance chain must walk each account on its own.
     */
    val account: String? = null,
)

/**
 * What the parser returns. A sealed type rather than a nullable row, so that
 * "I could not read this" carries a reason and cannot be mistaken for "nothing happened".
 *
 * Sacred Rule 7: unparsed goes to the review queue. Never guessed, never dropped.
 */
sealed interface ParseResult {
    data class Parsed(val transaction: ParsedTransaction) : ParseResult

    /**
     * It looks like money — it carries a GHS amount **and** a transaction id — but no known
     * shape matched. **This is what the review queue is for.** Sacred Rule 7.
     *
     * [reason] is written for a human reading that queue, not for a log file.
     */
    data class Unrecognised(val reason: String) : ParseResult

    /**
     * Not a transaction at all: an OTP, a fraud warning, a bundle advert.
     *
     * ⚠ **A distinct case from [Unrecognised], and the distinction was learned from real
     * data.** The first sweep of Mutalib's inbox on 2026-08-30 found 465 messages from
     * MoMo-ish senders, of which only 118 were transactions. Treating the other 347 as
     * "could not read" filed every MTN advert into the review queue as though it might be
     * money, burying the handful of messages that genuinely need a human.
     *
     * A review queue full of adverts is a review queue nobody opens, and then Sacred
     * Rule 7 quietly stops working. These are dropped, not queued.
     */
    data class NotATransaction(val reason: String) : ParseResult
}
