package gh.mutalib.sika.parser

/**
 * Reads Telecel Cash texts (sender `T-CASH`) — PLAN W2-2.
 *
 * In plain words: Telecel writes its money texts differently from MTN, so it gets its own list
 * of shapes. What stays the same is the rule behind them: every shape is matched **from the very
 * start of the text**, and every field (amount, balance, fee, levy) is read from Telecel's own
 * sentence, in the order Telecel writes it — never searched for anywhere in the message.
 *
 * ### Why that order matters (review S3, carried over)
 *
 * Money you receive carries words the PAYER typed: `Ref: …` on transfers from MTN, `Reference: …`
 * on Telecel ones and merchant payments. In every Telecel shape that typed text comes AFTER
 * Telecel's balance, fee and levy. So the shape's pattern reads up to and including the balance
 * (and fee and levy, where written) and stops; the reference is only looked for after that point,
 * and nothing is ever read out of it except the reference itself. The id is the 16 digits at the
 * very start, which no payer can reach.
 *
 * ⚠ **One assumption, said plainly:** on money from another network the sentence names the payer
 * as `with transaction reference: Transfer From: <number>-<name>`, BEFORE the balance. That text
 * is written by the sending network from the payer's registered name, not typed freely; the
 * pattern ends the name at the FIRST ` on <date> at <time>. Your … balance is GHS…`, so a
 * registered name containing that exact sentence could plant a balance. The balance chain
 * (PLAN W2-4) is what would catch it.
 *
 * ### What is not money
 * Failed transfers, a wrong PIN, a balance check, welcome and activation texts — and the second
 * text Telecel sends when you buy airtime for yourself (`Transaction ID: … confirmed from 555.
 * You have received airtime …`), which repeats the purchase's own id. The purchase is the money.
 */
internal object TelecelParser {

    fun parse(raw: String): ParseResult {
        NOT_MONEY.firstOrNull { it.first.containsMatchIn(raw) }?.let {
            return ParseResult.NotATransaction(it.second)
        }

        for (shape in SHAPES) {
            val m = shape.pattern.find(raw) ?: continue
            return read(raw, m, shape)
        }
        return unmatched(raw, listOf(TELECEL_ID_SIGN))
    }

    private fun read(raw: String, m: MatchResult, s: TelecelShape): ParseResult {
        val amount = parseMoney(m.named("amt")?.value)
            ?: return ParseResult.Unrecognised("Matched ${s.shape} but the amount was unreadable.")
        val balance = parseMoney(m.named("bal")?.value)
            ?: return ParseResult.Unrecognised("Matched ${s.shape} but the balance was unreadable.")
        val who = m.named("who")?.value?.trim().orEmpty()

        // Fee and E-levy are written only on transfers and merchant payments. Elsewhere the fee
        // is zero (the balance arithmetic agrees on his texts) and the levy is UNKNOWN, not zero.
        val fee = m.named("fee")?.value?.let { parseMoney(it) ?: return unreadable(s, "fee") } ?: 0L
        // ⚠ The E-levy is stored as TAX, always: it is the government levy MTN writes as "Tax
        // charged", and the balance check subtracts tax exactly as it subtracts a fee.
        val levy = m.named("levy")?.value?.let { parseMoney(it) ?: return unreadable(s, "E-levy") }

        // Only AFTER Telecel's own sentence: see the class comment.
        val typedReference = REFERENCE.find(raw, m.range.last + 1)?.groupValues?.get(1)
            ?.trim()?.trimEnd('.')?.trim()?.takeIf { it.isNotEmpty() && it != "-" }

        val txId = when (s.shape) {
            // No id anywhere in an interest text. One arrives per quarter and names it, so the
            // period plus amount plus balance is unique. The period's words go into the KEY
            // only, never the row's date (Sacred Rule 5).
            Shape.TELECEL_INTEREST -> "interest|${m.named("period")!!.value.trim()}|$amount|$balance"
            else -> m.named("id")!!.value
        }

        val (counterparty, reference) = when (s.shape) {
            Shape.TELECEL_BUNDLE -> "Telecel bundle" to null
            Shape.TELECEL_VOICE_BUNDLE -> "Voice bundle for $who" to null
            Shape.TELECEL_AIRTIME -> "Airtime for $who" to null
            Shape.TELECEL_INTEREST -> "Telecel Cash interest" to null
            // The reversed purchase's id is kept as the reference, where search finds it.
            Shape.TELECEL_REVERSAL -> "Telecel bundle refund" to "Reversal of transaction ${m.named("rev")!!.value}"
            // From another network the payer is the `Transfer From:` part; the network name
            // stays in the raw text for PLAN W2-5, which matches his own moves.
            Shape.TELECEL_RECEIVED -> payerOf(who) to typedReference
            else -> who to typedReference
        }

        return ParseResult.Parsed(
            ParsedTransaction(
                txId = txId,
                shape = s.shape,
                direction = s.direction,
                amount = amount,
                fee = fee,
                tax = levy,
                counterparty = counterparty,
                reference = reference,
                balanceAfter = balance,
                wallet = Wallet.TELECEL,
            ),
        )
    }

