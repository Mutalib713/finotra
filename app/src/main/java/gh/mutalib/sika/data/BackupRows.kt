/*
 * Reads one line of the backup file back into the thing it was written from.
 *
 * ⚠ **A row that can't be read is null, and is reported. Nothing is ever guessed**, above all not an
 * amount, a date or a direction: money that was invented is worse than money that is missing.
 */
package gh.mutalib.sika.data

import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet

/** What a transaction has in a version-1 file. Anything beyond this is optional when reading. */
private const val REQUIRED_COLUMNS = 16

private fun List<String?>.text(i: Int): String? = getOrNull(i)?.takeIf { it.isNotBlank() }
private fun List<String?>.long(i: Int): Long? = getOrNull(i)?.toLongOrNull()
private fun List<String?>.int(i: Int): Int? = getOrNull(i)?.toIntOrNull()

private inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? =
    name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() }

/** PLAN W2-7. ⚠ A sender with no key or address is skipped, never guessed. */
internal fun senderOf(r: List<String?>): SenderEntity? {
    val key = r.text(0) ?: return null
    val address = r.text(1) ?: return null
    return SenderEntity(
        key = key,
        address = address,
        status = r.text(2) ?: "IDENTIFY",
        possible = r.int(3) ?: 0,
        total = r.int(4) ?: 0,
        ticked = r.getOrNull(5) == "1",
        kind = r.text(6),
        displayName = r.text(7),
        firstSeenAt = r.long(8) ?: 0L,
        lastScanAt = r.long(9) ?: 0L,
    )
}

/** PLAN A2-6. ⚠ One of a sender's several accounts. With no sender or place it is skipped, never guessed. */
internal fun lineOf(r: List<String?>): LineEntity? {
    val chain = r.text(0) ?: return null
    val line = r.int(1)?.takeIf { it >= 0 } ?: return null
    val state = enumOrNull<LineState>(r.getOrNull(4)) ?: return null
    return LineEntity(chain = chain, line = line, name = r.text(2), ticked = r.getOrNull(3) != "0", state = state)
}

/**
 * PLAN W2-8. ⚠ A wording with no uid, sender, pattern or a direction this build does not
 * know is skipped, never guessed: a wrong rule would misread every later text.
 */
internal fun templateOf(r: List<String?>): TemplateEntity? {
    val uid = r.text(0) ?: return null
    val senderKey = r.text(1) ?: return null
    val pattern = r.text(2) ?: return null
    val direction = enumOrNull<Direction>(r.getOrNull(3)) ?: return null
    return TemplateEntity(
        uid = uid,
        senderKey = senderKey,
        pattern = pattern,
        direction = direction,
        fixedWho = r.text(4),
        fixedFee = r.long(5),
        fixedTax = r.long(6),
        enabled = r.getOrNull(7) != "0",
        createdAt = r.long(8) ?: 0L,
    )
}

/**
 * PLAN G1. ⚠ A goal with no uid, no name or an unreadable or non-positive target is skipped,
 * never guessed. A date, reached or archived mark that won't read is dropped rather than
 * failing the goal: the goal and its money matter more than the mark.
 */
internal fun goalOf(r: List<String?>): GoalEntity? {
    val uid = r.text(0) ?: return null
    val name = r.text(1) ?: return null
    val target = r.long(2)?.takeIf { it > 0L } ?: return null
    val created = r.long(4) ?: return null
    return GoalEntity(
        uid = uid,
        name = name,
        target = target,
        targetDay = r.long(3),
        createdAt = created,
        reachedAt = r.long(5),
        archivedAt = r.long(6),
    )
}

/**
 * PLAN D1. ⚠ A line with no uid, no person, an unknown kind or an unreadable or non-positive
 * amount is skipped, never guessed. Whether it fits the phone's payments and keeps everyone's
 * balance at or above zero is checked when it is restored (`DebtDao.restore`), not here: that
 * needs the database.
 */
