package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.ReadCheck
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.SecondHalf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Activity tab's list (PLAN W2-6): which rows a chip, a date range, the search box and the
 * chosen account leave on screen. It replaced the old "Transactions" screen behind "View all".
 *
 * Pure, so `ActivityTest` checks every rule on the JVM; the screen only draws [Result].
 */
object Activity {

    /** The chips across the top, his list (2026-12-18). */
    enum class Kind(val label: String) {
        ALL("All"),
        MONEY_IN("Money in"),
        MONEY_OUT("Money out"),
        /** "Moved between my wallets" — both halves. */
        MOVES("Moves"),
        /** Guessed readings, bank debits that moved nothing, and rows that don't add up. */
        NEEDS_A_LOOK("Needs a look"),
    }

    /**
     * The date filters. ⚠ **"All time" is the default**, which his list did not name: Activity is
     * "the full history", and a search that quietly looked at this month only would answer "never
     * paid them" about someone paid in October (the old screen's K1 lesson). Chosen — confirm.
     */
    enum class Range(val label: String) {
        ALL_TIME("All time"),
        TODAY("Today"),
        YESTERDAY("Yesterday"),
        LAST_7_DAYS("Last 7 days"),
        THIS_MONTH("This month"),
        LAST_MONTH("Last month"),
        CUSTOM("Custom"),
    }

    /**
     * The days a range covers, or null for all time. "Last 7 days" is today and the six before it.
     * [custom] is the first and last day he picked, both included; ignored for other ranges.
     */
    fun window(range: Range, today: LocalDate, custom: Pair<LocalDate, LocalDate>? = null): Period? = when (range) {
        Range.ALL_TIME -> null
        Range.TODAY -> Period.custom(today, today)
        Range.YESTERDAY -> today.minusDays(1).let { Period.custom(it, it) }
        Range.LAST_7_DAYS -> Period.custom(today.minusDays(6), today)
        Range.THIS_MONTH -> Period.monthOf(today)
        Range.LAST_MONTH -> Period.monthOf(today.minusMonths(1))
        Range.CUSTOM -> custom?.let { Period.custom(it.first, it.second) } ?: Period.custom(today.minusDays(29), today)
    }

    /**
     * Something about this row wants him to look: the automatic reader guessed it and the
     * balance has not confirmed it (Sacred Rule 7), a bank said "debited" but the balance didn't
     * move (not counted unless he says so), or it doesn't add up and he hasn't said what it was.
     */
    fun needsALook(row: TransactionEntity): Boolean =
        row.readCheck == ReadCheck.GUESSED ||
            row.notCounted ||
            (row.reconciled == Reconciled.GAP && row.gapCategory == null)

    fun matches(row: TransactionEntity, kind: Kind): Boolean = when (kind) {
        Kind.ALL -> true
        Kind.MONEY_IN -> row.direction == Direction.IN && !row.isOwnMove
        Kind.MONEY_OUT -> row.direction == Direction.OUT && !row.isOwnMove
        Kind.MOVES -> row.isOwnMove
        Kind.NEEDS_A_LOOK -> needsALook(row)
    }

    /** Typed cash is spending or money in, never a move, and never needs a look (no text behind it). */
    fun matches(entry: CashEntryEntity, kind: Kind): Boolean = when (kind) {
        Kind.ALL -> true
        Kind.MONEY_IN -> entry.direction == Direction.IN
        Kind.MONEY_OUT -> entry.direction == Direction.OUT
        Kind.MOVES, Kind.NEEDS_A_LOOK -> false
    }

    /** What is left on screen, newest first, and how many each chip would show. */
    data class Result(
        val rows: List<TransactionEntity>,
        val cash: List<CashEntryEntity>,
        /** Per chip, with every other filter applied — what the chip's count says. */
        val counts: Map<Kind, Int>,
    )

    /**
     * @param category the old screen's category filter, kept when Activity replaced it. Null = any.
     * @param items PLAN S1, so a split payment is found by its items and filed under each category.
     * @param people PLAN D1, so "ama" finds the payment Ama owes part of.
     */
    fun filter(
        rows: List<TransactionEntity>,
        cash: List<CashEntryEntity>,
        choice: AccountChoice,
        kind: Kind,
        window: Period?,
        query: String,
        zone: ZoneId,
        category: String? = null,
        items: Map<Long, List<ItemEntity>> = emptyMap(),
        people: (TransactionEntity) -> List<String> = { emptyList() },
    ): Result {
        fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

        val baseRows = rows.filter { row ->
            val extras = items[row.id].orEmpty()
            choice.includes(row) &&
                (window == null || window.contains(dateOf(row.occurredAt))) &&
                (category == null || row.label == category || extras.any { it.label == category }) &&
                TransactionSearch.matches(row, query, extras, people(row))
        }
        val baseCash = if (!choice.includesCash) emptyList() else cash.filter { entry ->
            (window == null || window.contains(dateOf(entry.occurredAt))) &&
                (category == null || entry.label == category) &&
                CashEntries.matches(entry, query)
        }
        val counts = Kind.entries.associateWith { k ->
            baseRows.count { matches(it, k) } + baseCash.count { matches(it, k) }
        }
        return Result(
            rows = baseRows.filter { matches(it, kind) }.sortedWith(compareByDescending<TransactionEntity> { it.occurredAt }.thenByDescending { it.id }),
            cash = baseCash.filter { matches(it, kind) }.sortedWith(compareByDescending<CashEntryEntity> { it.occurredAt }.thenByDescending { it.id }),
            counts = counts,
        )
    }
}

