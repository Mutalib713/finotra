package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.Csv
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asPlainCedis
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One report as a CSV file to share (R6, 2026-12-06). Pure, so the arithmetic is tested on
 * the JVM; writing the file and the share sheet live in `ui/report/ShareReport.kt`.
 *
 * Three blocks, each with its own heading row, so the file reads top to bottom in a
 * spreadsheet: the totals, the categories, then every transaction.
 *
 * ⚠ **Amounts are plain decimals — `193.15`, never `GHS 193.15`.** A spreadsheet can add up
 * a number; it cannot add up text with a currency in front of it.
 *
 * ⚠ **Every text field goes through [Csv.guardFormula]** — counterparty names, labels, notes
 * and the period's own name. They come from MTN's messages and from typing, and a field that
 * starts with `=` runs as a formula when the file is opened in Excel or Sheets.
 *
 * ⚠ **A tax MTN did not state is left EMPTY, not written as 0** — the same rule as the report.
 */
object ReportCsv {

    /** Excel reads a CSV without this as the old Windows code page, and "1–7 Dec" breaks. */
    private const val BOM = "\uFEFF"
    private const val NEWLINE = "\r\n" // RFC 4180's line ending

    private val DATE = DateTimeFormatter.ISO_LOCAL_DATE
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * @param labelMoneyIn PLAN I1. On: money-in rows carry their label in the Category column,
     * and a "Money in by label" block follows the categories. Off: both stay out, as on screen.
     */
    fun build(
        s: PeriodSummary,
        zone: ZoneId,
        today: LocalDate = LocalDate.now(zone),
        labelMoneyIn: Boolean = false,
        /**
         * PLAN W2-6: which accounts [s] was built from — "All accounts", "GCB Bank ending 1234".
         * Said in the file, so a one-account report is never read as the whole picture.
         */
        account: String = ALL_ACCOUNTS,
    ): String {
        val blocks = listOf(
            totals(s, today, account),
            sources(s),
            categories(s),
            if (labelMoneyIn) moneyIn(s) else emptyList(),
            splits(s, zone),
            payments(s, zone, labelMoneyIn),
            cash(s, zone, labelMoneyIn),
            debts(s, zone),
        ).filter { it.isNotEmpty() }
        // An empty line between two blocks, which is how a spreadsheet shows them apart.
        val lines = blocks.reduce { above, next -> above + listOf(emptyList<String?>()) + next }
        return BOM + lines.joinToString(NEWLINE) { Csv.row(it) } + NEWLINE
    }

    private fun totals(s: PeriodSummary, today: LocalDate, account: String): List<List<String?>> = buildList {
        add(listOf(TITLE, text(s.period.label)))
        add(listOf("Accounts", text(account)))
        add(listOf("From", DATE.format(s.period.start)))
        add(listOf("To", DATE.format(lastDay(s.period, today))))
        add(listOf("Money out", s.moneyOut.asPlainCedis()))
        add(listOf("Money in", s.moneyIn.asPlainCedis()))
        // PLAN D1: lending and being paid back are not spending or income, so they are not in
        // the two lines above. Each gets its own line, so every cedi MoMo moved is still here.
        if (!s.debts.isEmpty) {
            add(listOf("Lent (not in money out)", s.debts.lent.asPlainCedis()))
            add(listOf("Paid back by you (not in money out)", s.debts.repaidByMe.asPlainCedis()))
            add(listOf("Paid back to you (not in money in)", s.debts.repaidToMe.asPlainCedis()))
            add(listOf("Borrowed (not in money in)", s.debts.borrowed.asPlainCedis()))
        }
        if (s.hasMoves) add(listOf("$MOVED_LABEL (not in money out or in)", s.moved.asPlainCedis()))
        if (s.notCountedRows > 0) {
            add(listOf("Not counted: bank said debited, balance didn't change", s.notCounted.asPlainCedis()))
        }
        add(listOf("Fees paid", s.feesPaid.asPlainCedis()))
        add(listOf("Tax paid", s.taxPaid.asPlainCedis()))
        if (s.taxUnstated > 0) add(listOf("Payments with no tax stated", s.taxUnstated.toString()))
        add(listOf("Transactions", s.rows.size.toString()))
        if (s.hasCash) add(listOf("Cash entries typed by hand", s.cashRows.size.toString()))
    }

