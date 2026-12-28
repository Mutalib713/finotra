package gh.mutalib.sika.parser

/**
 * Reads bank alerts — GCB Bank (sender `GCB Bank`) and CalBank (sender `CalBank`), PLAN W2-3.
 *
 * In plain words: a bank alert says "your account was debited (or credited) this much, and the
 * balance is now that much". Neither bank writes a transaction id, so the key that stops a
 * re-read from adding the same alert twice is a **fingerprint** built from the alert itself
 * (Sacred Rule 4): the account, the date-and-time printed in the text, which way, the amount,
 * the balance after, and the description. The balance is what makes it unique in practice —
 * two different alerts almost never leave the account at the same figure at the same minute —
 * and the description covers the one real case where they did (see `BankParserTest`).
 *
 * ⚠ **The date inside the text is used for the fingerprint and NOTHING else.** The row's date is
 * still Android's timestamp on the SMS (Sacred Rule 5).
 *
 * ⚠ **What this parser cannot know:** whether the money actually moved. On his phone GCB sent
 * the same "debited GHS12.00" charge on dozens of days while the balance it printed did not
 * change. Each text is read as written (one row each); deciding that a debit which left the
 * balance where it was moved no money needs the PREVIOUS balance, which is the balance chain's
 * job (PLAN W2-4), not a single text's.
 */
internal object BankParser {

    fun parseGcb(raw: String): ParseResult {
        if (GCB_PREPAID.containsMatchIn(raw)) {
            // PROFILE § 6, Rule 8: these cards are out of scope.
            return ParseResult.NotATransaction("GCB prepaid VISA card SMS — not tracked.")
        }
        val m = GCB_ALERT.find(raw) ?: return unmatched(raw, listOf(BANK_BALANCE_SIGN))

        val credited = m.groups["dir"]!!.value.equals("credited", ignoreCase = true)
        val minus = m.groups["neg"] != null
        val (shape, direction) = when {
            !credited && !minus -> Shape.GCB_DEBITED to Direction.OUT
            !credited && minus -> Shape.GCB_DEBIT_REVERSED to Direction.IN
            !minus -> Shape.GCB_CREDITED to Direction.IN
            // Never seen. A credit taken back would be money out, but guessing that from one
            // unseen wording is how a ledger goes quietly wrong, so a human looks first.
            else -> return ParseResult.Unrecognised("GCB credited a minus amount — a wording never seen before.")
        }
        val amount = parseMoney(m.groups["amt"]!!.value)
            ?: return ParseResult.Unrecognised("Matched $shape but the amount was unreadable.")
        val balance = parseSignedMoney(m.groups["bal"]!!.value)
            ?: return ParseResult.Unrecognised("Matched $shape but the balance was unreadable.")
        val fee = m.groups["fee"]?.value?.let {
            parseMoney(it) ?: return ParseResult.Unrecognised("Matched $shape but the fee was unreadable.")
        } ?: 0L
        val account = m.groups["acct"]!!.value.trim()
        val desc = m.groups["desc"]!!.value.trim()
        val dirWord = m.groups["dir"]!!.value.lowercase() + if (minus) "-" else ""

        return ParseResult.Parsed(
            ParsedTransaction(
                txId = fingerprint(account, m.groups["date"]!!.value, dirWord, amount, balance, desc),
                shape = shape,
                direction = direction,
                amount = amount,
                fee = fee,
                // A bank alert writes no tax line: unknown, not zero.
                tax = null,
                counterparty = desc,
                reference = null,
                balanceAfter = balance,
                wallet = Wallet.GCB,
                account = account,
            ),
        )
    }

    fun parseCalBank(raw: String): ParseResult {
        val m = CALBANK_ALERT.find(raw) ?: return unmatched(raw, listOf(BANK_BALANCE_SIGN))
        val credited = m.groups["dir"]!!.value.equals("credited", ignoreCase = true)
        val shape = if (credited) Shape.CALBANK_CREDITED else Shape.CALBANK_DEBITED
        val amount = parseMoney(m.groups["amt"]!!.value)
            ?: return ParseResult.Unrecognised("Matched $shape but the amount was unreadable.")
        val balance = parseSignedMoney(m.groups["bal"]!!.value)
            ?: return ParseResult.Unrecognised("Matched $shape but the balance was unreadable.")
        val account = m.groups["acct"]!!.value.trim()
        val info = m.groups["info"]!!.value.trim()
        return ParseResult.Parsed(
            ParsedTransaction(
                // CalBank prints the day only, no time; which way + amount + balance + Info
                // still make two alerts on one day different.
                txId = fingerprint(account, m.groups["date"]!!.value, m.groups["dir"]!!.value.lowercase(), amount, balance, info),
                shape = shape,
                direction = if (credited) Direction.IN else Direction.OUT,
                amount = amount,
                fee = 0L,
                tax = null,
                counterparty = info,
                reference = null,
                balanceAfter = balance,
                wallet = Wallet.CALBANK,
                account = account,
            ),
        )
    }

