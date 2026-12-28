package gh.mutalib.sika.parser

/**
 * What he says a text really says, typed on "Fix this reading" (PLAN W2-8). Money in pesewas.
 *
 * @param fee zero when there was none. @param tax null when the text states none.
 */
data class Correction(
    val amount: Long,
    val direction: Direction,
    val balanceAfter: Long?,
    val fee: Long = 0L,
    val tax: Long? = null,
    val counterparty: String? = null,
    val reference: String? = null,
)

/**
 * One sender's wording, learned from one corrected text: the words that stay the same, with
 * slots where the amount, balance, fee, tax, name and reference go (PLAN W2-8, "Fix this reading").
 *
 * [pattern] is the text itself with each varying part replaced by a slot: `⟦amount⟧`,
 * `⟦balance⟧`, `⟦fee⟧`, `⟦tax⟧`, `⟦who⟧`, `⟦ref⟧`, `⟦money⟧` (another figure, read as nothing)
 * and `⟦#⟧` (any run of digits: dates, times, ids, account digits). Everything else must match
 * exactly, apart from spacing and capital letters.
 *
 * @param direction fixed: it is part of the wording ("debited" and "credited" are two templates).
 * @param fixedWho used when the name he typed is not written in the text ("SMS alert charge").
 * @param fixedFee / [fixedTax] the same for a fee or tax the text never prints.
 */
data class TemplateSpec(
    val pattern: String,
    val direction: Direction,
    val fixedWho: String? = null,
    val fixedFee: Long? = null,
    val fixedTax: Long? = null,
)

/**
 * Learns a [TemplateSpec] from one text and his [Correction], and reads texts with one.
 *
 * In plain words: when he fixes a reading, Sika does not just change that one row. It works out
 * which words in the text were the sender's fixed sentence and which were the figures, so the
 * next text in the same wording is read his way. Before it is used it is tried on the sender's
 * older texts (`accounts/TemplateCheck`), and it only ever applies to the sender it was learned
 * from (`sms/SmsReader`).
 *
 * ⚠ **What it cannot do:** a sender's other wordings are not covered — a template learned on a
 * "debited" text does not read a "credited" one. Those stay with the automatic reader until he
 * fixes one of them too.
 */
object TemplateLearner {

    sealed interface Learned {
        data class Ok(val spec: TemplateSpec) : Learned

        /** Said in plain words, for the screen. */
        data class Refused(val reason: String) : Learned
    }

    const val AMOUNT = "⟦amount⟧"
    const val BALANCE = "⟦balance⟧"
    const val FEE = "⟦fee⟧"
    const val TAX = "⟦tax⟧"
    const val WHO = "⟦who⟧"
    const val REF = "⟦ref⟧"
    const val MONEY = "⟦money⟧"
    const val DIGITS = "⟦#⟧"

