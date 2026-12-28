/*
 * One transaction ID, two texts: once as money out, once as money in (PLAN A2-2, Sacred Rule 4 as changed
 * 2026-12-30).
 */
package gh.mutalib.sika.sms

import gh.mutalib.sika.data.StoredText
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction

/**
 * In plain words: when he sends money from one of his lines to the other, the sender may write the same ID in
 * both texts. The second one used to be dropped as a repeat, and half of the move with it. Now the first keeps
 * the plain key and the second gets the same key with `|in` or `|out` on the end, so both are kept and reading
 * them again still adds nothing.
 *
 * ⚠ **A key already stored is never rewritten**: split items, debts, moves and backups point at it.
 */
object SecondHalf {

    private const val IN = "|in"
    private const val OUT = "|out"

    /** The key both halves share. */
    fun base(txId: String): String = txId.removeSuffix(IN).removeSuffix(OUT)

    /** [row] with the key to store it under, given what is [stored] under its plain key. */
    fun keyed(row: TransactionEntity, stored: StoredText?): TransactionEntity =
        if (stored == null || !row.parsedOk || !isOtherHalf(row, stored)) row
        else row.copy(txId = row.txId + if (row.direction == Direction.IN) IN else OUT)

    /** The same for a whole inbox. Oldest first, so the text that came first keeps the plain key. */
    fun keyed(rows: List<TransactionEntity>, stored: List<StoredText>): List<TransactionEntity> {
        val at = stored.associateByTo(HashMap()) { it.txId }
        return rows.sortedBy { it.occurredAt }.map { row ->
            keyed(row, at[row.txId]).also { at.getOrPut(it.txId) { it.asStored() } }
        }
    }

    /**
     * The other way round, in other words, and leaving another balance.
     *
     * ⚠ The balance matters because an automatic reading can guess the direction wrong: two texts about ONE
     * payment on ONE account print the same balance, and must stay one entry.
     */
    private fun isOtherHalf(row: TransactionEntity, stored: StoredText): Boolean {
        val readAs = if (stored.directionFlipped) stored.direction.opposite() else stored.direction
        if (row.direction == readAs || sameWords(row.rawBody, stored.rawBody)) return false
        if (row.balanceAfter == null || stored.balanceAfter == null) return !row.shape.isAuto
        return row.balanceAfter != stored.balanceAfter
    }

    private fun sameWords(a: String, b: String) = a.trim().replace(SPACES, " ") == b.trim().replace(SPACES, " ")
    private val SPACES = Regex("""\s+""")

    fun TransactionEntity.asStored() = StoredText(txId, direction, directionFlipped, balanceAfter, rawBody)
}