    /**
     * `account|date and time|debited|amount|balance|description`, money in pesewas. Runs of
     * spaces are squeezed (in the key only) so the same alert with different padding is still the
     * same alert. Documented in PROFILE § 8; pinned by `BankParserTest`.
     */
    private fun fingerprint(account: String, date: String, dir: String, amount: Long, balance: Long, desc: String) =
        listOf(account, date, dir, amount.toString(), balance.toString(), desc)
            .joinToString("|") { it.trim().replace(SPACES, " ") }

    /** A balance can be below zero on an overdrawn account: `Bal: GHS -512.30`. */
    private fun parseSignedMoney(s: String): Long? {
        val t = s.trim()
        return if (t.startsWith("-")) parseMoney(t.drop(1))?.let { -it } else parseMoney(t)
    }

    private val SPACES = Regex("""\s+""")

    /**
     * GCB's one alert shape, line by line:
     * ```
     * Hi <first name>
     * Your A/C No:XXXX1234
     * has been debited GHS12.00          ← or credited; or debited GHS-760.00 (taken back)
     * Fees: GHS 1.00                     ← only sometimes
     * Desc: ESERVICE BUNDLE CHARGE       ← may carry a payer's narration: ONE line, never trusted
     * Date: 2026-12-17 21:39
     * Bal: GHS 31.52                     ← may be minus; always the LAST line
     * ```
     * ⚠ Built on the line breaks on purpose: Desc is the only part anyone else writes, it cannot
     * cross a line, and GCB's own Date and Bal lines must follow it and end the text. So a
     * balance or date typed into Desc is never the one read.
     */
    private val GCB_ALERT = Regex(
        """^\s*Hi\b[^\n]*\n\s*Your A/C No\s*:\s*(?<acct>\S+)\s*\n""" +
            """\s*has been (?<dir>debited|credited)\s+GHS\s*(?<neg>-)?(?<amt>$MONEY_NUM)[ \t\r]*\n""" +
            """(?:\s*Fees\s*:\s*GHS\s*(?<fee>$MONEY_NUM)[ \t\r]*\n)?""" +
            """\s*Desc\s*:[ \t]*(?<desc>[^\n]*)\n""" +
            """\s*Date\s*:\s*(?<date>\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2})[ \t\r]*\n""" +
            """\s*Bal\s*:\s*GHS\s*(?<bal>-?\s*$MONEY_NUM)\s*\z""",
        IGNORE,
    )

    /** `Dear <NAME>. Your Prepaid Card …` — PROFILE Rule 8: GCB's prepaid VISA card is out. */
    private val GCB_PREPAID = Regex("""^\s*Dear\b[^\n]{0,80}?\bYour Prepaid Card\b""", IGNORE)

    /**
     * CalBank's alert: `A/C No.: 100*******123 has been debited with GHS 5.00 on 24 JUN 2026
     * Sample. Info: Cal e-bundle charge. Avail. bal: GHS 13.40. Thank you.`
     *
     * ⚠ `Info` runs to the LAST `. Avail. bal:` (greedy), because Info may carry someone else's
     * words and the bank's own balance always comes after it. Nothing typed follows the balance.
     */
    private val CALBANK_ALERT = Regex(
        """^\s*A/C No\.?\s*:\s*(?<acct>\S+)\s+has been (?<dir>debited|credited) with\s+GHS\s*(?<amt>$MONEY_NUM)""" +
            """\s+on\s+(?<date>\d{1,2}\s+[A-Za-z]{3}\s+\d{4})\b[^\n]*?\.\s*Info\s*:\s*(?<info>.*)""" +
            """\.\s*Avail\.?\s*bal\s*:\s*GHS\s*(?<bal>-?\s*$MONEY_NUM)""",
        IGNORE,
    )

    /** For the review queue: a bank's `Bal:` / `Avail. bal:` followed by a figure. */
    private val BANK_BALANCE_SIGN = Regex("""\b(?:Avail\.?\s*)?Bal(?:ance)?\.?\s*:\s*(?:GHS\s*)?-?\d""", IGNORE)
}
