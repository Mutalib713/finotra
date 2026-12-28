package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CashStartEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.PESEWAS_PER_CEDI
import gh.mutalib.sika.parser.parseMoney
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Physical cash, typed by hand — the arithmetic (PLAN C1, 2026-12-07/08).
 *
 * Pure, like [summarise]: every rule here is checked on the JVM against handmade rows.
 *
 * His words: *"if i have physical cash is different from when i have momo"*. So cash is a
 * [Pocket] of its own. It is never tied to a MoMo cash-out, it never enters reconciliation
 * (Sacred Rule 3 is about MTN's balances), and every figure built from it is marked as typed.
 */

/**
 * A place money sits. **The report gives each one its own section, in this order** — his answer,
 * 2026-12-07: "MTN MoMo, then Physical cash", and when more SIMs come, each SIM gets a section
 * too. A second SIM is one more entry here (and its own rows), not a rewrite of the report.
 *
 * @param typed true when every figure in the pocket was typed by him rather than read from a
 * message. Every screen that shows such a figure marks it.
 */
enum class Pocket(val title: String, val typed: Boolean, val short: String = title) {
    MTN_MOMO("MTN MoMo", typed = false, short = "MTN"),
    // PLAN W2-4: each wallet Sika reads is a source of its own, between MTN and cash.
    TELECEL("Telecel Cash", typed = false, short = "Telecel"),
    GCB("GCB Bank", typed = false, short = "GCB"),
    CALBANK("CalBank", typed = false),
    OTHER("Other senders", typed = false, short = "other senders"),
    CASH("Physical cash", typed = true),
    ;

    /** How its figures got into Sika, in the words both exports use. */
    val how: String
        get() = when {
            typed -> "Typed by hand"
            short.endsWith("s") -> "Read from $short' messages"
            else -> "Read from $short's messages"
        }

    companion object {
        /** The pocket a wallet's rows are totalled in. */
        fun forWallet(wallet: gh.mutalib.sika.parser.Wallet): Pocket = when (wallet) {
            gh.mutalib.sika.parser.Wallet.MTN -> MTN_MOMO
            gh.mutalib.sika.parser.Wallet.TELECEL -> TELECEL
            gh.mutalib.sika.parser.Wallet.GCB -> GCB
            gh.mutalib.sika.parser.Wallet.CALBANK -> CALBANK
            gh.mutalib.sika.parser.Wallet.OTHER -> OTHER
        }
    }
}

/**
 * One pocket over one period: what came in, what went out, and what was left at the end.
 *
 * ⚠ **The pockets always add up to the report's own totals.** [summarise] builds these from the
 * same rows it builds `moneyIn` and `moneyOut` from, and `PocketTest` checks that the sum of
 * every pocket's [moneyOut] is the report's Total spent, and the same for money in.
 */
data class PocketTotals(
    val pocket: Pocket,
    val moneyIn: Long,
    /** MoMo: fees, tax and remembered gap money included, exactly as Total spent counts them. */
    val moneyOut: Long,
    /** How many rows: MoMo transactions, or typed cash entries. */
    val entries: Int,
    /**
     * What was left at the end of the period (or now, while it runs).
     * MoMo: the last balance MTN printed in the period — never worked out by Sika.
     * Cash: the starting cash plus everything typed before the period's end — worked out, and
     * marked as typed. Null when it is not known (no balance printed, no starting cash set).
     */
    val left: Long?,
    /**
     * PLAN D1, MoMo only: what left this pocket as lending or paying back a debt. Not in
     * [moneyOut] (it is not spending), shown on its own line so the pocket still accounts for
     * every cedi: everything that left MoMo = [moneyOut] + [debtOut]. Zero for cash: a typed loan
     * is a record and moves no total.
     */
    val debtOut: Long = 0L,
    /** PLAN D1, MoMo only: what arrived as a loan or a repayment. Not in [moneyIn]. */
    val debtIn: Long = 0L,
) {
    val net: Long get() = moneyIn - moneyOut
}

/**
 * Every cash entry, plus the starting cash. What [summarise] and the screens take.
 *
 * ⚠ **What "cash left" means, and what it can't do.** Sika cannot count the notes in his
 * pocket. Cash left is the starting amount plus every typed amount received minus every typed
 * amount spent. If he forgets to type a purchase, cash left is wrong by that much and nothing in
 * the app can notice — there is no MTN balance to check typed cash against. Setting the cash he
 * has now ([startFor]) puts it right again.
 */
data class CashBook(
    val entries: List<CashEntryEntity> = emptyList(),
    val start: CashStartEntity? = null,
) {
    /** True once anything at all has been typed: an entry, or a starting amount. */
    val inUse: Boolean get() = entries.isNotEmpty() || start != null

    /** Cash left after everything typed before [beforeMillis]. Null with no starting amount. */
    fun leftBefore(beforeMillis: Long): Long? =
        start?.let { s -> s.amount + entries.filter { it.occurredAt < beforeMillis }.sumOf { it.signed() } }

    /** Cash left after everything typed, whatever its date. Null with no starting amount. */
    val leftNow: Long? get() = start?.let { s -> s.amount + entries.sumOf { it.signed() } }

    companion object {
        val EMPTY = CashBook()

        /**
         * The starting amount that makes cash left come to [haveNow], given what is typed.
         *
         * ⚠ **He is asked "how much cash do you have now?", never "how much did you start
         * with?".** The second needs him to remember a past figure and to know which entries it
         * came before; the first is a number he can count. Sika works the start out from it:
         * `start = now − (typed in − typed out)`. With nothing typed yet the two are the same.
         * Typing it again later re-counts from his pocket, which is how a forgotten entry is put
         * right. The result can be below zero only if he has typed more in than he holds now.
         */
        fun startFor(haveNow: Long, entries: List<CashEntryEntity>): Long =
            haveNow - entries.sumOf { it.signed() }
    }
}

/** Received is plus, spent is minus. */
fun CashEntryEntity.signed(): Long = if (direction == Direction.IN) amount else -amount

/** The day an entry falls on, in [zone]. */
fun CashEntryEntity.dateIn(zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(occurredAt).atZone(zone).toLocalDate()

object CashEntries {

    /**
     * The amount box: "12", "12.5", "12.50", "GHS 12", "1,200.00" → pesewas. Null when it is not
     * an amount, or not more than zero. Never guessed: "12.505" is refused rather than rounded.
     */
    fun amountOf(typed: String): Long? = countOf(typed)?.takeIf { it > 0L }

    /** Like [amountOf], but zero is allowed: "I have no cash now" is a real answer. */
    fun countOf(typed: String): Long? = figureOf(typed)?.takeIf { it < A_MILLION_CEDIS }

    /** Any figure however big, for a bank balance. */
    fun figureOf(typed: String): Long? = parseMoney(typed.replace(CURRENCY, ""))

    /**
     * What the search box matches on a cash entry (PLAN C1 + K1): the same two kinds of query as
     * MoMo rows. An amount matches the entry's amount exactly; words match the category or the
     * note, and the words "cash" and "typed" match every cash entry, so a search can ask for
     * all of them at once.
     */
    fun matches(entry: CashEntryEntity, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        TransactionSearch.amountOf(q)?.let { return entry.amount == it }
        return listOf(entry.label, entry.note, "Physical cash", "typed")
            .any { it?.contains(q, ignoreCase = true) == true }
    }

    /** One line about an entry for the lists: "Rice", else its category, else what it was. */
    fun title(entry: CashEntryEntity): String =
        entry.note?.trim()?.takeIf { it.isNotEmpty() }
            ?: entry.label
            ?: if (entry.direction == Direction.IN) "Cash received" else "Cash spent"

    /**
     * Why the cash form can't be saved yet, in words for the Save button; null when it can.
     *
     * ⚠ **A time in the future is refused, not moved.** Cash typed for tomorrow would count in a
     * month that hasn't started, and quietly changing his time to "now" would be Sika deciding
     * when he spent his money.
     */
    fun problem(amountTyped: String, occurredAt: Long, nowMillis: Long): String? = when {
        amountTyped.isBlank() -> "Type an amount"
        amountOf(amountTyped) == null -> "That isn't an amount Finotra can read"
        occurredAt > nowMillis -> "That time hasn't happened yet"
        else -> null
    }

    /** A day and a time on the wall in [zone], as the instant the entry is stored under. */
    fun at(date: LocalDate, time: java.time.LocalTime, zone: ZoneId): Long =
        date.atTime(time).atZone(zone).toInstant().toEpochMilli()

    /** A million cedis is more cash than anyone types by mistake on purpose. */
    private const val A_MILLION_CEDIS = 1_000_000 * PESEWAS_PER_CEDI
    private val CURRENCY = Regex("""^\s*(?:GHS|GH₵|GH¢|GHC)\s*""", RegexOption.IGNORE_CASE)
}
