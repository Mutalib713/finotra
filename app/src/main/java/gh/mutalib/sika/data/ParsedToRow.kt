package gh.mutalib.sika.data

import gh.mutalib.sika.parser.ParsedTransaction
import gh.mutalib.sika.parser.Wallet

/**
 * Turns a parsed message into a storable row.
 *
 * [occurredAt] and [rawBody] come from the SMS itself rather than the parser, which is the
 * point: the parser never sees a date and cannot invent one, and the untouched body is
 * what makes a future parser fix able to repair old rows.
 */
fun ParsedTransaction.toEntity(
    occurredAt: Long,
    rawBody: String,
    /** The SMS address. Defaults to the wallet's own sender; only [Wallet.OTHER] needs it passed. */
    sender: String? = wallet.sender,
    /** The SIM it came in on, when Android said (PLAN A2). */
    simId: Int? = null,
) = TransactionEntity(
    // ⚠ Scoped to the wallet here, in one place, so no caller can store an unscoped key.
    txId = wallet.dedupeKey(txId, sender),
    occurredAt = occurredAt,
    direction = direction,
    shape = shape,
    amount = amount,
    fee = fee,
    tax = tax,
    counterparty = counterparty,
    reference = reference,
    balanceAfter = balanceAfter,
    rawBody = rawBody,
    parsedOk = true,
    wallet = wallet,
    sender = sender,
    account = account,
    // Sacred Rule 7: an automatic reading starts as a guess; only the balance chain lifts it.
    readCheck = if (shape.isAuto) ReadCheck.GUESSED else null,
    simId = simId,
)