internal fun debtOf(r: List<String?>): DebtEntity? {
    val uid = r.text(0) ?: return null
    val person = r.getOrNull(1)?.let(Debts::cleanName)?.takeIf { it.isNotEmpty() } ?: return null
    val kind = enumOrNull<DebtKind>(r.getOrNull(2)) ?: return null
    val amount = r.long(3)?.takeIf { it > 0L } ?: return null
    val at = r.long(4) ?: return null
    return DebtEntity(
        uid = uid,
        person = person,
        kind = kind,
        amount = amount,
        occurredAt = at,
        txId = r.text(5),
        note = r.text(6),
        createdAt = r.long(7) ?: at,
    )
}

/** PLAN G1. ⚠ An unreadable or non-positive amount, or an unknown direction, is skipped. */
internal fun goalMoveOf(r: List<String?>): Backup.BackupGoalMove? {
    val uid = r.text(0) ?: return null
    val goalUid = r.text(1) ?: return null
    val at = r.long(2) ?: return null
    val direction = enumOrNull<Direction>(r.getOrNull(3)) ?: return null
    val amount = r.long(4)?.takeIf { it > 0L } ?: return null
    return Backup.BackupGoalMove(
        uid = uid,
        goalUid = goalUid,
        occurredAt = at,
        direction = direction,
        amount = amount,
        note = r.text(5),
        createdAt = r.long(6) ?: at,
    )
}

/**
 * PLAN C1. ⚠ An entry with an unreadable or non-positive amount, an unknown direction or no
 * uid is skipped, never guessed — the same rule as a transaction. The local id is dropped:
 * it belongs to the phone that wrote the file.
 */
internal fun cashEntryOf(r: List<String?>): CashEntryEntity? {
    val uid = r.text(0) ?: return null
    val at = r.long(1) ?: return null
    val direction = enumOrNull<Direction>(r.getOrNull(2)) ?: return null
    val amount = r.long(3)?.takeIf { it > 0L } ?: return null
    return CashEntryEntity(
        uid = uid,
        occurredAt = at,
        direction = direction,
        amount = amount,
        label = r.text(4),
        note = r.text(5),
        createdAt = r.long(6) ?: at,
    )
}

internal fun cashStartOf(r: List<String?>): CashStartEntity? {
    val amount = r.long(0) ?: return null
    val at = r.long(1) ?: return null
    return CashStartEntity(amount = amount, setAt = at)
}

/**
 * ⚠ Every money field goes through `toLongOrNull`, and a null fails the whole row.
 * A transaction with an unreadable amount is not a transaction with a zero amount.
 */