    fun learn(body: String, c: Correction): Learned {
        if ('⟦' in body || '⟧' in body) return Learned.Refused("This text uses characters Finotra keeps for itself.")
        if (c.amount <= 0L) return Learned.Refused("The amount must be more than zero.")
        // Every cedi figure the reader sees, plus any bare two-decimal number it could not label
        // ("Avail 77.59"): he has just told Sika what that number is.
        val seen = AutoReader.mentions(body)
        val bare = BARE.findAll(body)
            .filter { m -> seen.none { m.range.first < it.end && it.start < m.range.last + 1 } }
            .mapNotNull { m ->
                parseMoney(m.value.removePrefix("-"))?.let { v ->
                    AutoReader.Mention(m.range.first, m.range.last + 1, if (m.value.startsWith("-")) -v else v, AutoReader.Kind.PLAIN)
                }
            }
        val mentions = (seen + bare).sortedBy { it.start }
        val used = mutableSetOf<Int>()

        fun find(value: Long, signed: Boolean, vararg prefer: AutoReader.Kind): Int? {
            val ok = mentions.indices.filter { i ->
                i !in used && (if (signed) mentions[i].value == value else kotlin.math.abs(mentions[i].value) == value)
            }
            return ok.firstOrNull { mentions[it].kind in prefer } ?: ok.firstOrNull()
        }

        val slots = mutableMapOf<Int, String>()
        // A figure labelled as the balance is the last place the amount is looked for.
        val amountAt = find(c.amount, signed = false, AutoReader.Kind.AMOUNT_HINT, AutoReader.Kind.PLAIN)
            ?: return Learned.Refused("${c.amount.asCedis()} isn't written in this text, so Finotra can't learn where the amount is.")
        used += amountAt; slots[amountAt] = AMOUNT

        if (c.balanceAfter != null) {
            val at = find(c.balanceAfter, signed = true, AutoReader.Kind.BALANCE)
                ?: return Learned.Refused("${c.balanceAfter.asCedis()} isn't written in this text as the balance.")
            used += at; slots[at] = BALANCE
        }

        var fixedFee: Long? = null
        val feeAt = if (c.fee > 0L) find(c.fee, signed = false, AutoReader.Kind.FEE)
        else mentions.indices.firstOrNull { it !in used && mentions[it].kind == AutoReader.Kind.FEE && mentions[it].value == 0L }
        if (feeAt != null) { used += feeAt; slots[feeAt] = FEE } else if (c.fee > 0L) fixedFee = c.fee

        var fixedTax: Long? = null
        val tax = c.tax
        if (tax != null) {
            val taxAt = if (tax > 0L) find(tax, signed = false, AutoReader.Kind.TAX)
            else mentions.indices.firstOrNull { it !in used && mentions[it].kind == AutoReader.Kind.TAX && mentions[it].value == 0L }
            if (taxAt != null) { used += taxAt; slots[taxAt] = TAX } else fixedTax = tax
        }

        // Spans: the figures, then the name and reference where they are written.
        val spans = mutableListOf<Triple<Int, Int, String>>()
        mentions.forEachIndexed { i, m -> spans += Triple(m.start, m.end, slots[i] ?: MONEY) }
        val amountEnd = mentions[amountAt].end

        var fixedWho: String? = null
        c.counterparty?.trim()?.takeIf { it.isNotEmpty() }?.let { who ->
            val at = textSpan(body, who, spans, after = amountEnd)
            if (at != null) spans += Triple(at, at + who.length, WHO) else fixedWho = who
        }
        c.reference?.trim()?.takeIf { it.isNotEmpty() && it != "-" }?.let { ref ->
            textSpan(body, ref, spans, after = 0)?.let { spans += Triple(it, it + ref.length, REF) }
        }

        val spec = TemplateSpec(
            pattern = patternOf(body, spans.sortedBy { it.first }),
            direction = c.direction,
            fixedWho = fixedWho,
            fixedFee = fixedFee,
            fixedTax = fixedTax,
        )

        // ⚠ It must read the very text it was learned from exactly as he said, or it is wrong.
        val back = read(spec, body)
            ?: return Learned.Refused("Finotra couldn't turn this text into a rule it can read back.")
        val matches = back.amount == c.amount && back.direction == c.direction &&
            back.balanceAfter == c.balanceAfter && back.fee == c.fee && back.tax == c.tax &&
            (c.counterparty.isNullOrBlank() || back.counterparty.equals(c.counterparty.trim().replace(SPACES, " "), ignoreCase = true))
        return if (matches) Learned.Ok(spec) else Learned.Refused("Finotra couldn't make a rule that reads this text the way you said.")
    }

    /**
     * Reads [body] with [spec], or null when the text is not in this wording. The id, account and
     * key come from the text exactly as the automatic reader finds them, so a text keeps one key
     * whoever reads it.
     */
    fun read(spec: TemplateSpec, body: String): AutoReader.Reading? {
        val m = regexOf(spec)?.matchEntire(body.trim()) ?: return null
        fun g(name: String) = try { m.groups[name]?.value } catch (_: IllegalArgumentException) { null }
        val amount = g("amount")?.let(::moneyOf) ?: return null
        val id = AutoReader.idOf(body)
        return AutoReader.Reading(
            amount = kotlin.math.abs(amount),
            direction = spec.direction,
            directionGuessed = false,
            balanceAfter = g("balance")?.let { moneyOf(it) ?: return null },
            fee = g("fee")?.let { f -> moneyOf(f)?.let { kotlin.math.abs(it) } ?: return null } ?: spec.fixedFee ?: 0L,
            tax = g("tax")?.let { t -> moneyOf(t)?.let { kotlin.math.abs(it) } ?: return null } ?: spec.fixedTax,
            counterparty = g("who")?.trim()?.replace(SPACES, " ") ?: spec.fixedWho.orEmpty(),
            reference = g("ref")?.trim(),
            id = id,
            account = AutoReader.accountOf(body),
        )
    }