    /** `MTN MOBILE MONEY with transaction reference: Transfer From: 2332…-NAME` → `2332…-NAME`. */
    private fun payerOf(who: String): String =
        TRANSFER_FROM.find(who)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: who

    private fun unreadable(s: TelecelShape, what: String) =
        ParseResult.Unrecognised("Matched ${s.shape} but the $what was unreadable.")

    /**
     * A named group, or null when this shape's pattern has no such group. ⚠ Java THROWS for a
     * name the pattern lacks rather than returning null, and not every shape has a fee or a name.
     */
    private fun MatchResult.named(name: String): MatchGroup? =
        try { groups[name] } catch (_: IllegalArgumentException) { null }

    private class TelecelShape(val shape: Shape, val direction: Direction, val pattern: Regex)

    /** Telecel's id and its first word, at the very start: `0000010000000001 confirmed. ` */
    private const val ID = """^\s*(?<id>\d{10,})\s+confirmed\.\s*"""

    /** ` on 2026-12-01 at 10:24:18.` — the double spaces some texts carry are allowed. */
    private const val ON_AT = """\s+on\s+\d{4}-\d{2}-\d{2}\s+at\s+\d{2}:\d{2}:\d{2}\s*\."""

    /**
     * ⚠ **Four wordings of one balance**, all real: `Your Telecel Cash balance is`, `Your new
     * Telecel Cash balance is`, `Your balance is` (deposits) and `Your new balance is` (interest).
     */
    private const val BAL = """\s*Your (?:new )?(?:Telecel Cash )?balance is\s*GHS\s*(?<bal>$MONEY_NUM)"""

    /** Right after the balance on transfers and merchant payments. */
    private const val FEES =
        """\.\s*You were charged\s*GHS\s*(?<fee>$MONEY_NUM)\.\s*Your E-levy charge is\s*GHS\s*(?<levy>$MONEY_NUM)"""

    private const val AMT = """GHS\s*(?<amt>$MONEY_NUM)"""
    private const val DAY = """\d{4}-\d{2}-\d{2}"""
    private const val TIME = """\d{2}:\d{2}:\d{2}"""

