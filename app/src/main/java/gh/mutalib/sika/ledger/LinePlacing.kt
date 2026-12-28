package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.LineSorter.Placed
import gh.mutalib.sika.ledger.LineSorter.follows
import gh.mutalib.sika.ledger.LineSorter.moved
import kotlin.math.abs

/**
 * Puts one sender's texts on its accounts, once [LineSorter] knows there are several.
 *
 * In plain words: like sorting torn strips of two receipts.
 *  1. [join]: texts whose balances carry on from each other are joined into pieces. A text that never came
 *     tears an account into several pieces.
 *  2. [overlaps]: two pieces that overlap in time are not the same account, because an account's own next text
 *     would have carried on from its own last balance.
 *  3. [settle]: a piece with a text whose SIM is known is on that SIM's account, and every piece that overlaps
 *     it is not. That usually settles all of them.
 *  4. What is left is a guess by the nearest balance, and is marked as one.
 *
 * ⚠ **"Sure" must come from a SIM or from him, never from a guess.** An earlier version walked the texts one by
 * one and was sure of whatever followed its own first guess: 3 texts in 10 were on the wrong account and marked
 * certain (found by the made-up ledgers in LineSorterTest, 2026-12-30).
 */
internal class LinePlacing(
    /** One sender's texts, oldest first. */
    private val rows: List<TransactionEntity>,
    private val lines: Set<Int>,
    /** The SIMs that belong to one account only, and which. */
    private val simLine: Map<Int, Int>,
    /** The one account with no SIM in this phone: where an unknown SIM most likely belongs. */
    private val vacant: Int?,
) {
    /** Texts of one account with nothing missing between them, by their place in [rows]. */
    private class Piece {
        val at = mutableListOf<Int>()
        var balance: Long? = null

        /** The account its SIM says, when a text in it has one. */
        var told: Int? = null
        val overlaps = mutableSetOf<Piece>()

        /** The answer, and whether it is more than a guess. */
        var line: Int? = null
        var sure = false
    }

    private val pieces = mutableListOf<Piece>()
    private val pieceOf = arrayOfNulls<Piece>(rows.size)

    fun all(): List<Placed> {
        join()
        overlaps()
        pieces.forEach { p -> p.told?.let { p.line = it; p.sure = true } }
        settle(sure = true)
        if (pieces.none { it.told != null }) nameTheFirst()
        // His answer for a text no SIM or balance could place speaks for its whole piece.
        pieces.filter { it.line == null }.forEach { p -> said(p)?.let { p.line = it; p.sure = true } }
        settle(sure = true)
        for (piece in pieces) {
            if (piece.line != null) continue
            piece.line = nearest(piece)
            settle(sure = false)
        }
        return rows.mapIndexed { i, row -> placed(row, pieceOf[i]!!) }
    }

    private fun placed(row: TransactionEntity, piece: Piece): Placed {
        if (row.lineBy == LineBy.HIM && row.line in lines) return Placed(row.id, row.line, LineBy.HIM)
        told(row)?.let { return Placed(row.id, it, LineBy.SIM) }
        return Placed(row.id, piece.line!!, if (piece.sure) LineBy.BALANCE else LineBy.GUESS)
    }

    /** What the SIM says, on this phone or on the older one a restored row came from. */
    private fun told(row: TransactionEntity): Int? =
        (if (row.simId != null) simLine[row.simId] else row.line.takeIf { row.lineBy == LineBy.SIM })?.takeIf { it in lines }

    // ---- 1. pieces -----------------------------------------------------------------------------------------

    private fun join() {
        val waiting = mutableListOf<Int>() // texts that print no balance, until a later one shows whose they were
        for (i in rows.indices) {
            if (pieceOf[i] != null) continue
            val row = rows[i]
            if (row.balanceAfter == null) {
                add(i, Piece())
                waiting += i
                continue
            }
            var fits = fitting(i)
            if (fits.isEmpty()) {
                // Two texts seconds apart can arrive in the wrong order: the one after this may belong before it.
                val first = swappedWith(i)
                if (first != null) {
                    add(first, fitting(first).singleOrNull() ?: Piece())
                    fits = fitting(i)
                }
            }
            val throughOne = if (fits.isEmpty()) waiting.firstNotNullOfOrNull { w -> through(w, i)?.let { w to it } } else null
            when {
                fits.size == 1 -> add(i, fits.single())
                throughOne != null -> {
                    val (w, piece) = throughOne
                    pieces -= pieceOf[w]!!
                    waiting -= w
                    add(w, piece)
                    add(i, piece)
                }
                // Nothing before it fits, or two accounts held the same amount: a new piece either way.
                else -> add(i, Piece())
            }
        }
    }

    private fun add(i: Int, piece: Piece) {
        if (piece.at.isEmpty()) pieces += piece
        piece.at += i
        piece.balance = rows[i].balanceAfter ?: piece.balance?.plus(moved(rows[i]))
        piece.told = piece.told ?: told(rows[i])
        pieceOf[i] = piece
    }

    /** The pieces whose last balance text [i] carries on from. One with the same SIM wins over the others. */
    private fun fitting(i: Int): List<Piece> {
        val row = rows[i]
        val sim = told(row)
        val fits = open(i).filter { (sim == null || it.told == null || it.told == sim) && follows(it.balance, row) }
        return if (sim == null) fits else fits.filter { it.told == sim }.ifEmpty { fits }
    }

    /** Not a piece that ended long ago: with enough of those, one fits by accident. */
    private fun open(i: Int): List<Piece> {
        val newest = pieces.sortedByDescending { it.at.last() }
        return newest.filterIndexed { n, p -> n <= lines.size || p.at.last() >= i - LOOK }
    }

    private fun swappedWith(i: Int): Int? = (i + 1..minOf(i + SWAP_TEXTS, rows.lastIndex)).firstOrNull { j ->
        rows[j].occurredAt - rows[i].occurredAt <= SWAP_MS && pieceOf[j] == null &&
            follows(rows[j].balanceAfter, rows[i]) && fitting(j).size < 2
    }

    /** The piece text [i] carries on from once the money of [waiting], which printed no balance, is counted. */
    private fun through(waiting: Int, i: Int): Piece? {
        val told = told(rows[waiting])
        return open(i).filter { p ->
            p.balance != null && p.at.last() < waiting && (told == null || p.told == null || p.told == told) &&
                follows(p.balance!! + moved(rows[waiting]), rows[i])
        }.singleOrNull()
    }

    // ---- 2. which pieces can't be the same account -----------------------------------------------------------

    private fun overlaps() {
        for (piece in pieces) {
            piece.at.sorted().zipWithNext().forEach { (from, to) ->
                for (k in from + 1 until to) {
                    val other = pieceOf[k]!!
                    piece.overlaps += other
                    other.overlaps += piece
                }
            }
        }
    }

    // ---- 3. settling -----------------------------------------------------------------------------------------

    /** Everything that follows from the answers so far: all accounts but one are taken by overlapping pieces. */
    private fun settle(sure: Boolean) {
        do {
            var found = false
            for (piece in pieces) {
                if (piece.line != null) continue
                val taken = piece.overlaps.filter { it.line != null && (it.sure || !sure) }
                val left = lines - taken.map { it.line!! }.toSet()
                if (left.size != 1) continue
                piece.line = left.single()
                piece.sure = sure && taken.all { it.sure }
                found = true
            }
        } while (found)
    }

    /**
     * No SIM has spoken for any text, so which account is "first" is only a name. It keeps the name it had last
     * time (his own names hang on it), or goes to the oldest text.
     */
    private fun nameTheFirst() {
        val seed = largestGroup().maxByOrNull { p -> p.at.count { rows[it].lineBy != null } } ?: return
        val last = seed.at.map { rows[it] }.filter { it.lineBy != null && it.line in lines }.groupingBy { it.line }.eachCount()
        seed.line = last.maxByOrNull { it.value }?.key ?: lines.min()
        seed.sure = true
        settle(sure = true)
    }

    /** The pieces that overlap each other, directly or through others: the biggest such group, oldest first. */
    private fun largestGroup(): List<Piece> {
        val seen = mutableSetOf<Piece>()
        return pieces.map { start ->
            val group = mutableSetOf<Piece>()
            val next = ArrayDeque(listOf(start))
            while (next.isNotEmpty()) {
                val p = next.removeFirst()
                if (seen.add(p)) { group += p; next += p.overlaps }
            }
            group.sortedBy { it.at.first() }
        }.maxByOrNull { group -> group.sumOf { it.at.size } }.orEmpty()
    }

    private fun said(piece: Piece): Int? = piece.at.map { rows[it] }
        .filter { it.lineBy == LineBy.HIM && it.line in lines }
        .groupingBy { it.line }.eachCount().maxByOrNull { it.value }?.key

    // ---- 4. guessing -----------------------------------------------------------------------------------------

    /** The account whose balance is nearest on either side, among those no overlapping piece has taken. */
    private fun nearest(piece: Piece): Int {
        val taken = piece.overlaps.mapNotNull { it.line }.toSet()
        val left = (lines - taken).ifEmpty { lines }
        if (vacant != null && vacant in left && piece.at.any { rows[it].simId != null }) return vacant
        val first = rows[piece.at.first()]
        val before = first.balanceAfter?.minus(moved(first))
        val start = piece.at.min()
        val end = piece.at.max()
        val gaps = left.mapNotNull { line ->
            val theirs = pieces.filter { it.line == line && it.balance != null }
            val earlier = theirs.filter { it.at.max() < start }.maxByOrNull { it.at.max() }?.balance
            val later = theirs.filter { it.at.min() > end }.minByOrNull { it.at.min() }?.let { rows[it.at.first()] }
                ?.let { row -> row.balanceAfter?.minus(moved(row)) }
            val each = listOfNotNull(
                if (earlier != null && before != null) abs(earlier - before) else null,
                if (later != null && piece.balance != null) abs(later - piece.balance!!) else null,
            )
            if (each.isEmpty()) null else line to each.average()
        }
        return gaps.minByOrNull { it.second }?.first
            ?: pieces.filter { it.line in left && it.at.min() < start }.maxByOrNull { it.at.max() }?.line
            ?: left.min()
    }

    private companion object {
        /** How many texts back a balance is looked for. */
        const val LOOK = 40

        /** How far ahead, in texts and in time, a text that arrived too late is looked for. */
        const val SWAP_TEXTS = 3
        const val SWAP_MS = 10 * 60_000L
    }
}
