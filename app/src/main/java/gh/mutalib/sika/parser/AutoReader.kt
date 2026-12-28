package gh.mutalib.sika.parser

/**
 * **The automatic reader (PLAN W2-8): reads a money text from a sender nobody wrote a reader for.**
 *
 * In plain words: the four hand-written readers (MTN, Telecel, GCB, CalBank) know their sender's
 * exact sentences. This one knows none. It looks for what almost every money text has in common —
 * a cedi amount, a word saying which way it went ("sent", "debited", "received", "credited"…),
 * usually a balance, sometimes a fee, a tax, an id and a name — and pulls those out by the LABEL
 * written next to each number, not by the sentence around it.
 *
 * ⚠ **What it cannot do, said plainly.** It guesses. It has never seen this sender's wording, so
 * it can pick the wrong number, the wrong direction or the wrong name. That is why its readings
 * are never trusted on their own (Sacred Rule 7, changed 2026-12-18): a reading counts as
 * confirmed only when the sender's own balance chain agrees (`ledger/AutoCheck`), and even then
 * only the amount and the direction are confirmed, never the name. Everything else is counted but
 * flagged, and "Fix this reading" teaches it the sender's wording ([TemplateLearner]).
 *
 * ### How it picks the numbers
 * Every cedi figure in the text is found ([mentions]) and labelled by the words just before it,
 * inside the same sentence:
 *  - `Bal`, `balance` → the balance after. **Never the amount**, whatever else happens.
 *  - `fee`, `charge`, `commission` → the fee. `levy`, `tax`, `VAT` → the tax.
 *  - `limit`, `up to`, `remaining`, `previous balance`, `@` (a price) → ignored: not money that
 *    moved, or not the balance AFTER it.
 *  - anything else is a candidate for the amount; the one closest to a direction word wins.
 *
 * ### What is not money
 * One-time codes, adverts and failed transactions are set aside ([NotATransaction]), each with a
 * reason. A text that says money moved but whose amount cannot be found goes to the review queue
 * ([ParseResult.Unrecognised]), as Rule 7 asks.
 *
 * Pure Kotlin, no Android import: golden-tested on the JVM like the hand-written readers.
 */
object AutoReader {

    /** What the words just before a figure say it is. */
    enum class Kind {
        /** `amount of`, `payment of`, `for` right before it: the strongest sign of the amount. */
        AMOUNT_HINT,

        /** No label: a candidate for the amount. */
        PLAIN,
        BALANCE,
        FEE,
        TAX,

        /** A limit, a price, a total, a bonus: not money that moved. Never read as anything. */
        IGNORED,
    }

    /** One cedi figure in a text, where it sits, its value in pesewas (may be negative) and its label. */
    data class Mention(val start: Int, val end: Int, val value: Long, val kind: Kind)

    /**
     * One word saying which way money went, and where. [weak]: a word that often sits in a
     * sentence about the other way ("Payment of … received", "Credit Alert"), so a strong word
     * in the same sentence wins over it.
     */
    data class DirectionWord(
        val start: Int,
        val end: Int,
        val direction: Direction,
        val negated: Boolean,
        val weak: Boolean = false,
    )

    /** What the reader made of a text, before it is keyed and stored. */
    data class Reading(
        val amount: Long,
        val direction: Direction,
        /** True when no direction word was found and money OUT was assumed. The balance chain may flip it. */
        val directionGuessed: Boolean,
        val balanceAfter: Long?,
        val fee: Long,
        val tax: Long?,
        val counterparty: String,
        val reference: String?,
        val id: String?,
        val account: String?,
    )

    sealed interface Outcome {
        data class Read(val reading: Reading) : Outcome
        data class Unreadable(val reason: String) : Outcome
        data class NotMoney(val reason: String) : Outcome
    }

    /**
     * Reads [body] into a row for [Wallet.OTHER], keyed `OTHER:<sender>:<id>` by `toEntity`.
     * [receivedAt] is only used in the key, and only when the text has no id, no date and no
     * balance of its own (see [ownKey]); the row's date is still Android's (Sacred Rule 5).
     */
    fun read(body: String, receivedAt: Long): ParseResult = when (val o = reading(body)) {
        is Outcome.Read -> ParseResult.Parsed(toParsed(o.reading, body, receivedAt, Shape.AUTO_READ))
        is Outcome.Unreadable -> ParseResult.Unrecognised(o.reason)
        is Outcome.NotMoney -> ParseResult.NotATransaction(o.reason)
    }

