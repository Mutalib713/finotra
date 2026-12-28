package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.LineState
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Shape

/**
 * **Which of a sender's accounts is each text on?** (PLAN A2-3, A2-5)
 *
 * In plain words: two MTN lines both text as `MobileMoney`, so the sender's name can't tell them apart. The
 * first of these that answers, decides:
 *  1. the account number printed in the text (banks). Those are separate chains already, so not looked at here;
 *  2. the SIM the text came in on;
 *  3. the balance: an account's next text carries on from its own last balance, to the pesewa;
 *  4. a guess, marked as one, that he can change.
 *
 * ⚠ **A new SIM number is not a new account by itself.** A replaced SIM card gets a new number for the same
 * money. So a sender is split only when the balances disagree too, and when that can't be told Finotra asks
 * ([LineState.MAYBE]) and splits nothing. One SIM carrying two accounts is only ever asked about.
 *
 * Worked out again from the texts on every pass, like the balance check, so a text that arrives late can
 * settle an earlier guess. Only his own answers are never changed.
 *
 * Pure Kotlin over lists, so it is tested on the JVM. [LinePlacing] puts each text on its account, and
 * [LinePass] writes what is found.
 */
object LineSorter {

    data class Placed(val id: Long, val line: Int, val by: LineBy?)

    /** [placed] holds only the rows that change. [lines] is every line there should now be. */
    data class Result(val placed: List<Placed>, val lines: List<LineEntity>)

    /** @param inPhone the SIMs that are in the phone now: two of those can't be one replaced card. */
    fun sort(rows: List<TransactionEntity>, known: List<LineEntity>, inPhone: Set<Int> = emptySet()): Result {
        val chains = rows.filter { it.parsedOk && !Reconciler.printsAccount(it) }.groupBy { Reconciler.senderChainOf(it) }
        val before = known.groupBy { it.chain }
        val placed = mutableListOf<Placed>()
        // A line he left out at setup has no rows at all, and must not be forgotten.
        val lines = known.filter { it.chain !in chains }.toMutableList()
        for ((chain, mine) in chains) {
            val ordered = mine.sortedWith(OLDEST_FIRST)
            val now = linesOf(chain, ordered, before[chain].orEmpty(), inPhone)
            lines += now
            val split = now.split()
            val places = if (split.size < 2) ordered.map { Placed(it.id, 0, null) } else place(ordered, now, inPhone)
            placed += places.zip(ordered).filter { (p, row) -> p.line != row.line || p.by != row.lineBy }.map { it.first }
        }
        return Result(placed, lines)
    }

    /** The accounts that are kept apart: not the ones he joined, nor the ones only asked about. */
    fun List<LineEntity>.split(): List<LineEntity> =
        filter { it.state == LineState.NEW || it.state == LineState.KEPT }.sortedBy { it.line }

    /**
     * [line] once he says "It's one account". ⚠ Every line is read again: a SIM left switched off would go on
     * being skipped while the app says it reads the account. His names are kept, for when he takes it back.
     */
    fun joined(line: LineEntity): LineEntity =
        line.copy(ticked = true, state = if (line.line == 0) line.state else LineState.JOINED)

    private fun place(rows: List<TransactionEntity>, now: List<LineEntity>, inPhone: Set<Int>): List<Placed> {
        val simLine = exclusive(now)
        val vacant = now.split().filter { l -> simLine.none { (sim, line) -> line == l.line && sim in inPhone } }
        return LinePlacing(rows, now.split().map { it.line }.toSet(), simLine, vacant.singleOrNull()?.line).all()
    }

    // ---- which accounts there are --------------------------------------------------------------------------

    private fun linesOf(
        chain: String,
        rows: List<TransactionEntity>,
        known: List<LineEntity>,
        inPhone: Set<Int>,
    ): List<LineEntity> {
        // A question is asked afresh each time: the other SIM may have spoken since, which settles it.
        val settled = known.filter { it.state != LineState.MAYBE }
        val alreadySplit = settled.split().size > 1
        val joined = settled.filter { it.state == LineState.JOINED }
        if (alreadySplit && !splitBySim(settled, rows)) return settled

        val sims = settled.split().associateTo(sortedMapOf()) { it.line to it.sims.toMutableSet() }
        sims.getOrPut(0) { mutableSetOf() } += joined.flatMap { it.sims }
        val new = mutableListOf<LineEntity>()
        for (sim in rows.mapNotNull { it.simId }.distinct() - sims.values.flatten().toSet()) {
            val of = rows.filter { it.simId == sim }
            val told = of.filter { it.lineBy == LineBy.HIM }.map { it.line }.distinct().singleOrNull()
            val answers = sims.mapValues { (line, theirs) ->
                sameAccount(rowsOn(line, theirs, rows), of, sim in inPhone && theirs.any { it in inPhone })
            }
            val one = told?.takeIf { alreadySplit && it in sims } ?: answers.entries.firstOrNull { it.value == Same.YES }?.key
            when {
                // The very first SIM is the account every row was already on.
                sims.size == 1 && sims.getValue(0).isEmpty() -> sims.getValue(0) += sim
                one != null -> sims.getValue(one) += sim
                answers.values.all { it == Same.NO } -> {
                    val line = nextLine(settled + new)
                    sims[line] = mutableSetOf(sim)
                    new += LineEntity(chain, line, state = LineState.NEW)
                }
                sims.size == 1 && new.isEmpty() -> new += LineEntity(chain, nextLine(settled), state = LineState.MAYBE, sims = setOf(sim))
            }
        }
        if (new.isEmpty() && !alreadySplit && joined.isEmpty() && looksLikeTwo(rows)) {
            // Both on the same SIMs, so the SIM will never be used to tell them apart (see [exclusive]).
            val all = rows.mapNotNull { it.simId }.toSet()
            return listOf(LineEntity(chain, 0, sims = all), LineEntity(chain, 1, state = LineState.MAYBE, sims = all))
        }
        if (new.isEmpty() && !alreadySplit && joined.isEmpty()) return emptyList() // one account: nothing to keep
        val first = settled.firstOrNull { it.line == 0 } ?: LineEntity(chain, 0)
        val rest = settled.filter { it.line != 0 } + new
        // A joined account keeps its own SIMs on its own line, so taking "It's one account" back still works.
        val onlyJoined = joined.flatMap { it.sims }.toSet() - first.sims
        return listOf(first.copy(sims = sims.getValue(0) - onlyJoined)) +
            rest.map { if (it.state == LineState.JOINED || it.state == LineState.MAYBE) it else it.copy(sims = sims.getValue(it.line)) }
    }

