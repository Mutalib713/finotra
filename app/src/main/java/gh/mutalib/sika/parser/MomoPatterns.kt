package gh.mutalib.sika.parser

// The patterns MomoParser finds an MTN text's figures with, and how it judges a text it cannot read.

/**
 * The balance MoMo reports afterwards — the anchor the whole reconciliation walk depends on.
 *
 * Two patterns, because MTN writes it both ways round. Almost every shape says
 * `Current Balance: GHS 64.15`, but the transfer message says **`Your new balance: 1234.56
 * GHS`** — number first, currency after. One message in the real inbox, and without the
 * second pattern it would silently store no balance at all, which reconciliation would
 * then read as a gap.
 */
internal fun findBalance(body: String): Long? =
    BALANCE.find(body)?.groupValues?.get(1)?.let(::parseMoney)
        ?: BALANCE_REVERSED.find(body)?.groupValues?.get(1)?.let(::parseMoney)

/**
 * Where MTN's opening words must sit: the very start, after an optional "Y'ello.". Review S3:
 * anything further in may have been typed by a stranger.
 */
internal const val OPENING = """^\s*(?:Y'?ello[.!]?\s*)?"""

/**
 * The digits of an amount, shared by every wallet's parser: `5`, `0.50`, `1,234.56`. A literal
 * `\.` before the fraction, never a class with a dot in it — see [AMOUNT] for why.
 */
internal const val MONEY_NUM = """(\d[\d,]*(?:\.\d{1,2})?)"""

/**
 * The number pattern every money field shares. Three things about it are deliberate:
 *
 * 1. `\s*` after GHS — the space is optional and **changes inside a single message**:
 *    `Payment made for GHS 5.00 … Fee charged: GHS0.50`.
 * 2. `[\d,]*` — amounts carry thousands separators once they pass a thousand cedis.
 * 3. **The fraction is `\.\d{1,2}`, never a character class.**
 *
 * ⚠ Point 3 is the trailing-full-stop landmine, and it is worth being precise about it
 * because the obvious explanation is wrong. `[\d.]+` — a class *containing* the dot — is
 * what swallowed the full stop in `Fee charged: GHS0.50.` and produced `"0.50."` on the
 * first run against real data. Writing the dot as a literal `\.` followed by digits makes
 * that impossible, since a full stop is not a digit.
 *
 * Proved by mutation on 2026-08-30: swapping this for `([\d.,]+)` makes
 * `shape 2 - cash out` fail with **expected:<50> but was:<0>** — and note the failure
 * mode. It does not crash. The fee silently becomes **zero**, which reconciliation would
 * then treat as correct arithmetic. That is precisely the silent wrongness Sacred Rule 3
 * exists to catch.
 */
internal const val AMOUNT = """GHS\s*$MONEY_NUM"""

/** Three labels for one field: `Fee was GHS 0.00`, `Fee charged: GHS0.50`, `TRANSACTION FEE: 0.00`. */
internal val FEE = Regex(
    """(?:Fee was\s+GHS\s*|Fee charged\s*:\s*GHS\s*|TRANSACTION FEE\s*:\s*)(\d[\d,]*(?:\.\d{1,2})?)""",
    IGNORE,
)

/**
 * Two labels — `Your new balance:` and `Current Balance:` — and the colon is **optional**.
 *
 * The Cash In shape writes `Current Balance GHS 302.05` with no colon at all, which is why
 * all seven deposits stored no balance until this was measured.
 */
private val BALANCE = Regex(
    """(?:Your new balance|Current Balance)\s*:?\s*GHS\s*(\d[\d,]*(?:\.\d{1,2})?)""",
    IGNORE,
)

/** The transfer shape only: `Your new balance: 1234.56 GHS`. See [findBalance]. */
private val BALANCE_REVERSED = Regex(
    """(?:Your new balance|Current Balance)\s*:?\s*(\d[\d,]*(?:\.\d{1,2})?)\s*GHS""",
    IGNORE,
)

/** Two labels, differing in capitalisation too: `Financial Transaction Id` and `Transaction ID`. */
// ⚠ `(?<!External\s)`: airtime receipts end "Financial Transaction Id: X. External
// Transaction Id: Y." and the external one is a different system's number. Harmless while
// the FIRST id was taken; since review S3 takes the LAST, it has to be excluded by name.
internal val TX_ID = Regex("""(?<!External\s)(?:Financial Transaction Id|Transaction ID)\s*:\s*(\d+)""", IGNORE)

