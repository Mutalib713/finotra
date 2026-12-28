package gh.mutalib.sika.data

import gh.mutalib.sika.parser.Direction
import java.time.LocalDate

/**
 * The whole ledger as one text file, and the way back in.
 *
 * ⚠ **This exists because of risk #3 in PROFILE.md: the labels are the only irreplaceable
 * data in the app.** Every transaction can be rebuilt by re-reading the SMS inbox. Nothing
 * can rebuild the fact that `AKOSUA MENSAH` meant Food — that was months of small
 * decisions, and a reinstall would take all of them.
 *
 * Export alone is not enough, and calling it a backup would be a lie: a file you can look at
 * after a wipe is a souvenir, not a recovery. Import is the half that matters.
 *
 * ### What is in the file
 *
 * Three sections, marked by a line like `[transactions]`, so one file carries everything that
 * cannot be regenerated:
 *   * **transactions** — every row, including the raw SMS body, the label and the note;
 *   * **categories** — including the ones put away, any custom ones added, and each one's
 *     monthly limit (PLAN B1);
 *   * **rules** — the learn-once table, which is the thing that keeps labelling shrinking.
 *
 * A spreadsheet opens it and shows something sensible. That is a side benefit, not the design.
 *
 * ### What import will never do
 *
 * ⚠ **It never overwrites a label or a note that already exists**, and never replaces a row.
 * Import can only add information. On an empty database that restores everything, which is the
 * case that matters; on a live one it merges, and cannot undo work done since the export.
 * The alternative — letting an old file win — means restoring a two-week-old backup silently
 * reverts two weeks of labelling, with no warning and no way back.
 *
 * ⚠ **It never invents money.** A row whose direction, shape or amount cannot be read is
 * counted as a problem and skipped, not guessed at. Same rule as the parser: Sacred Rule 7.
 */
object Backup {

    /**
     * The format of the file. A file from an older format always restores: what it has no column or
     * section for is what every phone had before that existed. A newer one is refused, never half-read.
     *
     * | Format | Added |
     * |---|---|
     * | 2 | `gapNote`. Version 1 silently dropped it, found by really running export, wipe, import |
     * | 3 | `gapAmount`, `gapCategory` and `[semesters]`, which had also never reached the file |
     * | 4 | The spreadsheet guard: text that would read as a formula gets a leading `'`, and the reader removes exactly one. Older files never had it, so there a real leading `'` is left alone |
     * | 5 | Which list a category is in, and which way a rule's money goes |
     * | 6 | `[items]`, for split payments |
     * | 7 | `monthlyLimit`. Alerts already sent are NOT in the file: they describe one phone |
     * | 8 | `[cash]` and `[cash-start]` |
     * | 9 | `[goals]` and `[goal-moves]` |
     * | 10 | `[debts]` |
     * | 11 | `wallet`, `sender`, `account`. Absent means MTN, which every older row was |
     * | 12 | `countAnyway`, `moveWith`, `moveUndone` |
     * | 13 | `readCheck`, `directionFlipped`, `[senders]` and `[templates]` |
     * | 14 | `line`, `lineBy` and `[lines]`: several accounts from one sender. Not `simId`, which another phone numbers differently |
     *
     * ⚠ Three times a new field was added to the app and forgotten here. The tests now compare every
     * section's columns with its entity's fields, so the next one fails the build instead.
     */
    const val VERSION = 14

    const val MIME = "text/csv"

    /**
     * The first line of every backup.
     *
     * ⚠ Still the app's old name, for good. Every backup made before it became Finotra (2026-12-27)
     * starts with these words, and changing them would lock people out of their own files.
     */
    internal const val MARK = "SIKA BACKUP"

    /** A filename with the date in it, because a folder of `finotra.csv` files helps nobody. */
    fun fileName(today: LocalDate): String = "finotra-$today.csv"