    private val SHAPES = listOf(
        TelecelShape(
            Shape.TELECEL_BUNDLE, Direction.OUT,
            Regex(
                """${ID}Your bundle purchase request of $AMT on $DAY has been received at $TIME\.""" +
                    """\s*Kindly wait for confirmation\.$BAL""",
                IGNORE,
            ),
        ),
        TelecelShape(
            Shape.TELECEL_VOICE_BUNDLE, Direction.OUT,
            Regex(
                """${ID}Your voice bundle purchase request of $AMT to (?<who>\S+) on $DAY has been """ +
                    """received at $TIME\.\s*Kindly wait for confirmation\.$BAL""",
                IGNORE,
            ),
        ),
        TelecelShape(
            Shape.TELECEL_SENT, Direction.OUT,
            Regex("""$ID$AMT sent to\s+(?<who>.+?)$ON_AT$BAL$FEES""", IGNORE),
        ),
        TelecelShape(
            Shape.TELECEL_PAID, Direction.OUT,
            Regex("""$ID$AMT paid to\s+(?<who>.+?)$ON_AT$BAL$FEES""", IGNORE),
        ),
        TelecelShape(
            Shape.TELECEL_AIRTIME, Direction.OUT,
            Regex("""${ID}You bought $AMT of airtime for (?<who>\S+)$ON_AT$BAL""", IGNORE),
        ),
        TelecelShape(
            Shape.TELECEL_WITHDRAWN, Direction.OUT,
            Regex("""${ID}You have withdrawn $AMT from\s+(?<who>.+?)$ON_AT$BAL""", IGNORE),
        ),
        TelecelShape(
            Shape.TELECEL_QUICK_PAY, Direction.IN,
            Regex("""${ID}You have received $AMT as payment from\s+(?<who>.+?)$ON_AT$BAL""", IGNORE),
        ),
        TelecelShape(
            Shape.TELECEL_RECEIVED, Direction.IN,
            Regex("""${ID}You have received $AMT from\s+(?<who>.+?)$ON_AT$BAL""", IGNORE),
        ),
        TelecelShape(
            // ⚠ The date comes FIRST in this one, and the name ends at a full stop.
            Shape.TELECEL_DEPOSIT, Direction.IN,
            Regex(
                """${ID}On $DAY at $TIME, a deposit of $AMT was made to your account from\s+(?<who>.+?)\.$BAL""",
                IGNORE,
            ),
        ),
        TelecelShape(
            Shape.TELECEL_REVERSAL, Direction.IN,
            Regex(
                """${ID}Sorry, your data bundle purchase was unsuccessful\.\s*Reversal of transaction """ +
                    """(?<rev>\d+) has been successful\s+on\s+$DAY\s+at\s+$TIME\.\s*$AMT has been refunded\.$BAL""",
                IGNORE,
            ),
        ),
        TelecelShape(
            // ⚠ No id at all: this is Telecel paying interest, not a transaction anyone made.
            Shape.TELECEL_INTEREST, Direction.IN,
            Regex(
                """^\s*Dear customer, you have received $AMT from Telecel Cash as interest earned on """ +
                    """your mobile money wallet for the period (?<period>[^.\n]+?)\.$BAL""",
                IGNORE,
            ),
        ),
    )

    /** Checked first, at the start of the text only, so a payer's words can never trigger one. */
    private val NOT_MONEY = listOf(
        Regex("""^\s*(?:Transaction failed|Failed\.)""", IGNORE) to "Transaction failed — no money moved.",
        Regex("""^\s*Transaction ID\s*:\s*\d+\s+confirmed from""", IGNORE) to
            "Airtime arriving: the purchase text with the same id is the money.",
        Regex("""${ID}Your Telecel Cash wallet balance is""", IGNORE) to "A balance check — no money moved.",
    )

    /** For the review queue: Telecel's id at the start is a sign that money moved. */
    private val TELECEL_ID_SIGN = Regex("""^\s*\d{10,}\s+confirmed\b""", IGNORE)

    /** `Ref: 1.` or `Reference: Sample Express..`, to the end of its line. */
    private val REFERENCE = Regex("""(?:^|[\s.!])(?:Ref|Reference)\s*:\s*([^\n]*)""", IGNORE)

    private val TRANSFER_FROM = Regex("""with transaction reference\s*:\s*(?:Transfer From\s*:\s*)?(.+)""", IGNORE)
}
