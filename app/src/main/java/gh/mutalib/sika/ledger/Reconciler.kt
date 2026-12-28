package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet

/**
 * **The signature move. Sacred Rule 3.**
 *
 * Every MoMo message states the balance afterwards, which means the ledger can check its own
 * arithmetic instead of asking to be trusted. Walk the rows oldest-first and each one has to
 * explain the balance before it:
 *
 * ```
 * money out:  previous − amount − fee − tax  ==  balanceAfter
 * money in:   previous + amount − fee − tax  ==  balanceAfter
 * ```
 *
 * Exact, not approximate, because money is integer pesewas. A tolerance would be the place a
 * real discrepancy hides.
 *
 * **A missing message costs exactly one GAP, not a cascade.** When MTN sends no SMS for a
 * transaction, the row after the hole disagrees with the row before it — but that row's own
 * stated balance then becomes the anchor for the next check, so the chain re-synchronises
 * immediately. One hole, one flag.
 *
 * Pure Kotlin over a plain list, with no Android or database import, so the whole thing is
 * testable on the JVM against handmade sequences.
 *
 * ### One chain per wallet, and per bank account (PLAN W2-4)
 *
 * A Telecel balance is not the next step in MTN's chain, and his two GCB accounts each keep their
 * own balance. So rows are walked in separate chains, one per [chainOf] — wallet, plus the
 * account for a bank, plus the sender for an unknown one — and **a gap on one chain can never
 * involve a row of another.**
 *
 * ### A bank debit that moved nothing — his decision, 2026-12-19
 *
 * GCB sends "has been debited GHS<amount>" alerts whose printed balance is the SAME as the alert
 * before (112 of 136 steps on his main account). By the bank's own figures no money left. Such a
 * row is marked [Reconciled.UNMOVED] instead of a gap: it is listed greyed and not counted as
 * spending unless he taps "Count it". The chain carries on from the (unchanged) balance.
 *
 * ### A reversal that also returned its fee
 *
 * GCB's "debited GHS-<amount>" (a debit taken back) returned the amount AND the fee of the debit
 * it undid, while saying only the amount (seen once on his phone, 2026-12-19). When the balance is off by exactly the fee printed
 * on the debit being taken back (same account, same amount, same description, earlier), the step
 * is OK — the bank's own figures explain it.
 */
object Reconciler {

    /**
     * Which chain a row belongs to: its wallet, the account for a bank (his two GCB accounts each
     * have their own balance), the sender for an unknown wallet. Rows with different keys are
     * never compared.
     */
    fun chainOf(row: TransactionEntity): String = senderChainOf(row) + lineSuffix(row.line)

    /** PLAN A2: two accounts from one sender are two chains. The first keeps the key it always had. */
    fun lineSuffix(line: Int): String = if (line == 0) "" else "#$line"

    /** The chain before a sender's accounts are told apart. */
    fun senderChainOf(row: TransactionEntity): String = when (row.wallet) {
        // PLAN W2-8: a sender the automatic reader reads may be a bank with two accounts, each
        // with its own balance, so the masked account (when the text names one) splits it too.
        Wallet.OTHER -> "OTHER:" + row.sender.orEmpty().trim().lowercase() + ":" + row.account.orEmpty()
        else -> row.wallet.name + if (row.wallet.isBank) ":" + row.account.orEmpty() else ""
    }

    fun reconcile(rows: List<TransactionEntity>): List<Check> =
        rows.filter { it.parsedOk }
            .groupBy { chainOf(it) }
            .values
            .flatMap { walk(it) }
            // The order the rows came in, chain by chain, as before W2-4: oldest first.
            .let { checks ->
                val at = rows.associate { it.id to (it.occurredAt to it.id) }
                checks.sortedWith(compareBy({ at.getValue(it.id).first }, { at.getValue(it.id).second }))
            }