    /** A reading as a row-to-be: always [Wallet.OTHER], keyed the same way whoever read it. */
    internal fun toParsed(r: Reading, body: String, receivedAt: Long, shape: Shape) = ParsedTransaction(
        txId = ownKey(body, receivedAt),
        shape = shape,
        direction = r.direction,
        amount = r.amount,
        fee = r.fee,
        tax = r.tax,
        counterparty = r.counterparty,
        reference = r.reference,
        balanceAfter = r.balanceAfter,
        wallet = Wallet.OTHER,
        account = r.account,
    )

    /**
     * **The money-likeness test**, shared with "Find my accounts" (PLAN W2-7): a cedi amount, plus
     * a word saying money moved or a stated balance — and not a one-time code, an advert or a
     * failed transaction. It decides what counts as a "possible transaction message"; it does not
     * promise the text is one.
     */
    fun moneyLike(body: String): Boolean = reading(body) is Outcome.Read

    /** The text states a balance, so it comes from an account and not from a shop's till. */
    fun statesBalance(body: String): Boolean = mentions(body).any { it.kind == Kind.BALANCE }

    fun reading(body: String): Outcome {
        val all = mentions(body)
        val usable = all.filter { it.kind != Kind.IGNORED }
        val words = directionWords(body)
        val live = words.filter { !it.negated }
        val hasBalance = usable.any { it.kind == Kind.BALANCE }

        notMoneyReason(body, hasBalance)?.let { return Outcome.NotMoney(it) }

        if (usable.isEmpty()) {
            return if (live.isNotEmpty() && (idOf(body) != null || AutoPatterns.BALANCE_WORD.containsMatchIn(body))) {
                Outcome.Unreadable("Says money moved, but no amount in cedis could be found in it.")
            } else if (all.isNotEmpty()) {
                Outcome.NotMoney("Only prices, limits or totals in it — no money moved.")
            } else {
                Outcome.NotMoney("No amount in it — not a transaction.")
            }
        }
        if (live.isEmpty() && words.isNotEmpty()) {
            return Outcome.NotMoney("Says the money did not move.")
        }
        if (live.isEmpty() && !hasBalance) {
            return Outcome.NotMoney("Mentions an amount, but no sign that money moved — read as a notice or an advert.")
        }

        // The amount: never a balance, a fee or a tax if anything else is there.
        val candidates = usable.filter { it.kind == Kind.AMOUNT_HINT || it.kind == Kind.PLAIN }
        val feeLabelled = usable.filter { it.kind == Kind.FEE }
        val amountMention = pickAmount(candidates, live)
            // "Your account has been charged GHS 19.87 … Bal: …": the only figure that is not the
            // balance is labelled like a fee, and it is the amount.
            ?: feeLabelled.firstOrNull()
            ?: return if (live.isNotEmpty()) {
                Outcome.Unreadable("Says money moved, but every figure in it is a balance, so the amount could not be told apart.")
            } else {
                Outcome.NotMoney("States a balance, but no money moved.")
            }

        // A strong word in the amount's own sentence beats a weak one nearer to it: in "Payment
        // of GHS 56.71 received from …", "received" says the way, "Payment of" does not.
        val sStart = clauseStart(body, amountMention.start)
        val sEnd = clauseEnd(body, amountMention.end)
        val strong = live.filter { !it.weak && it.start >= sStart && it.end <= sEnd }
        val nearest = strong.ifEmpty { live }.minByOrNull { gap(it, amountMention) }
        // A negated word nearer than any live one ("was not debited") means nothing moved.
        val nearestAny = words.minByOrNull { gap(it, amountMention) }
        if (nearestAny != null && nearestAny.negated && (nearest == null || gap(nearestAny, amountMention) < gap(nearest, amountMention))) {
            return Outcome.NotMoney("Says the money did not move.")
        }
        var direction = nearest?.direction ?: Direction.OUT
        // `debited GHS-53.89`: a minus amount undoes the word (a bank's "debit taken back").
        if (amountMention.value < 0) direction = direction.opposite()
        // "Your payment … failed and has been reversed": the money came back.
        if (AutoPatterns.FAILED.containsMatchIn(body)) direction = Direction.IN

        val balance = usable.firstOrNull { it.kind == Kind.BALANCE }?.value
        val fee = feeLabelled.firstOrNull { it !== amountMention }?.value?.let { kotlin.math.abs(it) } ?: 0L

        // Nothing moved: "debited with amount of : 0.00" (a card check), seen on a real bank's texts.
        if (amountMention.value == 0L && fee == 0L) return Outcome.NotMoney("The amount is zero — no money moved.")
        // "You have received airtime of GHS 3.17 from …": airtime or data landed on the SIM, not
        // money in the wallet. Bought airtime is different: it is paid FROM the wallet, money out.
        if (direction == Direction.IN && balance == null &&
            AutoPatterns.NOT_CASH.containsMatchIn(body.substring(sStart, sEnd))
        ) {
            return Outcome.NotMoney("Airtime or data received, not money in the wallet.")
        }
        val tax = usable.firstOrNull { it.kind == Kind.TAX }?.value?.let { kotlin.math.abs(it) }
        val id = idOf(body)

        return Outcome.Read(
            Reading(
                amount = kotlin.math.abs(amountMention.value),
                direction = direction,
                directionGuessed = nearest == null,
                balanceAfter = balance,
                fee = fee,
                tax = tax,
                counterparty = counterpartyOf(body, amountMention),
                reference = referenceOf(body, id),
                id = id,
                account = accountOf(body),
            ),
        )
    }

