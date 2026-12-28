package gh.mutalib.sika.parser

/**
 * Reads a money SMS into a [ParsedTransaction]. MTN MoMo's shapes live here; Telecel Cash's in
 * [TelecelParser] and the banks' in [BankParser] (PLAN W2), chosen by the text's sender.
 *
 * Pure Kotlin with no Android import anywhere, deliberately: every message shape is then
 * testable on the JVM in milliseconds, with no emulator and no device. That is what makes
 * the golden suite in `ParserTest` cheap enough to grow forever.
 *
 * **Structure: a list of [ShapeMatcher]s, tried in order.** Adding a fifth shape means
 * adding one object to [matchers], not editing a branching chain — which matters because
 * PLAN task 5 sweeps the real inbox and will almost certainly find shapes nobody has seen.
 *
 * The fields that appear in every shape — fee, balance, id, reference, tax — are pulled by
 * shared patterns below rather than being repeated per shape, because MTN is inconsistent
 * about their *labels* but consistent about their presence.
 */
object MomoParser {

    /**
     * Reads one text, choosing the wallet — and therefore the shapes — from WHO SENT IT.
     *
     * ⚠ **The sender decides, never the wording** (PLAN W2-1). A stranger can type a Telecel
     * sentence into an MTN reference; they cannot change the sender of the text. So MTN's
     * shapes are only ever tried on texts from `MobileMoney`, Telecel's only on `T-CASH`, and
     * so on. A sender Sika does not know is not read at all (Sacred Rule 2).
     *
     * @param sender the SMS address. Defaults to MTN's, so everything written before W2 —
     * every MTN golden test, the review-queue re-read of an old row — reads exactly as before.
     */
    fun parse(raw: String, sender: String = MTN_SENDER): ParseResult =
        when (Wallet.forSender(sender)) {
            Wallet.MTN -> parseMtn(raw)
            Wallet.TELECEL -> TelecelParser.parse(raw)
            Wallet.GCB -> BankParser.parseGcb(raw)
            Wallet.CALBANK -> BankParser.parseCalBank(raw)
            // OTHER is never returned by forSender: an unknown sender is null. PLAN W2-8's
            // automatic reader is what will read ticked unknown senders, not this function.
            Wallet.OTHER, null -> ParseResult.NotATransaction(
                "Not from an approved sender, so it is not read (Sacred Rule 2).",
            )
        }

    private fun parseMtn(raw: String): ParseResult {
        // ⚠ **Review S3, 2026-10-07: the shape comes from MTN's opening words ONLY.** Every
        // pattern used to search the whole message, and on money you receive the message
        // includes a reference the SENDER typed. "rent, the first one has failed" dropped a
        // real payment; "Transaction ID: 1" replaced MTN's id; "Cash Out made for GHS900"
        // turned GHS 100 in into GHS 900 out. Now the opening is matched at the start, and
        // the sender's words are cut out before any other pattern sees the message.
        val matcher = matchers.firstOrNull { it.pattern.containsMatchIn(raw) }
        val (body, senderText) = splitOffSenderText(raw, matcher?.shape)

        if (FAILED.containsMatchIn(body)) {
            return ParseResult.NotATransaction("Transaction failed — no money moved.")
        }

        // Judged on the whole text on purpose: a stranger's words can only push a message
        // INTO the review queue this way, never out of it (Sacred Rule 7).
        if (matcher == null) return unmatched(raw)

        val m = matcher.pattern.find(raw)!!

        val amount = parseMoney(m.groupValues[1])
            ?: return ParseResult.Unrecognised("Matched ${matcher.shape} but the amount was unreadable.")

        // The LAST id, not the first: MTN always writes its own after the sender's text, so
        // even if a cut ever missed, the real one still wins.
        val txId = TX_ID.findAll(body).lastOrNull()?.groupValues?.get(1)
            ?: return ParseResult.Unrecognised("Matched ${matcher.shape} but found no transaction ID.")

        return ParseResult.Parsed(
            ParsedTransaction(
                txId = txId,
                shape = matcher.shape,
                direction = matcher.direction,
                amount = amount,
                fee = FEE.find(body)?.groupValues?.get(1)?.let(::parseMoney) ?: 0L,
                tax = TAX.find(body)?.groupValues?.get(1)?.let(::parseMoney),
                counterparty = m.groups["who"]?.value?.trim().orEmpty(),
                reference = senderText,
                balanceAfter = findBalance(body),
            ),
        )
    }