    /** One chain, oldest first. Every row in [chain] has the same [chainOf]. */
    private fun walk(chain: List<TransactionEntity>): List<Check> {
        // Oldest first. `id` breaks ties, because two messages can share a second and
        // Android's timestamp has no finer resolution — insertion order is the best
        // remaining guess at what really happened first.
        val ordered = chain.sortedWith(compareBy({ it.occurredAt }, { it.id }))

        val checks = mutableListOf<Check>()

        // A balance carried forward through every transaction, whether or not that
        // transaction stated one. Null until the ledger's first stated balance gives it
        // something to start from.
        var running: Long? = null

        // PLAN A2: the balance before the texts whose account is only a guess. They may not belong here at all, so
        // none of them is a gap, and the next sure text may carry on from before them instead.
        var guessing = false
        var beforeGuess: Long? = null

        for ((index, row) in ordered.withIndex()) {
            val actual = row.balanceAfter
            val guessed = row.lineBy == LineBy.GUESS
            if (guessed && !guessing) beforeGuess = running
            if (!guessed && guessing) {
                // Until a sure text prints a balance, there is no telling which of the two it carries on from.
                if (actual == null) beforeGuess = beforeGuess?.plus(moved(row, row.direction))
                else if (!LineSorter.follows(running, row)) running = beforeGuess
            }
            guessing = guessed || (guessing && actual == null)

            if (running == null) {
                // The very first row with a balance can never be checked — there is nothing
                // earlier to check it against, and inventing one would fabricate the
                // evidence. It becomes the anchor instead.
                checks += Check(row.id, Reconciled.UNCHECKED, null, actual)
                running = actual
                continue
            }

            // PLAN W2-4, his decision: a bank "debited" whose printed balance did not move.
            if (isBankDebit(row) && actual != null && actual == running && row.amount + row.fee > 0L) {
                checks += Check(row.id, Reconciled.UNMOVED, running, actual)
                continue
            }

            // ⚠ **Applied to every row, including ones that state no balance of their own.**
            //
            // An earlier version only compared against the last *stated* balance and forgot
            // the amounts in between, so a transaction with no balance in its text made the
            // next row look wrong by exactly that amount. A false gap is worse than a missed
            // one: it teaches you to ignore the warning.
            val expected = running + moved(row, row.direction)

            checks += when (actual) {
                // Nothing stated to compare against. Not wrong — unknown. The running figure
                // carries on so later rows are still measured from the right place.
                null -> Check(row.id, Reconciled.UNCHECKED, null, null)
                else -> Check(
                    id = row.id,
                    state = if (expected == actual || refundsItsFee(row, ordered, index, actual - expected)) {
                        Reconciled.OK
                    } else if (guessed) {
                        Reconciled.UNCHECKED
                    } else {
                        Reconciled.GAP
                    },
                    expected = expected,
                    actual = actual,
                )
            }

            // ⚠ Re-anchor on what the sender actually said, even when the check just failed.
            // Carrying the computed figure forward instead would turn one missing message
            // into every later row being wrong — and a permanently red ledger says nothing.
            running = actual ?: expected
        }
        return checks
    }

    /** What a row does to its account's balance, if its money went [way]. */
    internal fun moved(row: TransactionEntity, way: Direction): Long =
        (if (way == Direction.IN) row.amount else -row.amount) - row.fee - (row.tax ?: 0L)

    /** The text names its account, so nothing has to be worked out about which one it is on. */
    internal fun printsAccount(row: TransactionEntity): Boolean =
        (row.wallet.isBank || row.wallet == Wallet.OTHER) && !row.account.isNullOrBlank()

    internal fun isBankDebit(row: TransactionEntity): Boolean =
        row.shape == Shape.GCB_DEBITED || row.shape == Shape.CALBANK_DEBITED

    /**
     * True when [row] is a GCB debit taken back and the balance is higher than its amount explains
     * by exactly the fee printed on the debit it took back: the bank returned the fee as well.
     */
    private fun refundsItsFee(row: TransactionEntity, ordered: List<TransactionEntity>, index: Int, extra: Long): Boolean {
        if (row.shape != Shape.GCB_DEBIT_REVERSED || extra <= 0L) return false
        val undone = (index - 1 downTo 0).asSequence().map { ordered[it] }.firstOrNull {
            it.shape == Shape.GCB_DEBITED && it.amount == row.amount && sameWords(it.counterparty, row.counterparty)
        } ?: return false
        return undone.fee == extra
    }

    private fun sameWords(a: String, b: String): Boolean =
        a.trim().replace(SPACES, " ").equals(b.trim().replace(SPACES, " "), ignoreCase = true)

    private val SPACES = Regex("""\s+""")

    /**
     * For each row, when the window its gap could have happened in OPENS: the time of the last
     * earlier row **in the same chain** that stated a balance (null when there is none).
     *
     * ⚠ **The last row that STATED a balance, not simply the previous row.** A message with no
     * balance in its text cannot anchor anything, so if one sits between the hole and the row
     * that catches it, the previous-row answer names a window that excludes the moment the
     * money actually moved. Review C2: this used to be written out twice, in ReconcilePass and
     * HomeViewModel, so the alert and the Home card could disagree.
     */
    fun windowStarts(rows: List<TransactionEntity>): Map<Long, Long?> {
        val starts = HashMap<Long, Long?>(rows.size)
        rows.filter { it.parsedOk }.groupBy { chainOf(it) }.values.forEach { chain ->
            var lastStated: Long? = null
            for (r in chain.sortedWith(compareBy({ it.occurredAt }, { it.id }))) {
                starts[r.id] = lastStated
                if (r.balanceAfter != null) lastStated = r.occurredAt
            }
        }
        return starts
    }

    /** One row's verdict. [expected] is null when there was nothing to compare against. */
    data class Check(
        val id: Long,
        val state: Reconciled,
        val expected: Long?,
        val actual: Long?,
    ) {
        /**
         * How far out the arithmetic was, in pesewas. Null unless this is a [Reconciled.GAP].
         *
         * ⚠ **Signed, and the sign is the whole story** (review S4). Negative: the balance is
         * LOWER than the messages explain, so money left with no message. Positive: it is
         * HIGHER, so money arrived with no message (a missed "received" text, a refund,
         * interest). Every step after this used to throw the sign away with abs().
         */
        val difference: Long?
            get() = if (state == Reconciled.GAP && expected != null && actual != null) {
                actual - expected
            } else {
                null
            }
    }
}