    /** Why a text is not money, or null when it may be. [hasBalance]: it states a balance. */
    private fun notMoneyReason(body: String, hasBalance: Boolean): String? = when {
        AutoPatterns.FAILED.containsMatchIn(body) && !AutoPatterns.REFUNDED.containsMatchIn(body) ->
            "Says the transaction failed — no money moved."
        // A real alert states a balance; a code does not. Security footers ("never share your
        // PIN or OTP") sit under real alerts, which is why a balance overrides this.
        AutoPatterns.OTP.containsMatchIn(body) && !hasBalance -> "A one-time code, not a transaction."
        AutoPatterns.ADVERT.containsMatchIn(body) && !hasBalance && idOf(body) == null ->
            "Reads as an advert: no balance and no transaction id."
        // "GHS 21.38 will be deducted today": a warning. The real text comes when it happens, and
        // counting both would count it twice. With a balance it did happen ("a fee will be…").
        AutoPatterns.NOT_YET.containsMatchIn(body) && !hasBalance && idOf(body) == null ->
            "Says money is going to move, not that it has."
        else -> null
    }

    private fun pickAmount(candidates: List<Mention>, live: List<DirectionWord>): Mention? {
        if (candidates.isEmpty()) return null
        val pool = candidates.filter { it.kind == Kind.AMOUNT_HINT }.ifEmpty { candidates }
        if (live.isEmpty()) return pool.first()
        // Closest to a direction word; the earlier one on a tie.
        return pool.minWithOrNull(compareBy<Mention> { m -> live.minOf { gap(it, m) } }.thenBy { it.start })
    }

    private fun gap(w: DirectionWord, m: Mention): Int = when {
        w.end <= m.start -> m.start - w.end
        m.end <= w.start -> w.start - m.end
        else -> 0
    }

    // ------------------------------------------------------------------ the figures

    /** Every cedi figure in [body], in order, each labelled by the words before it. */
    fun mentions(body: String): List<Mention> {
        val spans = mutableListOf<Triple<Int, Int, Long>>()
        fun overlaps(s: Int, e: Int) = spans.any { s < it.second && it.first < e }
        for (m in AutoPatterns.CURRENCY_FIRST.findAll(body)) {
            val digits = m.groups[2]?.value ?: ("0" + m.groups[3]!!.value)
            val v = signed(m.groups[1] != null, digits) ?: continue
            spans += Triple(m.range.first, m.range.last + 1, v)
        }
        for (m in AutoPatterns.CURRENCY_AFTER.findAll(body)) {
            if (overlaps(m.range.first, m.range.last + 1)) continue
            val v = signed(m.groups[1] != null, m.groups[2]!!.value) ?: continue
            spans += Triple(m.range.first, m.range.last + 1, v)
        }
        for (m in AutoPatterns.LABELLED_BARE.findAll(body)) {
            val g = m.groups[1]!!
            if (overlaps(g.range.first, g.range.last + 1)) continue
            val raw = g.value
            val v = signed(raw.startsWith("-"), raw.removePrefix("-")) ?: continue
            spans += Triple(g.range.first, g.range.last + 1, v)
        }
        spans.sortBy { it.first }
        var prevEnd = 0
        return spans.map { (s, e, v) ->
            val from = maxOf(prevEnd, clauseStart(body, s), s - WINDOW)
            prevEnd = e
            Mention(s, e, v, kindOf(body.substring(from, s)))
        }
    }