    /**
     * Each source of money on its own line, then all together. The lines add up to "Money out" and
     * "Money in" above, because summarise builds them from the same rows.
     */
    private fun sources(s: PeriodSummary): List<List<String?>> = if (!s.hasSources) emptyList() else buildList {
        add(POCKET_HEADER)
        s.pockets.forEach { p ->
            add(
                listOf(
                    text(p.pocket.title), p.moneyIn.asPlainCedis(), p.moneyOut.asPlainCedis(), p.left?.asPlainCedis(),
                    p.entries.toString(),
                    p.pocket.how,
                ),
            )
        }
        add(
            listOf(
                if (s.pockets.size > 2) "All together" else "Both together",
                s.moneyIn.asPlainCedis(), s.moneyOut.asPlainCedis(), null,
                s.pockets.sumOf { it.entries }.toString(), null,
            ),
        )
        if (!s.debts.isEmpty) {
            add(
                listOf(
                    "Lent and borrowed", s.debts.moneyIn.asPlainCedis(), s.debts.moneyOut.asPlainCedis(), null, null,
                    "Not spending, not money in",
                ),
            )
        }
    }

    private fun categories(s: PeriodSummary) = labelled(listOf("Category", "Money out"), s.slices)
    private fun moneyIn(s: PeriodSummary) = labelled(listOf("Money in by label", "Money in"), s.sources)

    private fun labelled(header: List<String?>, slices: List<CategorySlice>): List<List<String?>> =
        if (slices.isEmpty()) emptyList()
        else listOf(header) + slices.map { listOf(text(it.label), it.amount.asPlainCedis()) }

    /**
     * PLAN S1: every split payment, one line per item. The first item's figure includes MTN's fee and tax,
     * the same rule as the category totals above, so these lines add up to them.
     */
    private fun splits(s: PeriodSummary, zone: ZoneId): List<List<String?>> = if (s.items.isEmpty()) emptyList() else buildList {
        add(SPLIT_HEADER)
        s.rows.sortedWith(OLDEST_FIRST).forEach { row ->
            val extras = s.items[row.id] ?: return@forEach
            val at = DATE.format(Instant.ofEpochMilli(row.occurredAt).atZone(zone))
            val names = listOf(row.note) + extras.sortedBy { it.position }.map { it.name }
            Split.byCategory(row, extras).forEachIndexed { i, (label, amount) ->
                add(listOf(at, text(RowFacts.who(row)), text(names.getOrNull(i)), text(label), amount.asPlainCedis()))
            }
        }
    }

    /** Oldest first: a statement reads forwards in time, like MTN's own. */
    private fun payments(s: PeriodSummary, zone: ZoneId, labelMoneyIn: Boolean): List<List<String?>> =
        listOf(HEADER) + s.rows.sortedWith(OLDEST_FIRST).map { row ->
            val at = Instant.ofEpochMilli(row.occurredAt).atZone(zone)
            val extras = s.items[row.id]
            // ⚠ A label on money in is written only while the switch is on (PLAN I1), the same as the
            // screen; off, the file must not show what the app hides.
            val label = when {
                row.direction == Direction.IN -> row.label.takeIf { labelMoneyIn }
                extras != null -> Split.labels(row, extras).joinToString(" + ")
                else -> row.label
            }
            listOf(
                DATE.format(at),
                TIME.format(at),
                if (row.direction == Direction.OUT) "Out" else "In",
                text(RowFacts.who(row)),
                row.amount.asPlainCedis(),
                row.fee.asPlainCedis(),
                row.tax?.asPlainCedis(),
                row.balanceAfter?.asPlainCedis(),
                text(label),
                text(extras?.let { Split.itemNames(row, it) } ?: row.note),
                text(RowFacts.id(row)),
                // His name for a sender he added, never "Another sender" for all of them (W2-7).
                text(Accounts.name(AccountChoice.of(row))),
                countedWords(row),
            )
        }

    /** PLAN W2-4: whether the row is in the totals, and why not when it isn't. */
    private fun countedWords(row: TransactionEntity): String = when {
        row.notCounted -> "No: balance didn't change"
        row.isOwnMove && row.direction == Direction.OUT && row.fee + (row.tax ?: 0L) > 0L -> "Fee only: $MOVED_LABEL"
        row.isOwnMove -> "No: $MOVED_LABEL"
        else -> "Yes"
    }