    /** The template as a pattern over the whole text, ignoring spacing and capitals. */
    fun regexOf(spec: TemplateSpec): Regex? = runCatching {
        val parts = TOKEN.split(spec.pattern)
        val tokens = TOKEN.findAll(spec.pattern).map { it.value }.toList()
        val seen = mutableSetOf<String>()
        val sb = StringBuilder("""\s*""")
        parts.forEachIndexed { i, constant ->
            val moneyBefore = i > 0 && tokens[i - 1] in MONEY_TOKENS
            val moneyAfter = i < tokens.size && tokens[i] in MONEY_TOKENS
            sb.append(constantRegex(constant, looseStart = moneyBefore || i == 0, looseEnd = moneyAfter || i == parts.lastIndex))
            if (i < tokens.size) {
                val t = tokens[i]
                val name = t.removePrefix("⟦").removeSuffix("⟧")
                sb.append(
                    when (t) {
                        MONEY -> "(?:$MONEY_SLOT)"
                        DIGITS -> """\d+"""
                        WHO, REF -> if (seen.add(name)) "(?<$name>[^\\n]+?)" else "[^\\n]+?"
                        else -> if (seen.add(name)) "(?<$name>$MONEY_SLOT)" else "(?:$MONEY_SLOT)"
                    },
                )
            }
        }
        sb.append("""\s*""")
        Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }.getOrNull()

    private fun constantRegex(text: String, looseStart: Boolean, looseEnd: Boolean): String {
        if (text.isBlank()) return if (text.isEmpty() || looseStart || looseEnd) """\s*""" else """\s+"""
        val lead = text.takeWhile { it.isWhitespace() }
        val trail = text.takeLastWhile { it.isWhitespace() }
        val core = text.trim().split(SPACES).joinToString("""\s+""") { Regex.escape(it) }
        val start = if (lead.isEmpty()) "" else if (looseStart) """\s*""" else """\s+"""
        val end = if (trail.isEmpty()) "" else if (looseEnd) """\s*""" else """\s+"""
        return start + core + end
    }

    /** Where [text] is written in [body], case ignored, outside every figure; after [after] first. */
    private fun textSpan(body: String, text: String, spans: List<Triple<Int, Int, String>>, after: Int): Int? {
        val hits = generateSequence(body.indexOf(text, ignoreCase = true).takeIf { it >= 0 }) { prev ->
            body.indexOf(text, prev + 1, ignoreCase = true).takeIf { it >= 0 }
        }.filter { s -> spans.none { s < it.second && it.first < s + text.length } }.toList()
        return hits.firstOrNull { it >= after } ?: hits.firstOrNull()
    }

    /** The text with each span replaced by its slot, and every other run of digits by `⟦#⟧`. */
    private fun patternOf(body: String, spans: List<Triple<Int, Int, String>>): String {
        val sb = StringBuilder()
        var at = 0
        fun constant(s: String) = sb.append(DIGIT_RUN.replace(s, DIGITS))
        for ((s, e, token) in spans) {
            if (s < at) continue
            constant(body.substring(at, s))
            sb.append(token)
            at = e
        }
        constant(body.substring(at))
        return sb.toString().trim()
    }

    /** A figure as a slot reads it: `GHS 23.47`, `GHS-95.27`, `4612.37 GHS`, `0.00` → pesewas, signed. */
    private fun moneyOf(text: String): Long? {
        val m = SIGNED_NUMBER.find(text) ?: return null
        val v = parseMoney(m.groupValues[2].trimEnd(',')) ?: return null
        return if (m.groupValues[1] == "-") -v else v
    }

    private val BARE = Regex("""(?<![\d.,])-?\d[\d,]*\.\d{2}(?![\d])""")
    private val TOKEN = Regex("""⟦[a-z#]+⟧""")
    private val MONEY_TOKENS = setOf(AMOUNT, BALANCE, FEE, TAX, MONEY)
    private const val MONEY_SLOT =
        """(?:GH\s?[SC]|GH[₵¢]|[₵¢])\s*-?\s*\d[\d,]*(?:\.\d{1,2})?|-?\d[\d,]*(?:\.\d{1,2})?\s*(?:GHS|GHC|GH₵|GH¢|cedis?)|-?\d[\d,]*\.\d{2}"""
    private val SIGNED_NUMBER = Regex("""(-)?\s*(\d[\d,]*(?:\.\d{1,2})?)""")
    private val DIGIT_RUN = Regex("""\d+""")
    private val SPACES = Regex("""\s+""")
}
