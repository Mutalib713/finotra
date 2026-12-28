package gh.mutalib.sika.parser

/**
 * The word patterns [AutoReader] looks for in a money text from any bank or wallet: money, dates, ids,
 * names, and the words that say which way it went.
 *
 * ⚠ Kept apart from MTN's and the other hand-written readers' patterns on purpose. Those match one sender's
 * exact wording; these are guesses meant for wordings nobody has seen.
 */
internal object AutoPatterns {

    private const val NUM = """(\d[\d,]*(?:\.\d{1,2})?)"""

    /**
     * `GHS 23.47`, `GHS37`, `GHs 3.5`, `GH₵ 41`, `GH¢59`, `GHC 67`, `GHS -53.89`, `GHS-95.27`, and
     * Ecobank's `GHS .11` for eleven pesewas. The space matters there: `GHS.50` could be fifty
     * cedis with a stray dot, so it is left unread rather than guessed.
     */
    val CURRENCY_FIRST = Regex("""(?<![A-Za-z])(?:GH\s?[SC](?![A-Za-z])|GH[₵¢]|[₵¢])\s*(-)?\s*(?:$NUM(?!\d)|(?<=\s)(\.\d{1,2})(?![\d.]))""", IGNORE)

    /** `4612.37 GHS`, `83 cedis`. */
    val CURRENCY_AFTER = Regex("""(?<![\d.,])(-)?$NUM\s*(?:GHS|GHC|GH₵|GH¢|(?:ghana\s+)?cedis?)(?![A-Za-z])""", IGNORE)

    /** A labelled figure with no currency but two decimals: `TRANSACTION FEE: 0.00`, `Bal: 119.87`. */
    val LABELLED_BARE = Regex(
        """\b(?:fees?|charges?|commission|tax|levy|bal(?:ance)?|amount|amt)\b\.?\s*(?:is|was|of)?\s*:?\s*(-?\d[\d,]*\.\d{2})(?!\d)""",
        IGNORE,
    )

    val IGNORED_LABEL = Regex(
        """\b(?:limits?|remaining|overdraft|up to|minimum|maximum|max|capped|airtime balance|""" +
            """data balance|bonus|bundle balance|points|loan balance|previous|prev|old|opening)\b""",
    )
    val PRICE_AT = Regex("""@\s*$""")
    val BALANCE_LABEL = Regex("""\bbal(?:ance)?\b|\bavailable\s*:?\s*$""")
    val TAX_LABEL = Regex("""\b(?:e-?levy|levy|tax|taxes|vat|nhil)\b""")
    val FEE_LABEL = Regex("""\b(?:fees?|charges?|charged|commission)\b""")
    val AMOUNT_LABEL = Regex("""\b(?:amount|amt)\b|\b(?:of|for)\s*:?\s*$""")
    val BALANCE_WORD = Regex("""\bbal(?:ance)?\b""", IGNORE)

    // ⚠ `Cr` / `Dr` (a bank's credit / debit) only in capitals, `(?-i:…)`: in any case they would
    // match a title ("Dr Mensah"). Some banks glue them to the figure: `GHS100.00Cr`.
    val IN_WORDS = Regex(
        """\b(?:payment received|cash[- ]?in|received|credited|credit|deposited|deposit|refunded|refund|""" +
            """reversed|reversal|interest|transfer from|incoming|(?-i:CR|Cr))\b|(?<=\d)(?-i:CR|Cr)\b""",
        IGNORE,
    )
    val OUT_WORDS = Regex(
        """\b(?:payment (?:made|for|of|to)|cash[- ]?out|sent|paid|debited|debit|withdrawn|withdrawal|withdrew|""" +
            """transferred|transfer to|purchased|purchase|bought|spent|deducted|charged|(?-i:DR|Dr))\b|(?<=\d)(?-i:DR|Dr)\b""",
        IGNORE,
    )
    val NOT_CASH = Regex("""\b(?:airtime|data bundle|bundle|data)\b""", IGNORE)
    val WEAK = Regex("""payment (?:for|of|to)|credit|debit|charged|deposit|cr|dr""", IGNORE)
    val NEGATION = Regex("""\b(?:not|never)\b|n't\b""", IGNORE)

