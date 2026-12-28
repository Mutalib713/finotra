package gh.mutalib.sika.ledger

import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Everything a PDF report says, as plain text and numbers (PLAN K2, 2026-12-06).
 *
 * ⚠ **Split from the drawing on purpose.** Android's `PdfDocument` cannot run in a JVM unit
 * test, so the decisions that can be wrong — which totals, which signs, what order, what a
 * missing tax says, how rows split into pages — live here, where they are tested. The drawer
 * (`ui/report/ReportPdf.kt`) only places these strings on paper.
 *
 * The same honesty rules as the screen and the CSV:
 *  - a tax MTN did not state is never shown as zero;
 *  - money filed from a balance gap is marked as remembered, not measured;
 *  - money that left with no message and no explanation is named, because a report that
 *    leaves it unsaid claims every cedi.
 */
data class ReportPdfContent(
    /** "Transaction report" (PLAN W2-6, his rename). */
    val title: String,
    /** PLAN W2-6: the period and the accounts it covers — "December 2026 · All accounts". */
    val subtitle: String = "",
    /** "1 Nov – 30 Nov 2026", or up to today while the period is still running. */
    val covers: String,
    val made: String,
    val totals: List<Pair<String, String>>,
    /** Sentences that qualify the totals. Empty when there is nothing to qualify. */
    val notes: List<String>,
    val bars: List<Bar>,
    val categories: List<Category>,
    /** PLAN I1: "Where it came from". Empty unless money-in labels are switched on. */
    val sources: List<Category> = emptyList(),
    val payees: List<Payee>,
    val rows: List<Row>,
    /**
     * PLAN C1: each source of money on its own, then both together. Empty while no cash has ever
     * been typed, and then the PDF is exactly what it was before C1.
     */
    val pockets: List<PocketLine> = emptyList(),
) {
    data class PocketLine(
        val name: String,
        val moneyIn: String,
        val moneyOut: String,
        /** "Balance at the end" / "Cash left" and its figure, or null when not known. */
        val left: Pair<String, String>?,
        /** "Read from MTN's messages" or "Typed by hand". */
        val how: String,
    )
    data class Bar(val label: String, val out: Long, val moneyIn: Long, val soFar: Boolean)
    data class Category(val name: String, val amount: String, val share: Float, val remembered: Boolean)
    data class Payee(val name: String, val payments: Int, val amount: String)
    data class Row(
        val date: String,
        val time: String,
        val who: String,
        val category: String,
        /** Signed: "−GHS 50.50" for money out (fee and tax included), "+GHS 20.00" for in. */
        val amount: String,
        val out: Boolean,
        val balance: String,
        /** PLAN C1: a physical-cash entry he typed, never an MTN message. */
        val typed: Boolean = false,
    )

    companion object {
        private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy")
        private val SHORT_DAY = DateTimeFormatter.ofPattern("d MMM")
        private val TIME = DateTimeFormatter.ofPattern("HH:mm")

        /** Top people and shops on the summary page; the full list is the transactions. */
        const val PAYEES_SHOWN = 8

        fun from(
            s: PeriodSummary,
            zone: ZoneId,
            today: LocalDate,
            /** PLAN I1: the Settings switch. Off, money in carries no label in the PDF. */
            labelMoneyIn: Boolean = false,
            /** PLAN W2-6: which accounts the summary was built from. */
            account: String = ReportCsv.ALL_ACCOUNTS,
        ): ReportPdfContent {
            val last = minOf(s.period.endExclusive.minusDays(1), today)
                .let { if (it.isBefore(s.period.start)) s.period.start else it }

            val totals = buildList {
                add("Money out" to s.moneyOut.asCedis())
                add("Money in" to s.moneyIn.asCedis())
                add("In minus out" to signed(s.net))
                // PLAN D1: outside money out and money in, each on its own line.
                if (s.debts.lent > 0) add("Lent" to s.debts.lent.asCedis())
                if (s.debts.repaidByMe > 0) add("You paid back" to s.debts.repaidByMe.asCedis())
                if (s.debts.repaidToMe > 0) add("Paid back to you" to s.debts.repaidToMe.asCedis())
                if (s.debts.borrowed > 0) add("Borrowed" to s.debts.borrowed.asCedis())
                // PLAN W2-5 / W2-4: outside both totals, each on its own line.
                if (s.hasMoves) add(MOVED_LABEL to s.moved.asCedis())
                if (s.notCountedRows > 0) add("Not counted" to s.notCounted.asCedis())
                add("Fees paid" to s.feesPaid.asCedis())
                add("Tax paid" to s.taxPaid.asCedis())
                // PLAN W2-6: the chosen account's balance (every account's on All), not MTN's alone.
                val left = s.left
                if (left != null) {
                    left.total?.let { add("Balance at the end" to it.asCedis()) }
                } else {
                    s.closingBalance?.let { add("Balance at the end" to it.asCedis()) }
                }
                add("Transactions" to s.rows.size.toString())
                if (s.hasCash) add("Cash entries typed" to s.cashRows.size.toString())
            }

            val notes = buildList {
                // PLAN W2-6: never pass a part for the whole.
                s.left?.missing?.takeIf { it.isNotEmpty() }?.let { missing ->
                    add(
                        "No balance in the texts for " +
                            missing.joinToString(", ") { Accounts.label(it.choice) } +
                            ", so the balance at the end leaves it out.",
                    )
                }
                if (s.taxUnstated > 0) {
                    add(
                        "MTN did not state the tax on ${count(s.taxUnstated, "payment")}, so the " +
                            "tax figure covers only the payments where it did.",
                    )
                }
                if (s.fromBalance > 0) {
                    add(
                        "Money out includes ${s.fromBalance.asCedis()} you explained from a " +
                            "balance gap: remembered, not read from a message.",
                    )
                }
                if (s.unexplainedGapOut > 0) {
                    add(
                        "${s.unexplainedGapOut.asCedis()} left with ${noMessage(s.unexplainedFrom)} " +
                            "and is not explained yet, so it is not in money out.",
                    )
                }
                cashNotes(s).forEach(::add)
                debtNotes(s).forEach(::add)
                walletNotes(s).forEach(::add)
            }
            // PLAN W2-4: with more than one wallet in the list, each row says whose it is.
            val manyWallets = s.rows.map { Accounts.short(it) }.distinct().size > 1

            // PLAN C1: typed cash joins the transaction list, marked, in time order with MTN's.
            val cashRows = s.cashRows.map { c ->
                val at = Instant.ofEpochMilli(c.occurredAt).atZone(zone)
                val out = c.direction == Direction.OUT
                at to Row(
                    date = SHORT_DAY.format(at),
                    time = TIME.format(at),
                    who = "Cash (typed)" + (c.note?.trim()?.takeIf { it.isNotEmpty() }?.let { ": $it" } ?: ""),
                    category = when {
                        out -> c.label ?: "No category"
                        labelMoneyIn -> c.label ?: "No label yet"
                        else -> ""
                    },
                    amount = if (out) "−" + c.amount.asCedis() else "+" + c.amount.asCedis(),
                    out = out,
                    balance = "typed",
                    typed = true,
                )
            }

            return ReportPdfContent(
                title = ReportCsv.TITLE,
                subtitle = "${s.period.label} · $account",
                // Over New Year the first day needs its year too, or it reads as a day of this one.
                covers = (if (s.period.start.year == last.year) SHORT_DAY else DAY).format(s.period.start) +
                    " – ${DAY.format(last)}",
                made = "Made by Finotra on ${DAY.format(today)}. Every figure comes from " +
                    (s.rows.map { Accounts.sentBy(it) }.distinct().singleOrNull()?.let { "$it's own" } ?: "the wallets' own") +
                    " messages on this phone" +
                    if (s.hasCash) ", except physical cash, which was typed by hand." else ".",
                // PLAN C1, W2-4: "By source", whenever there is more than one.
                pockets = if (!s.hasSources) emptyList() else s.pockets.map { p ->
                    PocketLine(
                        name = p.pocket.title,
                        moneyIn = p.moneyIn.asCedis(),
                        moneyOut = p.moneyOut.asCedis(),
                        left = p.left?.let { (if (p.pocket.typed) "Cash left" else "Balance at the end") to it.asCedis() },
                        how = p.pocket.how,
                    )
                } + PocketLine(
                    if (s.pockets.size > 2) "All together" else "Both together",
                    s.moneyIn.asCedis(), s.moneyOut.asCedis(), null, "",
                ) +
                    // PLAN D1: MoMo money that moved for debts, outside both totals.
                    listOfNotNull(
                        PocketLine(
                            "Lent and borrowed", s.debts.moneyIn.asCedis(), s.debts.moneyOut.asCedis(),
                            null, "Not spending, not money in",
                        ).takeIf { !s.debts.isEmpty },
                    ),
                totals = totals,
                notes = notes,
                bars = s.buckets.map { Bar(it.tiny, it.amount, it.moneyIn, it.inProgress) },
                categories = s.slices.map {
                    Category(it.label, it.amount.asCedis(), it.share, it.hasRemembered)
                },
                sources = if (!labelMoneyIn || s.moneyIn == 0L) emptyList() else s.sources.map {
                    Category(it.label, it.amount.asCedis(), it.share, remembered = false)
                },
                payees = s.payees.take(PAYEES_SHOWN).map {
                    Payee(it.name.trim(), it.payments, it.moneyOut.asCedis())
                },
                // Oldest first: a statement reads forwards in time, like MTN's own and the CSV.
                rows = (s.rows.map { row ->
                    val at = Instant.ofEpochMilli(row.occurredAt).atZone(zone)
                    val out = row.direction == Direction.OUT
                    at to Row(
                        date = SHORT_DAY.format(at),
                        time = TIME.format(at),
                        who = listOfNotNull(Accounts.short(row).takeIf { manyWallets }, RowFacts.who(row))
                            .distinct().joinToString(" · "),
                        category = when {
                            // PLAN W2-4 / W2-5: listed, but in neither total.
                            row.notCounted -> "Not counted: balance didn't change"
                            row.isOwnMove -> MOVED_LABEL
                            // PLAN S1: "Food + Transport" for a split payment. Its money is
                            // already in each category's total on page 1, item by item.
                            out -> listOfNotNull(
                                s.items[row.id]?.let { Split.summaryLabel(row, it) }
                                    ?: row.label ?: "No category",
                                // PLAN D1: "Food · Lent to Ama + Kofi".
                                Debts.rowText(s.debtLines[row.txId].orEmpty()),
                            ).joinToString(" · ")
                            else -> listOfNotNull(
                                (row.label ?: "No label yet").takeIf { labelMoneyIn },
                                Debts.rowText(s.debtLines[row.txId].orEmpty()),
                            ).joinToString(" · ")
                        },
                        amount = if (out) "−" + row.outflow().asCedis() else "+" + row.amount.asCedis(),
                        out = out,
                        balance = row.balanceAfter?.asCedis() ?: "—",
                    )
                } + cashRows).sortedBy { it.first }.map { it.second },
            )
        }

        /**
         * PLAN C1: the sentences that qualify the totals once cash is in them. Shared by the PDF
         * and the report screen, so the two cannot word the same fact differently.
         */
        fun cashNotes(s: PeriodSummary): List<String> = buildList {
            if (!s.hasCash) return@buildList
            if (s.cashOut > 0) {
                add(
                    "Money out includes ${s.cashOut.asCedis()} of physical cash you typed: " +
                        "no message stands behind it.",
                )
            }
            // ⚠ His call (2026-12-07): cash is NOT tied to MoMo cash-outs. The honest
            // consequence is said out loud rather than hidden: money taken out at an agent and
            // then typed as cash received is counted in both pockets.
            if (s.momoCashOut > 0 && s.cashIn > 0) {
                add(
                    "You cashed out ${s.momoCashOut.asCedis()} and typed " +
                        "${s.cashIn.asCedis()} of cash received. Finotra doesn't link the two. If " +
                        "that cash came from those cash-outs, the total counts it as spent twice: " +
                        "once when it left your account, and again when you spent the cash.",
                )
            }
        }

        /**
         * PLAN W2-4 / W2-5: the sentences that say what the totals leave out between wallets.
         * Shared by the PDF and the report screen, like [cashNotes].
         */
        fun walletNotes(s: PeriodSummary): List<String> = buildList {
            if (s.hasMoves) {
                add(
                    "${s.moved.asCedis()} moved between your own wallets. It is not in money out " +
                        "or money in; only the fees on those moves count as spending.",
                )
            }
            if (s.notCountedRows > 0) {
                add(
                    "${count(s.notCountedRows, "bank debit")} (${s.notCounted.asCedis()}) " +
                        (if (s.notCountedRows == 1) "is" else "are") + " listed but not counted: the bank said debited, but your balance didn't change. " +
                        "Tap one in the app to count it.",
                )
            }
        }

        /**
         * PLAN D1: the sentences that say what the totals leave out for debts. Shared by the PDF
         * and the report screen, like [cashNotes].
         */
        fun debtNotes(s: PeriodSummary): List<String> = buildList {
            if (s.debts.moneyOut > 0) {
                add(
                    "Money out leaves out ${s.debts.moneyOut.asCedis()} you lent or paid back " +
                        "on a debt: that money isn't spent. The fees on those payments are still in.",
                )
            }
            if (s.debts.moneyIn > 0) {
                add(
                    "Money in leaves out ${s.debts.moneyIn.asCedis()} paid back to you or " +
                        "borrowed: that money isn't income.",
                )
            }
        }

        /**
         * Which transactions go on which page: [first] rows fit on the first table page and
         * [perPage] on each after. Always at least one page, even with nothing to list.
         */
        fun paginate(rowCount: Int, first: Int, perPage: Int): List<IntRange> {
            if (rowCount <= first) return listOf(0 until rowCount)
            val pages = mutableListOf(0 until first)
            var start = first
            while (start < rowCount) {
                val end = minOf(start + perPage, rowCount)
                pages += start until end
                start = end
            }
            return pages
        }

        private fun signed(p: Long): String = if (p < 0) "−" + (-p).asCedis() else "+" + p.asCedis()

        private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
    }
}