    /**
     * Splits a message into MTN's own words and the text a person typed.
     *
     * Returns the message with the typed part removed, and the `Reference:` value (null when
     * there is none, or it is `-`). `Message from sender:` is cut out too, but it was never
     * stored as the reference and still is not.
     *
     * ⚠ **The typed part ends at the LAST place MTN's next label appears, not the first.**
     * A sender can type "Transaction ID: 1" themselves; MTN's real label always comes after.
     * Which label is "next" depends on the shape: a MoMoPay receipt goes on to
     * `Your new balance:`, every other shape to the transaction id.
     */
    internal fun splitOffSenderText(raw: String, shape: Shape?): Pair<String, String?> {
        if (shape == Shape.CREDITED) return splitOffCreditMessage(raw)
        val start = SENDER_LABEL.find(raw) ?: return raw to null
        val after = raw.substring(start.range.last + 1)
        val nextLabel = if (shape == Shape.MERCHANT_PAY) BALANCE_LABEL else TX_LABEL
        val end = nextLabel.findAll(after).lastOrNull()?.range?.first
            // No label after it: fall back to the old reading, up to the first full stop.
            ?: after.indexOf('.').let { if (it < 0) after.length else it + 1 }
        val typed = after.substring(0, end)
        val body = raw.substring(0, start.range.first) + " " + after.substring(end)
        val reference = if (start.value.startsWith("Reference", ignoreCase = true)) {
            // MTN's own full stop ends the reference: "Reference: 1. Transaction ID: …".
            typed.trim().removeSuffix(".").trim().takeIf { it.isNotEmpty() && it != "-" }
        } else {
            null
        }
        return body to reference
    }

    /**
     * The credit shape's typed part is `Message:…`, ending at the LAST `Your new balance:`
     * (MTN's own always comes after whatever the payer wrote). It is cut out so a planted
     * balance, id or "has failed" in it is never read; it is kept as the counterparty
     * instead (see [Shape.CREDITED]), so no reference is returned.
     */
    private fun splitOffCreditMessage(raw: String): Pair<String, String?> {
        val start = CREDIT_MESSAGE_LABEL.find(raw) ?: return raw to null
        val after = raw.substring(start.range.last + 1)
        val end = BALANCE_LABEL.findAll(after).lastOrNull()?.range?.first ?: return raw to null
        return (raw.substring(0, start.range.first) + " " + after.substring(end)) to null
    }

    private class ShapeMatcher(
        val shape: Shape,
        val direction: Direction,
        val pattern: Regex,
    )

    /**
     * Tried in order. The four confirmed against Mutalib's real inbox on 2026-08-30.
     *
     * Every one captures the amount as group 1 and the counterparty as `who`.
     */
    private val matchers = listOf(
        ShapeMatcher(
            Shape.BILL_AIRTIME, Direction.OUT,
            Regex("""${OPENING}Your payment of $AMOUNT to (?<who>.+?) has been completed""", IGNORE),
        ),
        ShapeMatcher(
            // `to 000.` — the agent, terminated by the full stop. The amount's own decimal
            // point is already consumed by AMOUNT, so [^.] is safe here.
            Shape.CASH_OUT, Direction.OUT,
            Regex("""${OPENING}Cash Out made for $AMOUNT to (?<who>[^.]+)\.""", IGNORE),
        ),
        ShapeMatcher(
            // Note `\s+`: the real message has *two* spaces after the sender's name.
            Shape.PAYMENT_RECEIVED, Direction.IN,
            Regex("""${OPENING}Payment received for $AMOUNT from (?<who>.+?)\s+Current Balance""", IGNORE),
        ),
        ShapeMatcher(
            Shape.PAYMENT_MADE, Direction.OUT,
            Regex("""${OPENING}Payment made for $AMOUNT to (?<who>.+?)\s+Current Balance""", IGNORE),
        ),

        // ---- the six found by the first real sweep, 2026-08-30 (PLAN task 5b) ----

        ShapeMatcher(
            // The commonest outgoing shape of all — ×20. `\.+` rather than `\.` because the
            // payee's own name can end in one: `Bills.INV ..Current Balance`.
            Shape.PAYMENT_FOR, Direction.OUT,
            Regex("""${OPENING}Payment for $AMOUNT to (?<who>.+?)\s*\.+\s*Current Balance""", IGNORE),
        ),
        ShapeMatcher(
            Shape.CASH_IN, Direction.IN,
            Regex("""${OPENING}Cash In received for $AMOUNT from (?<who>.+?)\.\s*Current Balance""", IGNORE),
        ),
        ShapeMatcher(
            Shape.TRANSFER, Direction.OUT,
            Regex(
                """${OPENING}You have transferred $AMOUNT\s+to (?<who>.+?)\s+from your mobile money account""",
                IGNORE,
            ),
        ),
        ShapeMatcher(
            Shape.MERCHANT_PAY, Direction.OUT,
            Regex(
                """${OPENING}You have Paid $AMOUNT to (?<who>.+?) on your mobile money account""",
                IGNORE,
            ),
        ),

        // ---- found on his Pixel 2026-12-19 (two payouts from a foundation) ----

        ShapeMatcher(
            // `(?<who>.+)` is GREEDY on purpose: the payer writes the message, so it runs to
            // the LAST ". Your new balance", which is MTN's own. A planted one earlier in the
            // message stays inside the counterparty instead of ending it.
            Shape.CREDITED, Direction.IN,
            Regex(
                """${OPENING}An amount of $AMOUNT has been credited to your mobile money account\.""" +
                    """\s*Message\s*:\s*(?<who>.+)\.\s*Your new balance""",
                IGNORE,
            ),
        ),
    )
}

/**
 * Anything saying the transaction did not happen.
 *
 * `has failed` covers the nine failed payments; `failed to send` covers the
 * exceeded-daily-limit message, where MTN reports money that never arrived. Both carry
 * amounts and transaction ids, so nothing else in the parser would have stopped them.
 */
internal val FAILED = Regex("""has failed|failed to send""", IGNORE)
