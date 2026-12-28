package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.SecondHalf

/**
 * Who "he" is, as far as matching his own moves needs to know (PLAN W2-5).
 *
 * @param names each name as its words in capitals ("KOFI"); a text names him when it holds
 * every word of one of them, as whole words.
 * @param numbers his phone numbers as their last nine digits ("2XXXXXXXX"), so `0…`, `233…` and
 * `+233…` forms of one number are the same number.
 */
data class Me(val names: List<List<String>> = emptyList(), val numbers: Set<String> = emptySet())

/**
 * **"Moved between my wallets"** — PLAN W2-5, the matcher. Pure, so every rule is tested on the
 * JVM; `OwnMovePass` writes what it finds.
 *
 * In plain words: when he sends GHS 28 from MTN to his own Telecel number, MTN texts "payment to
 * TELECEL PUSH" and Telecel texts "received from MTN MOBILE MONEY … Transfer From: <his number>-
 * <his name>". Counted as they stand, that is GHS 28 spent AND GHS 28 earned, both untrue. So the
 * two rows are found and tied together, and neither counts (except MTN's fee, which is real).
 *
 * A pair needs ALL of:
 *  1. an out on one wallet and an in on another (or on another account of the same bank);
 *  2. the same amount, to the pesewa;
 *  3. at most [WINDOW_MS] apart;
 *  4. the in side names him — his name or one of his numbers — or both sides name the same
 *     account number that ends with the receiving account's own digits (his two GCB accounts).
 *
 * Or, instead of 3 and 4, the sender wrote one transaction ID in both texts (PLAN A2-2).
 *
 * ⚠ **What it cannot do:** a move to a wallet Sika doesn't read (another bank, GhanaPay) has only
 * one side, so it stays spending. A move whose in side names nobody (some bank transfers) is not
 * matched; he can't mark one by hand yet. And a coincidence — he pays someone GHS 10 on MTN in the
 * same ten minutes that someone with his name sends him GHS 10 on Telecel — would be matched;
 * that is what the per-pair undo is for.
 */
object OwnMoves {

    /**
     * Ten minutes. Measured on his real texts (2026-12-19), with Telecel's clock put right (see
     * `SmsInbox.timeFor`): across the 20 own moves this matcher finds there, the two halves were
     * never more than 15 seconds apart. Dated by the phone's receipt time instead, the worst was
     * 146 seconds. Ten minutes covers a slow network several times over, and a same-amount
     * coincidence inside it still needs his name or number on the in side.
     */
    const val WINDOW_MS: Long = 10 * 60 * 1000L

    /**
     * His names and numbers, from what the app already holds — nothing is typed for this:
     *  - the name he gave Sika at first run ([typedName], may be null);
     *  - the name a bank greets him by at the top of its own alert (GCB's `Hi <name>` line);
     *  - any phone number written right beside one of those names in one field of a text, e.g.
     *    Telecel's `Transfer From: 233XXXXXXXXX-<NAME>`. A field holding two numbers teaches none.
     */
    fun identity(rows: List<TransactionEntity>, typedName: String?): Me {
        val names = buildList {
            typedName?.let { words(it) }?.takeIf { it.isNotEmpty() }?.let(::add)
            rows.filter { it.wallet == Wallet.GCB }.forEach { row ->
                GREETING.find(row.rawBody)?.groupValues?.get(1)?.let { words(it) }
                    ?.takeIf { it.isNotEmpty() }?.let(::add)
            }
        }.distinct()
        if (names.isEmpty()) return Me()
        val numbers = rows.filter { it.parsedOk }.flatMap { row ->
            listOfNotNull(row.counterparty, row.reference).mapNotNull { field ->
                if (!namesAny(field, names)) return@mapNotNull null
                PHONE.findAll(field).map { it.groupValues[1] }.toList().singleOrNull()
            }
        }.toSet()
        return Me(names, numbers)
    }