    val FAILED = Regex(
        """\b(?:failed|unsuccessful|not successful|declined|could not be (?:completed|processed)|""" +
            """was not (?:completed|successful)|insufficient (?:funds|balance))\b""",
        IGNORE,
    )
    val NOT_YET = Regex("""\bwill be\b|\bwithheld\b|\bis pending\b""", IGNORE)
    val REFUNDED = Regex("""\b(?:refunded|reversal|reversed)\b""", IGNORE)
    val OTP = Regex(
        """\bOTP\b|\bone[- ]time (?:pass(?:word|code)?|code|pin)\b|\bverification code\b|\bcode is\b|""" +
            """\bauthori[sz]ation code\b""",
        IGNORE,
    )
    val ADVERT = Regex(
        """\*\d+(?:\*\d+)*#|https?://|www\.|\bdial\b|\bwin\b|\bpromo|\boffer\b|\benjoy\b|\bup to\b|""" +
            """\bstand a chance\b|\bT&Cs?\b|\bterms and conditions\b|\bsubscribe\b|\bdiscount\b|\bfor just\b|""" +
            """\bfor only\b|\bvalid for\b|\bextra\b|(?<!not )\breply\b""",
        IGNORE,
    )

    /**
     * What an id is made of after its first letter. A dot belongs to it only when the id goes on
     * after it: AT Money writes `GM260328.1028.C04014`, and stopping at the first dot left the
     * date, one key for every payment of the day, so all but the first were dropped as repeats.
     */
    private const val ID_REST = """(?:[A-Za-z0-9\-]|\.(?=\d|[A-Za-z]\d))"""

    val ID_LABELLED = Regex(
        """(?<!External\s)(?:Financial\s+)?\b(?:Transaction|Trans|Txn|Tx)\.?\s*(?:ID|No\.?|Number|Ref(?:erence)?|#)\s*[:#.]?\s*""" +
            """([A-Za-z0-9]$ID_REST{4,})""",
        IGNORE,
    )
    val ID_OPENING = Regex("""^\s*([A-Za-z0-9]{8,})\s+confirmed\b""", IGNORE)
    val ID_RECEIPT = Regex(
        """\b(?:Ref(?:erence)?\s*(?:No\.?|Number|#|ID)|Receipt\s*(?:No\.?|#)?|Confirmation\s*(?:Code|No\.?))\s*[:#.]?\s*""" +
            """([A-Za-z0-9]$ID_REST{5,})""",
        IGNORE,
    )
    val ID_BARE = Regex("""\bID\s*[:#]\s*([A-Za-z0-9]$ID_REST{5,})""", IGNORE)

    val ACCOUNT = Regex(
        """\b(?:A/?C|Acct|Account)\.?\s*(?:No\.?|Number|#)\s*[:.]?\s*([X*x\d][X*x\d]{3,})|""" +
            """\b(?:A/C|Acct)\s*[:.]?\s*([X*x\d][X*x\d]{3,})|""" +
            """\baccount ending (?:in\s+)?(\d{3,6})|""" +
            """\b(?:account|acct|a/c)\s*:?\s*([X*x]{2,}\d{3,6})\b""",
        IGNORE,
    )

    val DATE = Regex(
        """\b\d{4}-\d{2}-\d{2}(?:[ T]+\d{1,2}:\d{2}(?::\d{2})?)?\b|""" +
            """\b\d{1,2}[/-]\d{1,2}[/-]\d{2,4}(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?|""" +
            """\b\d{1,2}[\s-][A-Za-z]{3,9}[\s-]\d{4}\b""",
    )

    /** `to X`, `from X`, `at X` — X ends at the next field, a time, a full stop or a line break. */
    val WHO_AFTER = Regex(
        """\b(?:to|from|at(?!\s+\d))\s+(?!(?:your|you|my|the account)\b)([^\n.,;]+?)(?=\s+(?:on|at|with|via|for|has|have|was|is|ref|reference|""" +
            """trans|transaction|txn|your|current|new|bal|balance|avail|available|fee|fees|date|id|and|in\s+reference)\b|\s*[.,;\n]|\s*$)""",
        IGNORE,
    )
    val WHO_LABEL = Regex(
        """\b(?:Desc(?:ription)?|Narration|Narr|Info|Details?|Remarks?|Purpose|Merchant|Payee|Beneficiary|Recipient|Sender)""" +
            """\s*[:\-]\s*([^\n]+?)(?=\.\s|\.?\s*\n|\.?\s*$)""",
        IGNORE,
    )
    val WHO_BEFORE = Regex("""\b(?:to|from)\s+([^\n.,;]{2,40}?)\s+(?:for|of)\s*$""", IGNORE)
    val REFERENCE = Regex(
        """(?:(?:^|[\s.])Ref(?:erence)?\s*:|\bin\s+reference\s+to\b)\s*([^\n]+?)(?=\.\s|\.?\s*\n|\.?\s*$)""",
        IGNORE,
    )

    /** `AMA OWUSU 0240000001`: the number after a name, not a number on its own. */
    val NUMBER_AFTER_NAME = Regex("""(?<=[A-Za-z]{2})\s+\+?\d{9,13}$""")
    val SPACES = Regex("""\s+""")
}