    fun write(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        rules: List<RuleEntity>,
        terms: List<TermEntity> = emptyList(),
        /** PLAN S1: the extra items of split payments. Ones whose payment is not in [transactions] are left out. */
        items: List<ItemEntity> = emptyList(),
        /** PLAN C1: every typed cash entry. */
        cash: List<CashEntryEntity> = emptyList(),
        /** PLAN C1: the starting cash, if one was set. */
        cashStart: CashStartEntity? = null,
        /** PLAN G1: every savings goal, archived ones too. */
        goals: List<GoalEntity> = emptyList(),
        /** PLAN G1: every amount put into or taken out of a goal. Ones whose goal is not in [goals] are left out. */
        goalMoves: List<GoalMoveEntity> = emptyList(),
        /** PLAN D1: every line of who owes whom, MoMo-linked and typed. */
        debts: List<DebtEntity> = emptyList(),
        /** PLAN W2-7: the senders found and what he chose. */
        senders: List<SenderEntity> = emptyList(),
        /** PLAN W2-8: learned wordings. */
        templates: List<TemplateEntity> = emptyList(),
        /** PLAN A2-6: the accounts of a sender that has several, and his names for them. */
        lines: List<LineEntity> = emptyList(),
    ): String {
        val txIdOf = transactions.associate { it.id to it.txId }
        val goalUidOf = goals.associate { it.id to it.uid }
        // Each section's rows, sorted so that the same ledger always writes the same file.
        val rows = mapOf(
            Section.TRANSACTIONS to transactions.map { it.toRow() },
            Section.CATEGORIES to categories.map { it.toRow() },
            Section.RULES to rules.map { it.toRow() },
            Section.SEMESTERS to terms.map { it.toRow() },
            Section.ITEMS to items.sortedWith(compareBy({ it.transactionId }, { it.position }))
                .mapNotNull { item -> txIdOf[item.transactionId]?.let(item::toRow) },
            Section.CASH to cash.sortedWith(compareBy({ it.occurredAt }, { it.id })).map { it.toRow() },
            Section.CASH_START to listOfNotNull(cashStart?.toRow()),
            Section.GOALS to goals.sortedWith(compareBy({ it.createdAt }, { it.id })).map { it.toRow() },
            Section.GOAL_MOVES to goalMoves.sortedWith(compareBy({ it.occurredAt }, { it.id }))
                .mapNotNull { move -> goalUidOf[move.goalId]?.let(move::toRow) },
            // Lent and borrowed before repayments on the same moment, so a reader taking them in order
            // never meets a repayment before the debt it pays.
            Section.DEBTS to debts.sortedWith(compareBy({ it.occurredAt }, { it.kind.ordinal }, { it.id })).map { it.toRow() },
            Section.SENDERS to senders.sortedBy { it.key }.map { it.toRow() },
            Section.TEMPLATES to templates.sortedWith(compareBy({ it.createdAt }, { it.id })).map { it.toRow() },
            Section.LINES to lines.sortedWith(compareBy({ it.chain }, { it.line })).map { it.toRow() },
        )
        return buildString {
            appendLine(guarded(listOf(MARK, VERSION.toString())))
            // ⚠ In the order the sections were added, so an older reader stops at the first it doesn't know.
            Section.entries.forEach { section ->
                appendLine(section.marker)
                appendLine(guarded(section.header))
                rows.getValue(section).forEach { appendLine(guarded(it)) }
            }
        }
    }

    /** Every written line goes through the formula guard. See [Csv.guardFormula]. */
    private fun guarded(values: List<String?>): String = Csv.row(values.map(Csv::guardFormula))

    /** What a file turned out to contain, plus everything that could not be read. */
    data class Parsed(
        val transactions: List<TransactionEntity> = emptyList(),
        val categories: List<CategoryEntity> = emptyList(),
        val rules: List<RuleEntity> = emptyList(),
        val terms: List<TermEntity> = emptyList(),
        /** PLAN S1: extra items of split payments. Empty for a file older than format 6. */
        val items: List<BackupItem> = emptyList(),
        /** PLAN C1: typed cash entries. Empty for a file older than format 8. */
        val cash: List<CashEntryEntity> = emptyList(),
        /** PLAN C1: the starting cash. Null for an older file, or when none was set. */
        val cashStart: CashStartEntity? = null,
        /** PLAN G1: savings goals. Empty for a file older than format 9. */
        val goals: List<GoalEntity> = emptyList(),
        /** PLAN G1: goal movements, tied to their goal's uid. Empty for a file older than format 9. */
        val goalMoves: List<BackupGoalMove> = emptyList(),
        /** PLAN D1: who owes whom. Empty for a file older than format 10. */
        val debts: List<DebtEntity> = emptyList(),
        /** PLAN W2-7: senders found and his choices. Empty for a file older than format 13. */
        val senders: List<SenderEntity> = emptyList(),
        /** PLAN W2-8: learned wordings. Empty for a file older than format 13. */
        val templates: List<TemplateEntity> = emptyList(),
        /** PLAN A2-6: several accounts from one sender. Empty for a file older than format 14. */
        val lines: List<LineEntity> = emptyList(),
        /** One line per unreadable row, in plain words. Shown, never swallowed. */
        val problems: List<String> = emptyList(),
        /** Set when the file is not a Sika backup at all. */
        val fatal: String? = null,
    )

    /** One extra item as the file carries it: tied to MTN's txId, not to a row on any phone. */
    data class BackupItem(val txId: String, val position: Int, val name: String?, val label: String, val amount: Long)

    /** One goal movement as the file carries it: tied to its goal's uid, not to a row on any phone. */
    data class BackupGoalMove(
        val uid: String,
        val goalUid: String,
        val occurredAt: Long,
        val direction: Direction,
        val amount: Long,
        val note: String?,
        val createdAt: Long,
    )

    fun read(text: String): Parsed = BackupReader.read(text)
}
