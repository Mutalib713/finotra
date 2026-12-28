package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.parseMoney

/**
 * What the search box on the Transactions screen matches (PLAN K1, 2026-12-06).
 *
 * Pure, so every rule below is tested on the JVM.
 *
 * Two kinds of query, because people search two ways:
 *  - **An amount** — "50", "50.00", "GHS 50", "GH¢ 1,000". Matches a transaction whose amount,
 *    or amount plus fee, is EXACTLY that, so "50" finds the GHS 50.00 payment and not every
 *    row whose ID happens to contain the digits 5 and 0. A short number can also be part of a
 *    name ("Merchant 104901"), so names are still checked.
 *  - **Words** — matched anywhere in the name MTN wrote, the label, the note, the reference
 *    the sender typed, and MTN's transaction ID (a long number is an ID, not an amount).
 *
 * Case is ignored. An empty query matches everything.
 */
object TransactionSearch {

    /** Seven digits and up is an ID or a phone number, never an amount anyone types. */
    private const val LONGEST_AMOUNT_DIGITS = 6

    /**
     * @param items PLAN S1: the row's extra items, if it is split. "rice" finds the payment whose
     * second item is Rice; "transport" finds a payment split partly into Transport; and an item's
     * own amount ("10" for the GHS 10 trotro inside a GHS 30 payment) finds the payment too.
     */
    fun matches(
        row: TransactionEntity,
        query: String,
        items: List<ItemEntity> = emptyList(),
        /** PLAN D1: who this payment was lent to or paid back by. "ama" finds the bill Ama shares. */
        people: List<String> = emptyList(),
    ): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true

        val asAmount = amountOf(q)
        if (asAmount != null) {
            return row.amount == asAmount ||
                row.amount + row.fee == asAmount ||
                // Fee AND tax: the figure the report counts as having left the wallet.
                row.outflow() == asAmount ||
                items.any { it.amount == asAmount } ||
                row.counterparty.contains(q, ignoreCase = true)
        }
        return (
            listOf(RowFacts.who(row), row.counterparty, row.label, row.note, row.reference, row.txId) +
                items.flatMap { listOf(it.name, it.label) } + people
            )
            .any { it?.contains(q, ignoreCase = true) == true }
    }

    /** "50", "50.5", "GHS 50", "gh¢1,000.00" → pesewas. Null when it is not an amount. */
    internal fun amountOf(query: String): Long? {
        val bare = query.replace(CURRENCY, "").replace(",", "").trim()
        if (!NUMBER.matches(bare)) return null
        if (bare.substringBefore('.').length > LONGEST_AMOUNT_DIGITS) return null
        return parseMoney(bare)
    }

    private val CURRENCY = Regex("""^\s*(?:GHS|GH₵|GH¢|GHC)\s*""", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("""\d+(?:\.\d{1,2})?""")
}
