package gh.mutalib.sika.data

/**
 * The parts of a backup file, in the order they are written.
 *
 * ⚠ New columns go at the END of a [header] and new sections at the end of the list: both are how an
 * older file stays readable. ⚠ Nothing here is a row id. Ids belong to the phone that wrote the file, so
 * things are tied together by MTN's `txId` or by their own `uid`.
 */
internal enum class Section(
    val header: List<String>,
    /** What is said about a row of this section that can't be read. */
    val unreadable: String,
) {
    TRANSACTIONS(
        listOf(
            "txId", "occurredAt", "direction", "shape", "amount", "fee", "tax",
            "counterparty", "reference", "balanceAfter", "label", "labelSource", "note",
            "parsedOk", "reconciled", "rawBody", "gapNote", "gapAmount", "gapCategory",
            "wallet", "sender", "account", "countAnyway", "moveWith", "moveUndone",
            "readCheck", "directionFlipped", "line", "lineBy",
        ),
        "could not read this transaction, so it was left out.",
    ),
    CATEGORIES(
        listOf("name", "sortOrder", "isDefault", "isProtected", "isHidden", "forMoneyIn", "monthlyLimit"),
        "could not read this category.",
    ),
    RULES(listOf("counterparty", "label", "createdAt", "direction"), "could not read this rule."),
    SEMESTERS(listOf("name", "startDay", "endExclusiveDay"), "could not read this semester."),
    ITEMS(
        listOf("txId", "position", "name", "label", "amount"),
        "could not read this item, so its payment stays unsplit.",
    ),
    CASH(
        listOf("uid", "occurredAt", "direction", "amount", "label", "note", "createdAt"),
        "could not read this cash entry, so it was left out.",
    ),
    CASH_START(listOf("amount", "setAt"), "could not read the starting cash, so it was left out."),
    GOALS(
        listOf("uid", "name", "target", "targetDay", "createdAt", "reachedAt", "archivedAt"),
        "could not read this savings goal, so it was left out.",
    ),
    GOAL_MOVES(
        listOf("uid", "goalUid", "occurredAt", "direction", "amount", "note", "createdAt"),
        "could not read this amount for a goal, so it was left out.",
    ),
    DEBTS(
        listOf("uid", "person", "kind", "amount", "occurredAt", "txId", "note", "createdAt"),
        "could not read this debt, so it was left out.",
    ),
    SENDERS(
        listOf(
            "key", "address", "status", "possible", "total", "ticked", "kind", "displayName", "firstSeenAt", "lastScanAt",
        ),
        "could not read this sender, so it was left out.",
    ),
    TEMPLATES(
        listOf(
            "uid", "senderKey", "pattern", "direction", "fixedWho", "fixedFee", "fixedTax", "enabled", "createdAt",
        ),
        "could not read this learned wording, so it was left out.",
    ),

    /** ⚠ Without `sims`, on purpose: another phone gives the same SIM another number. */
    LINES(
        listOf("chain", "line", "name", "ticked", "state"),
        "could not read this account, so its payments are sorted again.",
    ),
    ;

    /** The line that opens it: `[transactions]`, `[cash-start]`. */
    val marker: String get() = "[" + name.lowercase().replace('_', '-') + "]"
}