internal fun transactionOf(r: List<String?>): TransactionEntity? {
    // ⚠ The ORIGINAL sixteen, not the header's size — otherwise adding a column here would
    // make every file written by an older Sika unreadable, which is the opposite of what
    // a backup format is for.
    if (r.size < REQUIRED_COLUMNS) return null
    val txId = r[0]?.takeIf { it.isNotBlank() } ?: return null
    val occurredAt = r[1]?.toLongOrNull() ?: return null
    val direction = enumOrNull<Direction>(r[2]) ?: return null
    val shape = enumOrNull<Shape>(r[3]) ?: return null
    val amount = r[4]?.toLongOrNull() ?: return null
    val fee = r[5]?.toLongOrNull() ?: return null
    // Tax is genuinely nullable - the SMS writes "-" when there was none, which is not
    // the same as zero. An empty field here means that, and is not an error.
    val tax = r[6]?.let { it.toLongOrNull() ?: return null }
    // ⚠ A balance may be below zero (an overdrawn bank account, PLAN W2-3): toLongOrNull
    // reads "-51230" fine.
    val balanceAfter = r[9]?.let { it.toLongOrNull() ?: return null }
    // PLAN W2-1, format 11. Absent or empty in an older file: MTN, which every older row was.
    // Present but unknown (a newer Sika's wallet): the row is unreadable, never guessed MTN.
    val wallet = r.text(19)
        ?.let { enumOrNull<Wallet>(it) ?: return null }
        ?: Wallet.MTN
    return TransactionEntity(
        txId = txId,
        occurredAt = occurredAt,
        direction = direction,
        shape = shape,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = r[7].orEmpty(),
        reference = r[8],
        balanceAfter = balanceAfter,
        label = r[10],
        labelSource = enumOrNull<LabelSource>(r[11]) ?: LabelSource.NONE,
        note = r[12],
        rawBody = r[15].orEmpty(),
        parsedOk = r[13] != "0",
        reconciled = enumOrNull<Reconciled>(r[14]) ?: Reconciled.UNCHECKED,
        // Absent in a version-1 file, which is not an error.
        gapNote = r.getOrNull(16),
        // ⚠ Absent in versions 1 and 2. `gapAmount` going missing is the quiet one: the
        // gap still shows, but the money it was counted for stops being counted, and the
        // totals move without anything saying why.
        gapAmount = r.long(17),
        gapCategory = r.text(18),
        wallet = wallet,
        sender = r.text(20),
        account = r.text(21),
        // PLAN W2-4/W2-5, format 12. Absent in an older file: nothing decided.
        countAnyway = r.getOrNull(22) == "1",
        moveWith = r.text(23),
        moveUndone = r.getOrNull(24) == "1",
        // PLAN W2-8, format 13. Absent: a hand-written reader's row, trusted as before. An
        // automatic row always carries one; if it somehow doesn't, it is a guess (Rule 7).
        readCheck = enumOrNull<ReadCheck>(r.getOrNull(25)) ?: if (shape.isAuto) ReadCheck.GUESSED else null,
        directionFlipped = r.getOrNull(26) == "1",
        // PLAN A2-6, format 14. Absent: the sender's one account.
        line = r.int(27)?.coerceAtLeast(0) ?: 0,
        lineBy = enumOrNull<LineBy>(r.getOrNull(28)),
    )
}

/**
 * ⚠ **A semester with an unreadable date is skipped, never guessed.** Both are epoch days
 * — plain integers — so anything that will not parse means the file is damaged, and a
 * semester silently landing on the wrong dates would misfile every transaction under it.
 */
internal fun termOf(r: List<String?>): TermEntity? {
    val name = r.text(0) ?: return null
    val start = r.long(1) ?: return null
    val end = r.long(2) ?: return null
    if (end <= start) return null
    return TermEntity(name = name, startDay = start, endExclusiveDay = end)
}

/**
 * ⚠ An item with an unreadable or non-positive amount is skipped, never guessed — and
 * whether a payment's items still fit it is checked again when they are restored
 * (`ItemDao.restoreItems`), because a file is never trusted to add up.
 */
internal fun itemOf(r: List<String?>): Backup.BackupItem? {
    val txId = r.text(0) ?: return null
    val position = r.int(1) ?: return null
    val label = r.text(3) ?: return null
    val amount = r.long(4)?.takeIf { it > 0L } ?: return null
    return Backup.BackupItem(txId, position, r.text(2), label, amount)
}

internal fun categoryOf(r: List<String?>): CategoryEntity? {
    val name = r.text(0) ?: return null
    val order = r.int(1) ?: return null
    return CategoryEntity(
        name = name,
        sortOrder = order,
        isDefault = r.getOrNull(2) == "1",
        isProtected = r.getOrNull(3) == "1",
        isHidden = r.getOrNull(4) == "1",
        forMoneyIn = r.getOrNull(5) == "1",
        // Absent before format 7, which is not an error: no limit. An unreadable or
        // non-positive figure is read as no limit too — never guessed at — and a money-in
        // label never carries one.
        monthlyLimit = r.long(6)?.takeIf { it > 0L && r.getOrNull(5) != "1" },
    )
}

internal fun ruleOf(r: List<String?>): RuleEntity? {
    val party = r.text(0) ?: return null
    val label = r.text(1) ?: return null
    val at = r.long(2) ?: return null
    val direction = enumOrNull<Direction>(r.getOrNull(3)) ?: Direction.OUT
    return RuleEntity(party, label, at, direction)
}