    private fun signed(negative: Boolean, digits: String): Long? =
        parseMoney(digits.trimEnd(','))?.let { if (negative) -it else it }

    /** Where the sentence holding position [at] starts: after the last `.`, `;`, `!`, `?` or line break. */
    private fun clauseStart(body: String, at: Int): Int {
        var i = at - 1
        while (i >= 0) {
            val c = body[i]
            if (c == '\n' || c == ';' || c == '!' || c == '?') return i + 1
            // A full stop ends a sentence only when a space follows: `GHS 23.47` and `.Current`
            // are not sentence ends, `Avail. bal` is (the label after it is still inside).
            if (c == '.' && i + 1 < body.length && body[i + 1].isWhitespace()) return i + 1
            i--
        }
        return 0
    }

    /** Where the sentence holding position [from] ends (exclusive): the mirror of [clauseStart]. */
    private fun clauseEnd(body: String, from: Int): Int {
        var i = from
        while (i < body.length) {
            val c = body[i]
            if (c == '\n' || c == ';' || c == '!' || c == '?') return i
            if (c == '.' && (i + 1 == body.length || body[i + 1].isWhitespace())) return i
            i++
        }
        return body.length
    }

    private fun kindOf(before: String): Kind {
        val w = before.lowercase()
        return when {
            AutoPatterns.IGNORED_LABEL.containsMatchIn(w) || AutoPatterns.PRICE_AT.containsMatchIn(w) -> Kind.IGNORED
            AutoPatterns.BALANCE_LABEL.containsMatchIn(w) -> Kind.BALANCE
            AutoPatterns.TAX_LABEL.containsMatchIn(w) -> Kind.TAX
            AutoPatterns.FEE_LABEL.containsMatchIn(w) -> Kind.FEE
            AutoPatterns.AMOUNT_LABEL.containsMatchIn(w) -> Kind.AMOUNT_HINT
            else -> Kind.PLAIN
        }
    }

    // ------------------------------------------------------------------ direction

    fun directionWords(body: String): List<DirectionWord> {
        val out = mutableListOf<DirectionWord>()
        for ((pattern, dir) in listOf(AutoPatterns.IN_WORDS to Direction.IN, AutoPatterns.OUT_WORDS to Direction.OUT)) {
            for (m in pattern.findAll(body)) {
                val s = m.range.first
                if (out.any { s < it.end && it.start < m.range.last + 1 }) continue
                val before = body.substring(maxOf(clauseStart(body, s), s - 24), s)
                out += DirectionWord(
                    s, m.range.last + 1, dir, AutoPatterns.NEGATION.containsMatchIn(before), AutoPatterns.WEAK.matches(m.value),
                )
            }
        }
        return out.sortedBy { it.start }
    }

    // ------------------------------------------------------------------ the rest

    /**
     * The sender's own transaction id, or null. Labelled ids first (`Transaction ID:`, `Txn
     * Ref:` — the LAST one, because a sender's own label comes after anything typed), then an id
     * opening the text (`QX0000ABCD Confirmed.`), then `Ref No.`/`Receipt No.`, then a bare `ID:`.
     * An id must carry at least four digits: `Reference: rent` is a note, not an id.
     */
    fun idOf(body: String): String? {
        AutoPatterns.ID_LABELLED.findAll(body).lastOrNull { hasDigits(it.groupValues[1]) }?.let { return it.groupValues[1].trimEnd('-') }
        AutoPatterns.ID_OPENING.find(body)?.takeIf { hasDigits(it.groupValues[1]) }?.let { return it.groupValues[1] }
        AutoPatterns.ID_RECEIPT.findAll(body).lastOrNull { hasDigits(it.groupValues[1]) }?.let { return it.groupValues[1].trimEnd('-') }
        AutoPatterns.ID_BARE.findAll(body).lastOrNull { hasDigits(it.groupValues[1]) }?.let { return it.groupValues[1].trimEnd('-') }
        return null
    }

