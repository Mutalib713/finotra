package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What the home-screen widgets say (PLAN W1, 2026-12-15; redesigned and joined by three more in
 * PLAN W3, 2026-12-22), worked out without Android.
 *
 * In plain words: a widget is a small card on the phone's home screen. Android draws it, not
 * Sika, so Sika can only hand it finished text. This file decides that text; the cards in
 * `widget/` only put it in place. Keeping the deciding here means `WidgetTest` can check every
 * rule on the laptop, with no phone.
 *
 * ### Every figure comes from a function another screen already uses
 *
 *  * **Spent** is [HomeFigures.month]'s `moneyOut`: the very call Home's headline card makes,
 *    so typed cash (C1) is in it and money lent or paid back (D1) is not.
 *  * **Needs a category** is [HomeFigures.needsCategory], the rule behind Home's "N still need
 *    a category" (a fully lent payment doesn't need one).
 *  * **Closest to its limit** is the first of [Budget.progress], B1's own list, which is
 *    sorted biggest share of the limit first.
 *  * **The seven bars** are [HomeFigures.lastDays], the report's own bars for those days.
 */
object WidgetFigures {

    /** Everything a card can show. A null part is left off the card. */
    data class Content(
        /** "DECEMBER". */
        val month: String,
        /** Pesewas, for tests; [spentText] is what is shown. */
        val spent: Long,
        val spentText: String,
        /** The small line under the figure: "Spent this month", then [notes] when there are any. */
        val caption: String,
        /** What Home explains about the figure: typed cash in it, lent money left out. Or null. */
        val notes: String?,
        /** The newest transaction. Null when Sika has never read one. */
        val newest: Newest?,
        /** The category closest to (or furthest past) its limit. Null with no limits set. */
        val limit: Limit?,
        /** The last seven days, oldest first, today last. */
        val days: List<Day>,
    ) {
        /** "SPENT IN DECEMBER", Home's own heading. */
        val heading: String get() = "SPENT IN $month"
    }

    data class Newest(
        /** Who it was to or from: "KWAME CHOP BAR". */
        val name: String,
        /** "−GHS 120.00" out, "+GHS 20.00" in — the signs Home's list uses. */
        val amountText: String,
        /** What stands out in front of [detail]: "Needs a category", or a guessed reading's flag. */
        val lead: String?,
        /** "Food · MTN · 4:40PM", with the date in front of the time when it wasn't today. */
        val detail: String,
        val needsCategory: Boolean,
        /** Read automatically and not yet confirmed by a balance (Sacred Rule 7). */
        val guessed: Boolean,
        /** What picks the icon: money in, a move between his own wallets, or [category]. */
        val incoming: Boolean,
        val moved: Boolean,
        val category: String?,
    )

    data class Limit(
        val category: String,
        /** "GHS 54.00 left", "nothing left" or "GHS 20.75 over". */
        val leftText: String,
        /** Rounded down, as on Home. Past 100 when he is over. */
        val percent: Int,
        /** At or past 80%: drawn in the Warn colour, as on Home's Limits card. */
        val alerting: Boolean,
    )

    /** One bar of the week. */
    data class Day(
        /** "T", under the bar. */
        val letter: String,
        /** "Tue 22 Dec", read aloud by a screen reader. */
        val title: String,
        val spent: Long,
        /** 0f to 1f: this day against the biggest of the seven. */
        val share: Float,
    )

    /** The words on a payment that still waits for a category. */
    const val NEEDS_CATEGORY = "Needs a category"

    /** The words on money in with nothing else to say about it. */
    const val MONEY_IN = "Money in"

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mma")

    /** Home's own date-and-time pattern for a list row ("15 Dec, 4:40PM"). */
    private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, h:mma")

    /** Home's own month pattern for the headline ("DECEMBER"). */
    private val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM")

