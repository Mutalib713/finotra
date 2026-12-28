/*
 * How each thing in the ledger is written as one line of the backup file. The order of the values is the
 * order of its columns in [Section], and BackupReader reads them back the same way.
 */
package gh.mutalib.sika.data

private fun flag(on: Boolean): String = if (on) "1" else "0"

internal fun TransactionEntity.toRow(): List<String?> = listOf(
    txId, occurredAt.toString(), direction.name, shape.name,
    amount.toString(), fee.toString(), tax?.toString(),
    counterparty, reference, balanceAfter?.toString(),
    label, labelSource.name, note,
    flag(parsedOk), reconciled.name, rawBody, gapNote,
    gapAmount?.toString(), gapCategory,
    wallet.name, sender, account,
    flag(countAnyway), moveWith, flag(moveUndone),
    readCheck?.name, flag(directionFlipped),
    line.toString(), lineBy?.name,
)

internal fun CategoryEntity.toRow(): List<String?> = listOf(
    name, sortOrder.toString(), flag(isDefault), flag(isProtected), flag(isHidden), flag(forMoneyIn), monthlyLimit?.toString(),
)

internal fun RuleEntity.toRow(): List<String?> = listOf(counterparty, label, createdAt.toString(), direction.name)

internal fun TermEntity.toRow(): List<String?> = listOf(name, startDay.toString(), endExclusiveDay.toString())

internal fun ItemEntity.toRow(txId: String): List<String?> = listOf(txId, position.toString(), name, label, amount.toString())

internal fun CashEntryEntity.toRow(): List<String?> =
    listOf(uid, occurredAt.toString(), direction.name, amount.toString(), label, note, createdAt.toString())

internal fun CashStartEntity.toRow(): List<String?> = listOf(amount.toString(), setAt.toString())

internal fun GoalEntity.toRow(): List<String?> = listOf(
    uid, name, target.toString(), targetDay?.toString(), createdAt.toString(), reachedAt?.toString(), archivedAt?.toString(),
)

internal fun GoalMoveEntity.toRow(goalUid: String): List<String?> =
    listOf(uid, goalUid, occurredAt.toString(), direction.name, amount.toString(), note, createdAt.toString())

internal fun DebtEntity.toRow(): List<String?> =
    listOf(uid, person, kind.name, amount.toString(), occurredAt.toString(), txId, note, createdAt.toString())

internal fun SenderEntity.toRow(): List<String?> = listOf(
    key, address, status, possible.toString(), total.toString(), flag(ticked), kind, displayName,
    firstSeenAt.toString(), lastScanAt.toString(),
)

internal fun LineEntity.toRow(): List<String?> = listOf(chain, line.toString(), name, flag(ticked), state.name)

internal fun TemplateEntity.toRow(): List<String?> = listOf(
    uid, senderKey, pattern, direction.name, fixedWho, fixedFee?.toString(), fixedTax?.toString(), flag(enabled), createdAt.toString(),
)
