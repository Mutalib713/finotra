package gh.mutalib.sika.data

import gh.mutalib.sika.parser.Direction

/** Turns the text of a backup file into what it holds, with a sentence for everything it couldn't read. */
internal object BackupReader {

    /** One line of the file, and which one, so a problem can say where it is. */
    private class Line(val number: Int, val values: List<String?>)

    fun read(text: String): Backup.Parsed {
        val scan = Csv.parseChecked(text)
        val rows = scan.rows
        val version = rows.firstOrNull()?.getOrNull(1)?.toIntOrNull()
        val fatal = when {
            rows.isEmpty() -> "That file is empty."
            // ⚠ Not a skipped row: everything after an unclosed quote was swallowed into one field, so
            // "damaged" is honest and a count would understate the loss.
            scan.unterminatedQuote -> "That file is damaged: a quoted value is never closed, so everything " +
                "after it could not be read. Nothing was imported."
            rows.first().firstOrNull() != Backup.MARK -> "That is not a Finotra backup file."
            version == null || version > Backup.VERSION -> "That file was written by a newer version of Finotra (format $version)."
            else -> null
        }
        if (fatal != null || version == null) return Backup.Parsed(fatal = fatal)
        return contents(bySection(rows, version), version)
    }

    private fun bySection(rows: List<List<String?>>, version: Int): Map<Section, List<Line>> {
        val found = mutableMapOf<Section, MutableList<Line>>()
        var section: Section? = null
        rows.forEachIndexed { index, raw ->
            // Format 4+ wrote a `'` in front of anything a spreadsheet would run as a formula. Older
            // files never did, so stripping there would eat a real leading `'`.
            val row = if (version >= 4) raw.map(Csv::unguardFormula) else raw
            val head = row.firstOrNull() ?: return@forEachIndexed
            val opened = Section.entries.firstOrNull { it.marker == head }
            val now = section
            when {
                opened != null -> section = opened
                now == null || head == now.header.first() -> Unit // before any section, or its column names
                else -> found.getOrPut(now) { mutableListOf() } += Line(index + 1, row)
            }
        }
        return found
    }

    private fun contents(lines: Map<Section, List<Line>>, version: Int): Backup.Parsed {
        val problems = mutableListOf<Pair<Int, String>>()
        fun <T : Any> all(section: Section, read: (List<String?>) -> T?): List<T> =
            lines[section].orEmpty().mapNotNull { line ->
                val value = read(line.values)
                if (value == null) problems += line.number to "Line ${line.number}: ${section.unreadable}"
                value
            }

        val goals = all(Section.GOALS, ::goalOf)
        val moves = all(Section.GOAL_MOVES, ::goalMoveOf)
        val goalUids = goals.map { it.uid }.toSet()
        val transactions = all(Section.TRANSACTIONS, ::transactionOf)
        return Backup.Parsed(
            transactions = if (version >= 5) transactions else transactions.map(::withoutSpendingLabelOnMoneyIn),
            categories = all(Section.CATEGORIES, ::categoryOf),
            rules = all(Section.RULES, ::ruleOf),
            terms = all(Section.SEMESTERS, ::termOf),
            items = all(Section.ITEMS, ::itemOf),
            cash = all(Section.CASH, ::cashEntryOf),
            cashStart = cashStart(lines[Section.CASH_START].orEmpty(), problems),
            goals = goals,
            goalMoves = moves.filter { it.goalUid in goalUids },
            debts = all(Section.DEBTS, ::debtOf),
            senders = all(Section.SENDERS, ::senderOf),
            templates = all(Section.TEMPLATES, ::templateOf),
            lines = all(Section.LINES, ::lineOf),
            problems = problems.sortedBy { it.first }.map { it.second } + orphans(moves.count { it.goalUid !in goalUids }),
        )
    }

    /** ⚠ One at most, as Sika writes it. A second is damage, and is said, never allowed to replace the first. */
    private fun cashStart(lines: List<Line>, problems: MutableList<Pair<Int, String>>): CashStartEntity? {
        var start: CashStartEntity? = null
        lines.forEach { line ->
            val read = cashStartOf(line.values)
            when {
                start != null -> problems += line.number to "Line ${line.number}: a second starting cash, so it was left out."
                read == null -> problems += line.number to "Line ${line.number}: ${Section.CASH_START.unreadable}"
                else -> start = read
            }
        }
        return start
    }

    /**
     * ⚠ PLAN I1: a file from before format 5 still carries the spending categories that rules and guesses
     * stamped on money IN. The upgrade cleared them on the phone; restoring must not put them back.
     */
    private fun withoutSpendingLabelOnMoneyIn(t: TransactionEntity): TransactionEntity {
        val guessed = t.labelSource == LabelSource.AUTO_RULE || t.labelSource == LabelSource.AUTO_KEYWORD
        return if (t.direction == Direction.IN && guessed) t.copy(label = null, labelSource = LabelSource.NONE) else t
    }

    /** ⚠ A movement whose goal is not in the file has nowhere to go. Said, never put into some other goal. */
    private fun orphans(count: Int): List<String> = when (count) {
        0 -> emptyList()
        1 -> listOf("1 amount was for a goal that isn't in the file, so it was left out.")
        else -> listOf("$count amounts were for a goal that isn't in the file, so they were left out.")
    }
}
