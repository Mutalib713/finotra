package gh.mutalib.sika.data

import gh.mutalib.sika.ledger.LineSorter.split
import gh.mutalib.sika.ledger.Reconciler

/**
 * Fits the accounts in a backup file to the ones already on this phone (PLAN A2-6).
 *
 * In plain words: "account 0" and "account 1" are only places in a list. On a new phone the shop line can have
 * texted first, so the file's second account is this phone's first. The payments that are in both say which is
 * which, because each of them is on one account here and one account there.
 *
 * ⚠ When nothing is in both, the file's word is dropped instead of trusted: the payments are sorted again from
 * their balances, which at worst says "guessed". Mixing up two accounts would be silently wrong.
 */
internal object RestoredLines {

    /** [rows] is every payment of the file, on this phone's accounts. [lines] is what to save. */
    data class Fitted(val rows: List<TransactionEntity>, val lines: List<LineEntity>)

    fun fit(
        rows: List<TransactionEntity>,
        lines: List<LineEntity>,
        here: List<TransactionEntity>,
        linesHere: List<LineEntity>,
    ): Fitted {
        val byKey = here.associateBy { it.txId }
        val inBoth = rows.mapNotNull { row -> byKey[row.txId]?.let { row to it } }.groupBy { Reconciler.senderChainOf(it.first) }
        val settled = settled(linesHere)

        val places = settled.mapValues { (chain, mine) -> samePlaces(inBoth[chain].orEmpty(), lines.filter { it.chain == chain }, mine) }
        val fitted = rows.map { row ->
            val to = places[Reconciler.senderChainOf(row)] ?: return@map row
            to[row.line]?.let { row.copy(line = it) } ?: row.copy(line = 0, lineBy = null)
        }
        val saved = settled(lines).flatMap { (chain, theirs) ->
            val mine = settled[chain] ?: return@flatMap theirs.map { it.copy(sims = simsHere(it.line, inBoth[chain].orEmpty())) }
            mine.mapNotNull { m -> named(m, theirs.firstOrNull { places.getValue(chain)[it.line] == m.line }) }
        }
        return Fitted(fitted, saved)
    }

    /** The senders that have several accounts, or one by his own word. A question nobody answered is asked afresh. */
    private fun settled(lines: List<LineEntity>): Map<String, List<LineEntity>> = lines.groupBy { it.chain }
        .filterValues { of -> of.split().size > 1 || of.any { it.state == LineState.JOINED } }

    /** His name from the file, on an account that has none here. Null when there is nothing to change. */
    private fun named(mine: LineEntity, theirs: LineEntity?): LineEntity? {
        val name = theirs?.name?.takeIf { mine.name == null } ?: return null
        return mine.copy(name = name, state = if (mine.state == LineState.NEW) LineState.KEPT else mine.state)
    }

    /** Which account here each account of the file is, or nothing when the payments in both don't agree on it. */
    private fun samePlaces(
        inBoth: List<Pair<TransactionEntity, TransactionEntity>>,
        theirs: List<LineEntity>,
        mine: List<LineEntity>,
    ): Map<Int, Int> {
        val found = inBoth.filter { (file, phone) -> isSure(file) && isSure(phone) }
            .groupBy({ it.first.line }, { it.second.line })
            .mapValues { (_, places) -> places.groupingBy { it }.eachCount().maxBy { it.value }.key }
        if (found.values.distinct().size != found.size) return emptyMap()
        // With one left on each side, those two are the same account.
        val theirsLeft = theirs.split().map { it.line } - found.keys
        val mineLeft = mine.split().map { it.line } - found.values.toSet()
        val last = if (found.isNotEmpty() && theirsLeft.size == 1 && mineLeft.size == 1) mapOf(theirsLeft[0] to mineLeft[0]) else emptyMap()
        return found + last
    }

    private fun isSure(row: TransactionEntity) = row.lineBy != null && row.lineBy != LineBy.GUESS

    /** The SIMs in this phone that account [line] of the file texts on, from the payments that are in both. */
    private fun simsHere(line: Int, inBoth: List<Pair<TransactionEntity, TransactionEntity>>): Set<Int> =
        inBoth.filter { (file, _) -> file.line == line && file.lineBy == LineBy.SIM }.mapNotNull { it.second.simId }.toSet()
}