    /**
     * New pairs among [rows], as (out, in). Rows already paired, undone by him, greyed (not
     * counted), agent cash, reversals and interest are never matched. When one row could pair
     * with several, the closest in time wins, and no row is used twice.
     */
    fun match(rows: List<TransactionEntity>, me: Me): List<Pair<TransactionEntity, TransactionEntity>> {
        val free = rows.filter(::eligible)
        val outs = free.filter { it.direction == Direction.OUT }
        val ins = free.filter { it.direction == Direction.IN }
        val candidates = ins.flatMap { into ->
            outs.filter { from ->
                from.amount == into.amount &&
                    Reconciler.chainOf(from) != Reconciler.chainOf(into) &&
                    (sameId(from, into) || kotlin.math.abs(from.occurredAt - into.occurredAt) <= WINDOW_MS &&
                        (namesMe(into, me) || sameOwnAccount(from, into)))
            }.map { from -> from to into }
        }.sortedWith(
            compareBy(
                { !sameId(it.first, it.second) },
                { kotlin.math.abs(it.first.occurredAt - it.second.occurredAt) },
                { it.second.occurredAt },
                { it.second.id },
                { it.first.id },
            ),
        )
        val used = HashSet<Long>()
        return candidates.filter { (from, into) ->
            if (from.id in used || into.id in used) false else {
                used += from.id
                used += into.id
                true
            }
        }
    }

    /** Whether the in side's own words (who and reference) name him. */
    fun namesMe(row: TransactionEntity, me: Me): Boolean {
        val text = listOfNotNull(row.counterparty, row.reference).joinToString(" ")
        if (namesAny(text, me.names)) return true
        return PHONE.findAll(text).any { it.groupValues[1] in me.numbers }
    }

    /** One transaction ID in both texts (PLAN A2-2): the sender itself says it is one move, whenever they came. */
    private fun sameId(from: TransactionEntity, into: TransactionEntity): Boolean =
        SecondHalf.base(from.txId) == SecondHalf.base(into.txId)

    private fun eligible(row: TransactionEntity): Boolean =
        row.parsedOk && row.moveWith == null && !row.moveUndone && !row.notCounted &&
            row.amount > 0L && !row.shape.isCashOut && !row.shape.isCashIn && row.shape !in NEVER

    /**
     * His two accounts at one bank: both alerts name the same full account number, and it ends
     * with the receiving account's own digits (`Transfer to 1234567890123` into `XXXX0123`).
     */
    private fun sameOwnAccount(from: TransactionEntity, into: TransactionEntity): Boolean {
        val digits = into.account?.filter { it.isDigit() }?.takeIf { it.length >= 3 } ?: return false
        return LONG_NUMBER.findAll(into.counterparty).map { it.value }
            .any { it.endsWith(digits) && it in from.counterparty }
    }

    private fun namesAny(text: String, names: List<List<String>>): Boolean {
        if (names.isEmpty()) return false
        val have = words(text).toSet()
        return names.any { name -> name.isNotEmpty() && have.containsAll(name) }
    }

    /** "Mensah  Kofi," → [MENSAH, KOFI]. Letters only; one-letter words carry nothing. */
    private fun words(text: String): List<String> =
        text.uppercase().split(NOT_LETTER).filter { it.length >= 2 }

    /** Shapes that are never half of a move: a refund or a reversal undoes a row, interest is the network's. */
    private val NEVER = setOf(Shape.GCB_DEBIT_REVERSED, Shape.TELECEL_REVERSAL, Shape.TELECEL_INTEREST)

    /** `233XXXXXXXXX`, `+233…` or `0XXXXXXXXX`, not inside a longer run of digits; the last nine kept. */
    private val PHONE = Regex("""(?<!\d)(?:\+?233|0)(\d{9})(?!\d)""")

    /** A bank account number written in full. */
    private val LONG_NUMBER = Regex("""\d{8,}""")

    /** The first line of a GCB alert: `Hi <name>`. GCB's own words, not a payer's. */
    private val GREETING = Regex("""^\s*Hi\s+([^\n]+)""", RegexOption.IGNORE_CASE)

    private val NOT_LETTER = Regex("""[^A-Z]+""")
}