    private fun nextLine(lines: List<LineEntity>) = (lines.maxOfOrNull { it.line } ?: 0) + 1

    /** False when he split one SIM's texts in two by their balance: there the SIM says nothing. */
    private fun splitBySim(lines: List<LineEntity>, rows: List<TransactionEntity>): Boolean =
        exclusive(lines).isNotEmpty() || rows.any { it.lineBy == LineBy.SIM }

    /** Each SIM that belongs to one account only, and which. */
    private fun exclusive(lines: List<LineEntity>): Map<Int, Int> = lines
        .flatMap { l -> l.sims.map { it to if (l.state == LineState.JOINED) 0 else l.line } }
        .groupBy({ it.first }, { it.second })
        .filterValues { it.distinct().size == 1 }
        .mapValues { it.value.first() }

    /** What is surely on [line]: its SIMs' texts, and restored rows that another phone's SIM had settled. */
    private fun rowsOn(line: Int, sims: Set<Int>, rows: List<TransactionEntity>) = rows.filter {
        if (it.simId != null) it.simId in sims
        else it.line == line && (it.lineBy == LineBy.SIM || it.lineBy == LineBy.HIM)
    }

    private enum class Same { YES, NO, UNSURE }

    /** Whether two SIMs are one account: does the balance carry on each time the texts move from one to the other? */
    private fun sameAccount(a: List<TransactionEntity>, b: List<TransactionEntity>, bothInPhone: Boolean): Same {
        if (a.isEmpty() || b.isEmpty()) return Same.UNSURE
        val fromB = b.map { it.id }.toSet()
        var carriedOn = 0
        var broke = 0
        var running: Long? = null
        var last: Boolean? = null
        for (row in (a + b).sortedWith(OLDEST_FIRST)) {
            val here = row.id in fromB
            if (last != null && last != here && running != null && row.balanceAfter != null) {
                if (follows(running, row)) carriedOn++ else broke++
            }
            running = row.balanceAfter ?: running?.plus(moved(row))
            last = here
        }
        // A replaced card never texts again once the new one has started.
        val oneAfterTheOther = a.last().occurredAt < b.first().occurredAt || b.last().occurredAt < a.first().occurredAt
        return when {
            carriedOn > 0 && carriedOn >= broke -> Same.YES
            !oneAfterTheOther || bothInPhone -> Same.NO
            else -> Same.UNSURE
        }
    }

    /**
     * Whether one SIM's texts look like two accounts: the balance keeps going back to an older one. Measured
     * 2026-12-30 on a real MTN ledger: 1 text in 152 for one account, 71 when a second was laid over it.
     */
    private fun looksLikeTwo(rows: List<TransactionEntity>): Boolean {
        val stated = rows.filter { it.balanceAfter != null }
        val back = stated.indices.count { i ->
            i >= 2 && !follows(stated[i - 1].balanceAfter, stated[i]) &&
                (maxOf(0, i - LOOK) until i - 1).any { follows(stated[it].balanceAfter, stated[i]) }
        }
        return back >= FEWEST_BACK && back * 10 >= stated.size
    }

    // ---- the arithmetic ------------------------------------------------------------------------------------

    internal fun moved(row: TransactionEntity): Long = Reconciler.moved(row, row.direction)

    /** Whether [row]'s balance is [before] with [row]'s own money taken off or put on. */
    internal fun follows(before: Long?, row: TransactionEntity): Boolean {
        val after = row.balanceAfter ?: return false
        if (before == null) return false
        if (before + moved(row) == after) return true
        // An automatic reading may have the direction wrong, and a bank's "debited" may have moved nothing.
        return (row.shape == Shape.AUTO_READ && before + Reconciler.moved(row, row.direction.opposite()) == after) ||
            (Reconciler.isBankDebit(row) && before == after)
    }

    /** How many texts back are looked at. */
    private const val LOOK = 40

    /** Fewer jumps back than this can be texts that arrived in the wrong order. */
    private const val FEWEST_BACK = 4
}
