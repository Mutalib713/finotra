package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction

/**
 * The arithmetic of splitting one payment into items (PLAN S1, 2026-12-07).
 *
 * Pure, like [summarise]: every rule here is checked on the JVM against handmade rows.
 *
 * The model, in one sentence: **the payment is the first item, and it takes whatever the other
 * items leave.** His answers, 2026-12-07:
 *  * "the split should add up the amount" → the first item's amount is `amount − extras`,
 *    worked out, never typed, so the items cannot disagree with the payment;
 *  * the fee stays the fee → items add up to `amount`; MTN's fee and tax ride with the first
 *    item's category in every total, so the categories still add up to Total spent;
 *  * every item has more than nothing in it → an extra of zero, or extras that eat the whole
 *    payment, are refused rather than stored.
 */
object Split {

    /** What the first item (the payment's own category) holds, before fee and tax. */
    fun firstAmount(amount: Long, extras: List<Long>): Long = amount - extras.sum()

    /**
     * True when these extra amounts can be saved on a payment of [amount]: each one is more than
     * zero and the first item still keeps more than zero. No extras at all is always fine — that
     * is an ordinary, unsplit payment.
     */
    fun isValid(amount: Long, extras: List<Long>): Boolean =
        extras.all { it > 0L } && firstAmount(amount, extras) > 0L

    /** Which payments offer Split: money out of any shape, cash-outs included (his pick). */
    fun canSplit(row: TransactionEntity): Boolean =
        row.parsedOk && row.direction == Direction.OUT && row.amount > 1L

    /**
     * Where one outgoing row's money goes, category by category — what every total reads.
     *
     * The first entry is the row's own label (or [UNCATEGORISED]) holding everything the extras
     * do not: its share of `amount`, plus the whole fee and tax. Each extra item follows with
     * exactly its own amount.
     *
     * ⚠ **Extras that do not fit are ignored, not trusted.** The screen and `ItemDao.saveSplit` never
     * store such a split, but a damaged backup could; counting it would push the first item
     * negative and invent a category total. Ignoring them leaves the row counted whole under its
     * own label, which is what it was before anyone split it — every total still adds up.
     */
    fun byCategory(row: TransactionEntity, extras: List<ItemEntity>, lent: Long = 0L): List<Pair<String, Long>> {
        val first = row.label ?: UNCATEGORISED
        // PLAN D1: the part he lent or paid back (already checked to fit, by Debts.partOf) is
        // not his spending. It comes off the payment's own category; the fee and tax stay there,
        // because MTN charged HIM. A loan and a split never share a row, so the split's own
        // arithmetic is only reached with lent = 0 — but if a damaged file ever has both, the
        // loan wins and the split is ignored, which still adds up.
        if (lent > 0L) return listOf(first to row.outflow() - lent)
        if (extras.isEmpty() || !isValid(row.amount, extras.map { it.amount })) {
            return listOf(first to row.outflow())
        }
        return listOf(first to row.outflow() - extras.sumOf { it.amount }) +
            extras.sortedBy { it.position }.map { it.label to it.amount }
    }

    /**
     * Every category one row touches, first item first. "Food" for an ordinary payment,
     * `[Food, Transport]` for a split one — what the list and the search show and match.
     */
    fun labels(row: TransactionEntity, extras: List<ItemEntity>): List<String> =
        byCategory(row, extras).map { it.first }.distinct()

    /** "Food + Transport", or "Food + 2 more" once it stops fitting on one line. */
    fun summaryLabel(row: TransactionEntity, extras: List<ItemEntity>): String? {
        if (extras.isEmpty()) return row.label
        val names = labels(row, extras)
        return when {
            names.size <= 2 -> names.joinToString(" + ")
            else -> names.first() + " + " + (names.size - 1) + " more"
        }
    }

    /** "Rice, Trotro" — the item names he typed, first item first. Null when he typed none. */
    fun itemNames(row: TransactionEntity, extras: List<ItemEntity>): String? =
        (listOf(row.note) + extras.sortedBy { it.position }.map { it.name })
            .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ")
}
