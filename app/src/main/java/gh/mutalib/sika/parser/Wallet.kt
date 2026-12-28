package gh.mutalib.sika.parser

/** MTN Ghana's transaction sender ID. Measured from the real inbox on 2026-08-30, not guessed. */
const val MTN_SENDER = "MobileMoney"

/** Telecel Cash's money sender ID, measured on his phone 2026-12-18 (171 texts). */
const val TELECEL_SENDER = "T-CASH"

/** GCB Bank's alert sender ID, measured on his phone 2026-12-18 (209 texts). */
const val GCB_SENDER = "GCB Bank"

/** CalBank's alert sender ID, measured on his phone 2026-12-18. */
const val CALBANK_SENDER = "CalBank"

/**
 * Which pot of money a row belongs to (PLAN W2-1, schema 13).
 *
 * In plain words: until 2026-12-18 Sika only knew one wallet, MTN MoMo, so every row was
 * implicitly MTN. Now a text can come from Telecel Cash or a bank too, and two things must never
 * mix: one wallet's transaction ids with another's (Sacred Rule 4), and one wallet's balance with
 * another's (Sacred Rule 3 — a Telecel balance is not the next step in the MTN balance chain).
 *
 * The wallet is decided by **who sent the text** (the SMS address), never by its wording: a
 * stranger cannot change the sender of a text, but can type almost anything into its body.
 *
 * ⚠ **Stored by NAME**, like every enum in the database, so reordering these never turns a
 * Telecel row into a GCB one.
 *
 * @param sender the exact SMS address this wallet's texts come from, or null for [OTHER].
 */
enum class Wallet(
    val sender: String?,
    /** What the report and the rows call it: "MTN MoMo", "Telecel Cash", "GCB Bank". */
    val title: String,
    /** The short name a sentence uses: "GCB said debited…", "MTN sent no message". */
    val short: String,
    /**
     * Whether the network's own send time on its texts (`date_sent`) can be trusted as the moment
     * the money moved. PLAN W2-4, measured on his phone 2026-12-19: on 156 of Telecel's 171 texts
     * `date_sent` is about TWO HOURS before the phone received the text and before the time
     * Telecel writes in the text itself, so a Telecel row dated by it lands on the wrong hour, and
     * near midnight on the wrong day. MTN's and GCB's agree with the phone to within a minute.
     * False = correct the send time by the whole hours it is behind the phone's receipt time
     * (`SmsInbox.timeFor`): still Android's clocks, never the message text (Sacred Rule 5).
     */
    val trustsNetworkClock: Boolean = true,
) {
    MTN(MTN_SENDER, "MTN MoMo", "MTN"),
    TELECEL(TELECEL_SENDER, "Telecel Cash", "Telecel", trustsNetworkClock = false),
    GCB(GCB_SENDER, "GCB Bank", "GCB"),
    CALBANK(CALBANK_SENDER, "CalBank", "CalBank"),

    /**
     * Room for PLAN W2-8: a sender nobody has written a parser for, read by the automatic
     * reader. Which sender it was lives in the row's `sender` column, and it is part of the
     * dedupe key (see [dedupeKey]), so two unknown banks can never share an id.
     *
     * ⚠ Nothing produces this yet: W2-4 reads the four built-in senders only, and W2-8 adds the
     * automatic reader for the rest.
     */
    OTHER(null, "Other sender", "The sender"),
    ;

    /** A bank: one wallet can hold several accounts, each with its own balance (`account`). */
    val isBank: Boolean get() = this == GCB || this == CALBANK

    /**
     * The key a row is deduplicated on — Sacred Rule 4, "scoped to that wallet".
     *
     * ⚠ **MTN keeps its bare id**, exactly as every row before schema 13 stored it. That is
     * what lets the upgrade touch no existing key at all: every MTN row, every split item and
     * every debt line that points at one by `txId` keeps working, and an old backup restores to
     * the same keys. Every other wallet's key carries its name in front (`TELECEL:000…`,
     * `GCB:XXXX1234|…`), so a Telecel id and an MTN id can never collide, even if one day they
     * are the same digits.
     *
     * @param ownKey the sender's own transaction id, or, for a sender that writes none (GCB,
     * CalBank, Telecel interest), the fingerprint the parser built.
     * @param sender the SMS address; only [OTHER] uses it.
     */
    fun dedupeKey(ownKey: String, sender: String? = this.sender): String = when (this) {
        MTN -> ownKey
        OTHER -> "OTHER:${sender.orEmpty().trim()}:$ownKey"
        else -> "$name:$ownKey"
    }

    companion object {
        /**
         * The wallet for an SMS address, or null when the sender is not one Sika knows.
         * Exact match, ignoring case and surrounding spaces — never a "contains" match, because
         * `MTN` or `GCB` also appear in advert senders that carry no money.
         */
        fun forSender(address: String?): Wallet? {
            val a = address?.trim() ?: return null
            return entries.firstOrNull { it.sender?.equals(a, ignoreCase = true) == true }
        }
    }
}