/**
 * Captures `-` as well as a number, so [parseMoney] can reject it and yield null — a tax
 * nobody stated is a different fact from a tax of zero.
 *
 * Four spellings in real messages: `Tax was GHS -`, `Tax charged: 0`, `Tax charged: GHS 0`,
 * and `Tax Charged 0` **with no colon whatsoever**.
 */
internal val TAX = Regex(
    """(?:Tax was\s+GHS\s*|Tax charged\s*:?\s*GHS\s*|Tax charged\s*:?\s*)(-|\d[\d,]*(?:\.\d{1,2})?)""",
    IGNORE,
)

/**
 * Does this message carry money at all?
 *
 * The test for whether an unmatched message belongs in the review queue. It needs an amount
 * **and** a sign that money moved, because MTN's adverts quote amounts freely — *"enjoy an
 * overdraft of up to GHS 1,800"* — so an amount on its own proves nothing.
 *
 * ⚠ **Widened 2026-12-06 (PLAN T1), and the old rule lost money silently.** It was a `GHS`
 * amount AND a transaction id, nothing else. A real payment written `GH¢`, or one MTN sent
 * without an id, failed it, was filed as "not a transaction" and left no trace anywhere —
 * the likely route for the odd MTN message Mutalib remembers Sika never reading. Now:
 *  - the amount may be spelled `GHS`, `GH¢`, `GH₵`, `GHC`, or written before `cedis`;
 *  - the sign of money moving may be a transaction id OR a stated balance with a number.
 *    Every real transaction states the new balance; adverts tell you to *check* it.
 * Erring this way costs a message in the review queue; erring the other way costs money
 * nobody ever sees. And what is still judged not-money is listed, not discarded — see
 * `SetAside`.
 */
private fun looksLikeMoney(body: String, moreSigns: List<Regex>): Boolean =
    HAS_AMOUNT.containsMatchIn(body) &&
        (TX_ID.containsMatchIn(body) || LOOSE_TX_ID.containsMatchIn(body) ||
            STATED_BALANCE.containsMatchIn(body) || moreSigns.any { it.containsMatchIn(body) })

/**
 * What every wallet's parser returns when no shape of its own matched: the review queue if it
 * looks like money (Sacred Rule 7), otherwise "not a transaction" with the reason.
 *
 * @param moreSigns a wallet's own signs that money moved, beyond the shared ones — Telecel's
 * 16-digit id at the start, a bank's `Bal:`. Each can only push a text INTO the queue.
 */
internal fun unmatched(raw: String, moreSigns: List<Regex> = emptyList()): ParseResult = when {
    looksLikeMoney(raw, moreSigns) -> ParseResult.Unrecognised(
        "Carries an amount and a transaction ID or balance, but no known shape matched.",
    )
    HAS_AMOUNT.containsMatchIn(raw) -> ParseResult.NotATransaction(
        "Mentions an amount, but no transaction ID and no balance — read as an advert.",
    )
    else -> ParseResult.NotATransaction("No amount in it — not a transaction.")
}

private const val CURRENCY = """(?:GHS|GH₵|GH¢|GHC|GH\s?C\b)"""

private val HAS_AMOUNT = Regex(
    """$CURRENCY\s*\d|\d[\d,]*(?:\.\d{1,2})?\s*(?:$CURRENCY|cedis?\b)""",
    IGNORE,
)

/** Id labels MTN has not used yet but plausibly could: `Trans ID`, `TxID`, `Ref No`. */
private val LOOSE_TX_ID = Regex("""\b(?:Trans(?:action)?\.?\s*ID|TxID|Ref(?:erence)?\.?\s*No\.?)\s*:?\s*\d{6,}""", IGNORE)

/** "balance" followed closely by a number — a statement of a balance, not an invitation to check one. */
private val STATED_BALANCE = Regex("""balance\s*(?:is|of)?\s*:?\s*(?:$CURRENCY\s*)?\d""", IGNORE)

/**
 * Where text a person typed begins. `Reference: -.` and `Reference: 1.` both appear in real
 * data; `-` is read as no reference at all.
 */
internal val SENDER_LABEL = Regex("""Reference\s*:|Message from sender\s*:""", IGNORE)

/** MTN's own labels that come straight after the typed text. */
internal val TX_LABEL = Regex("""(?<!External\s)(?:Financial Transaction Id|Transaction ID)\s*:""", IGNORE)
internal val BALANCE_LABEL = Regex("""Your new balance\s*:""", IGNORE)

/** Where the payer's message starts on a credit: MTN's sentence, then `Message:`. */
internal val CREDIT_MESSAGE_LABEL = Regex("""credited to your mobile money account\.\s*Message\s*:""", IGNORE)
