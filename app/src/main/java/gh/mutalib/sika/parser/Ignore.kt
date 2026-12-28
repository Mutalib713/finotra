package gh.mutalib.sika.parser

/** Every pattern ignores capitals: the same sender writes "Balance", "BALANCE" and "balance". */
internal val IGNORE = RegexOption.IGNORE_CASE