/**
 * What a row's details say that is not simply a stored field (PLAN W2-6).
 */
object RowFacts {

    /**
     * Who a row is with: its title wherever rows are listed. Some texts name nobody ("You saved
     * GHS 9.43"), so those take the account's own name, his name for it if he gave one. ⚠ They
     * used to say "Unreadable message", which was untrue: only a text Sika couldn't read says that.
     */
    fun who(row: TransactionEntity): String = name(row.counterparty).ifEmpty {
        if (row.parsedOk) Accounts.name(AccountChoice.of(row)) else "Unreadable message"
    }

    /**
     * A name as it is shown. Telecel writes the phone or till number in front ("0200000001-KOFI
     * SAMPLE"), and on a phone screen the number pushed the name off the end. ⚠ Only hidden: the ledger
     * keeps it, because it is how two of his own wallets are matched, and search still finds it.
     */
    fun name(counterparty: String): String = counterparty.trim().replace(NUMBER_IN_FRONT, "")

    private val NUMBER_IN_FRONT = Regex("""^\+?\d{5,}\s*-?\s*(?=\p{L})""")

    /**
     * The flag on a row whose automatic reading no balance has confirmed, or null. ⚠ A row read by
     * a wording he taught (PLAN W2-8) is not Sika's guess any more, so it doesn't say "Guessed";
     * nothing has checked it either, so it stays flagged.
     */
    fun flag(row: TransactionEntity): String? = when {
        row.readCheck != ReadCheck.GUESSED -> null
        row.shape == Shape.AUTO_TEMPLATE -> "Your rule — not checked"
        else -> "Guessed — not checked"
    }

    /** The account a row is on, saying so when that is only a guess (PLAN A2-5). */
    fun account(row: TransactionEntity): String =
        Accounts.label(AccountChoice.of(row)) + if (row.lineBy == LineBy.GUESS) ", guessed" else ""

    /**
     * How far the row was checked, in one line. A balance match proves the amount and the
     * direction only — never the name (PLAN W2, point 4) — so the words say "amount".
     */
    fun checked(row: TransactionEntity): String = when {
        row.readCheck == ReadCheck.GUESSED && row.shape == Shape.AUTO_TEMPLATE -> "Read with your rule, but no balance has checked it"
        row.readCheck == ReadCheck.GUESSED -> "Guessed — not checked"
        row.reconciled == Reconciled.UNMOVED -> "Not counted: the balance didn't change"
        row.reconciled == Reconciled.GAP -> "Doesn't add up against the balance before it"
        row.reconciled == Reconciled.OK || row.readCheck == ReadCheck.AMOUNT_AND_DIRECTION ->
            "Amount checked against your balance"
        row.lineBy == LineBy.GUESS -> "Not checked: Finotra isn't sure which account it is on"
        row.balanceAfter == null -> "Not checked: this text has no balance"
        else -> "Not checked yet: nothing before it to compare with"
    }

    /**
     * The sender's own transaction id, without the wallet name Sika puts in front of it to keep
     * wallets apart (Sacred Rule 4). Null when the sender wrote none — GCB, CalBank and some
     * other texts — because then Sika's key is a fingerprint, and a fingerprint is not an id.
     */
    fun id(row: TransactionEntity): String? {
        val key = SecondHalf.base(row.txId)
        val bare = when (row.wallet) {
            Wallet.MTN -> key
            Wallet.OTHER -> key.removePrefix("OTHER:").substringAfter(':').removeSuffix(AutoReader.REVERSED)
            else -> key.removePrefix(row.wallet.name + ":")
        }
        return bare.takeIf { it.isNotBlank() && '|' !in it }
    }

    /** The id with all but its last four characters hidden: "•••• 0011". Short ids show whole. */
    fun maskedId(row: TransactionEntity): String? {
        val id = id(row) ?: return null
        return if (id.length <= 4) id else "•••• " + id.takeLast(4)
    }
}