    /**
     * PLAN C1: typed cash, with a heading row of its own. A cash entry has no fee, tax, balance or MTN id,
     * and leaving those columns empty among the payments would read as "MTN did not say".
     */
    private fun cash(s: PeriodSummary, zone: ZoneId, labelMoneyIn: Boolean): List<List<String?>> =
        if (s.cashRows.isEmpty()) emptyList()
        else listOf(CASH_HEADER) + s.cashRows.sortedWith(compareBy({ it.occurredAt }, { it.id })).map { c ->
            val at = Instant.ofEpochMilli(c.occurredAt).atZone(zone)
            listOf(
                DATE.format(at),
                TIME.format(at),
                if (c.direction == Direction.OUT) "Out" else "In",
                c.amount.asPlainCedis(),
                text(if (c.direction == Direction.OUT || labelMoneyIn) c.label else null),
                text(c.note),
                "Typed by hand",
            )
        }

    /**
     * PLAN D1: every debt line in the period, each marked: part of a payment (its money is in the "Lent" and
     * "Paid back" totals) or typed (in no total).
     */
    private fun debts(s: PeriodSummary, zone: ZoneId): List<List<String?>> {
        if (!s.hasDebts) return emptyList()
        val linked = s.rows.flatMap { row -> s.debtLines[row.txId].orEmpty() }
        // The same id the payment's own line shows, so the two can be matched in a spreadsheet.
        val ids = s.rows.associate { it.txId to RowFacts.id(it) }
        return listOf(DEBT_HEADER) + (linked + s.typedDebts).sortedWith(compareBy({ it.occurredAt }, { it.id })).map { d ->
            listOf(
                DATE.format(Instant.ofEpochMilli(d.occurredAt).atZone(zone)),
                text(d.person),
                DEBT_WORDS.getValue(d.kind),
                d.amount.asPlainCedis(),
                text(d.note),
                if (d.txId != null) "Part of a payment" else "Typed by hand",
                text(d.txId?.let(ids::get)),
            )
        }
    }

    /** What the report is called everywhere he sees it: screen, PDF, CSV, file name (PLAN W2). */
    const val TITLE = "Transaction report"

    /** The account line of a report built from every account. */
    const val ALL_ACCOUNTS = "All accounts"

    /**
     * `transaction-report-all-accounts-2026-12-01-to-2026-12-06.csv` — the name, the accounts
     * (PLAN W2-6) and the dates, so a folder of them sorts itself and two accounts' reports for
     * the same month never overwrite each other. The PDF (K2) shares the name with its own
     * [extension].
     */
    fun fileName(
        period: Period,
        today: LocalDate,
        extension: String = "csv",
        account: String = ALL_ACCOUNTS,
    ): String =
        "${slug(TITLE)}-${slug(account)}-${DATE.format(period.start)}-to-${DATE.format(lastDay(period, today))}.$extension"

    /** "GCB Bank ending 1234" → "gcb-bank-ending-1234": letters and digits only, safe in any folder. */
    private fun slug(words: String): String =
        words.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "account" }

    /** The last day the file covers: the period's last day, or today if it is still running. */
    private fun lastDay(period: Period, today: LocalDate): LocalDate =
        minOf(period.endExclusive.minusDays(1), today).let { if (it.isBefore(period.start)) period.start else it }

    private fun text(value: String?): String? = Csv.guardFormula(value)

    /** PLAN S1: the split-payments block. "Money out" includes the fee on the first item. */
    val SPLIT_HEADER = listOf("Split payment", "Counterparty", "Item", "Category", "Money out")

    /** PLAN D1: the lent-and-borrowed block. */
    val DEBT_HEADER = listOf("Debt date", "Person", "What", "Amount", "Note", "Recorded", "Transaction ID")

    private val DEBT_WORDS = mapOf(
        gh.mutalib.sika.data.DebtKind.LENT to "You lent",
        gh.mutalib.sika.data.DebtKind.BORROWED to "You borrowed",
        gh.mutalib.sika.data.DebtKind.REPAID_TO_ME to "Paid you back",
        gh.mutalib.sika.data.DebtKind.REPAID_BY_ME to "You paid back",
    )

    /** PLAN C1: one line per source of money, then both together. */
    val POCKET_HEADER = listOf("Source", "Money in", "Money out", "Balance at the end", "Entries", "How it was recorded")

    /** PLAN C1: the physical-cash block. */
    val CASH_HEADER = listOf("Physical cash date", "Time", "Direction", "Amount", "Category", "Note", "Recorded")

    val HEADER = listOf(
        "Date", "Time", "Direction", "Counterparty", "Amount", "Fee", "Tax",
        "Balance after", "Category", "Note", "Transaction ID",
        // PLAN W2-4, appended so every column before keeps its place in an older spreadsheet.
        "Wallet", "Counted",
    )
}