    /**
     * @param all every wallet's rows (the readable ones, as Home reads them), any order. PLAN
     * W2-6: a widget is always "All accounts" — a move between his wallets counts once (only
     * its fee), and a bank debit whose balance didn't move is left out, because [HomeFigures.month]
     * reads the same rules every total does (`ledger/Counting.kt`).
     * @param items the extra items of split payments, by transaction id (S1).
     * @param categories the category table, for B1's limits.
     */
    fun build(
        all: List<TransactionEntity>,
        items: Map<Long, List<ItemEntity>>,
        categories: List<CategoryEntity>,
        cash: CashBook,
        debts: DebtBook,
        today: LocalDate,
        zone: ZoneId,
    ): Content {
        val month = HomeFigures.month(all, today, zone, items, cash, debts)
        val notes = listOfNotNull(
            month.cashOut.takeIf { it > 0L }?.let { "${it.asCedis()} of it typed cash" },
            month.debts.moneyOut.takeIf { it > 0L }?.let { "not counting ${it.asCedis()} lent or paid back" },
        ).takeIf { it.isNotEmpty() }?.joinToString(", ")
        // A bank debit whose balance never moved is no payment, so it is never the newest one.
        val newest = all.filterNot { it.notCounted }
            .maxWithOrNull(compareBy<TransactionEntity> { it.occurredAt }.thenBy { it.id })
        return Content(
            month = MONTH.format(month.period.start).uppercase(),
            spent = month.moneyOut,
            spentText = month.moneyOut.asCedis(),
            caption = listOfNotNull("Spent this month", notes).joinToString(", "),
            notes = notes,
            newest = newest?.let { newest(it, items[it.id].orEmpty(), debts, today, zone, walletFor(it, all)) },
            limit = Budget.progress(categories, month.slices).firstOrNull()?.let(::limit),
            days = days(HomeFigures.lastDays(all, today, zone, items, cash, debts)),
        )
    }

    /**
     * PLAN W2-6: with more than one wallet on record, whose payment it was: "MTN", "CalBank", or
     * an automatically read sender's own name ("PayApp"). Null when there is only one wallet.
     * Compared by name, not by [Wallet]: two such senders are both `OTHER` there.
     */
    fun walletFor(row: TransactionEntity, all: List<TransactionEntity>): String? {
        val own = Accounts.short(row)
        return own.takeIf { all.any { other -> Accounts.short(other) != own } }
    }

    /** One row as a card's "newest" line. [wallet] is [walletFor]'s answer. */
    fun newest(
        row: TransactionEntity,
        extras: List<ItemEntity>,
        debts: DebtBook,
        today: LocalDate,
        zone: ZoneId,
        wallet: String? = null,
    ): Newest {
        val incoming = row.direction == Direction.IN
        val needs = HomeFigures.needsCategory(row, debts)
        val flag = RowFacts.flag(row)
        // "Lent to Ama + Kofi" first, as on Home's list: it changes what the payment counts as.
        val debtText = Debts.rowText(debts.linesFor(row.txId))
        val what = when {
            row.isOwnMove -> MOVED_LABEL
            incoming -> if (debtText == null) MONEY_IN else null
            // A split reads "Food + Transport", like the list; an ordinary payment its category.
            else -> Split.summaryLabel(row, extras)
        }
        val name = RowFacts.who(row)
        return Newest(
            name = name,
            amountText = signed(row),
            lead = flag ?: NEEDS_CATEGORY.takeIf { needs },
            detail = listOfNotNull(
                debtText,
                what,
                wallet.takeIf { it != name },
                whenText(row, today, zone),
            ).joinToString(" · "),
            needsCategory = needs,
            guessed = flag != null,
            incoming = incoming,
            moved = row.isOwnMove,
            category = row.label,
        )
    }

    /** "−GHS 35.00" or "+GHS 20.00". */
    fun signed(row: TransactionEntity): String =
        (if (row.direction == Direction.IN) "+" else "−") + row.amount.asCedis()

    /** "4:40PM" today, "15 Dec, 4:40PM" on any other day. */
    fun whenText(row: TransactionEntity, today: LocalDate, zone: ZoneId): String {
        val at = Instant.ofEpochMilli(row.occurredAt).atZone(zone)
        return (if (at.toLocalDate() == today) TIME else DATE_TIME).format(at)
    }

    private fun limit(p: BudgetProgress) =
        Limit(p.category, leftText = Budget.leftText(p), percent = p.percent, alerting = p.level != null)

    private fun days(bars: List<BucketSpend>): List<Day> {
        val biggest = bars.maxOfOrNull { it.amount }?.coerceAtLeast(1L) ?: 1L
        return bars.map { Day(it.tiny, it.title, it.amount, share = it.amount.coerceAtLeast(0L).toFloat() / biggest) }
    }
}