    private fun hasDigits(s: String) = s.count { it.isDigit() } >= 4

    /**
     * A bank account as the sender masks it (`A/C No:XXXX1234`, `Acct: ****1234`, `account
     * ending 1234`), or null. Only these bank forms: a wallet's "your mobile money account
     * 024…" is not split off, so one sender's texts stay one balance chain.
     */
    fun accountOf(body: String): String? =
        AutoPatterns.ACCOUNT.find(body)?.let { m -> (1..4).firstNotNullOfOrNull { m.groups[it] }?.value?.trim() }
            ?.takeIf { it.count(Char::isDigit) >= 3 }

    /** The first date written in the text, used in a key only — never as the row's date (Rule 5). */
    fun dateTextOf(body: String): String? = AutoPatterns.DATE.find(body)?.value?.trim()

    /**
     * Who the money went to or came from: the words after `to` / `from` / `at` right after the
     * amount, else a labelled field (`Desc:`, `Narration:`, `Info:`…), else nothing.
     * ⚠ **Never confirmed by the balance** (PLAN W2, point 4): only the amount and the direction are.
     */
    fun counterpartyOf(body: String, amount: Mention): String {
        val after = body.substring(amount.end, minOf(body.length, amount.end + 140))
        AutoPatterns.WHO_AFTER.find(after)?.let { m ->
            if (m.range.first <= 50) return tidy(m.groupValues[1])
        }
        AutoPatterns.WHO_LABEL.find(body)?.let { return tidy(it.groupValues[1]) }
        // "Payment received from KOFI for GHS 23.47" — the name before the amount, same sentence.
        val before = body.substring(clauseStart(body, amount.start), amount.start)
        AutoPatterns.WHO_BEFORE.findAll(before).lastOrNull()?.let { return tidy(it.groupValues[1]) }
        return ""
    }

    private fun tidy(s: String) =
        s.trim().trim('-', ':', ',', ' ').replace(AutoPatterns.SPACES, " ").replace(AutoPatterns.NUMBER_AFTER_NAME, "").take(60).trim()

    /** `Reference: rent` / `Ref: 1` / `in reference to rent` — a hint for a label, never the category, never the id. */
    fun referenceOf(body: String, id: String?): String? =
        AutoPatterns.REFERENCE.find(body)?.groupValues?.get(1)?.trim()?.trimEnd('.')?.trim()
            ?.takeIf { it.isNotEmpty() && it != "-" && it != id }
            ?.take(60)

    /**
     * **The key, the same whoever reads the text** (Sacred Rule 4). The sender's id when it has
     * one; otherwise a fingerprint in the bank pattern: account | date in the text (or Android's
     * time when there is none) | every cedi figure in order | a hash of the whole text.
     *
     * ⚠ **Built from the text alone, never from a reading.** A learned correction (or switching
     * one off) re-reads history, and the next inbox sweep re-reads the same texts: if the key
     * followed the reading, a re-read text would get a second key and a second row. The text
     * does not change, so neither does its key.
     *
     * A reversal often quotes the id of the payment it undoes (GhanaPay does). With the same key it
     * would be dropped as a repeat and the refund never seen, so it carries [REVERSED] as well.
     */
    fun ownKey(body: String, receivedAt: Long): String {
        idOf(body)?.let { return if (AutoPatterns.REFUNDED.containsMatchIn(body)) it + REVERSED else it }
        val figures = mentions(body).joinToString(",") { it.value.toString() }
        val hash = Integer.toHexString(body.trim().replace(AutoPatterns.SPACES, " ").hashCode())
        val day = dateTextOf(body) ?: "t$receivedAt"
        return "fp|${accountOf(body).orEmpty()}|$day|$figures|$hash"
    }

    /** On the end of a reversal's key. The `|` cannot be part of an id, so it is easy to take off. */
    const val REVERSED = "|reversed"

    /** How far back a label may sit from its figure, inside the same sentence. */
    private const val WINDOW = 48
}
