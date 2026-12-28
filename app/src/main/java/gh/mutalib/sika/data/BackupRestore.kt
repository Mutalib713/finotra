package gh.mutalib.sika.data

import androidx.room.withTransaction
import gh.mutalib.sika.parser.asCedis
import android.util.Log
import gh.mutalib.sika.TAG

/**
 * Puts what a backup file held into the ledger, one part at a time.
 *
 * ⚠ **It only ever adds.** Whatever is already on the phone is the newer decision and stays. Everything is
 * matched by its name, `txId` or `uid`, never by a row id: those belong to the phone that wrote the file.
 */
internal object BackupRestore {

    /**
     * ⚠ **All or nothing** (review S13). A restore is hundreds of separate saves; inside one database
     * transaction a failure undoes every one, so "Nothing was changed" is true. It is also much faster.
     */
    suspend fun apply(db: SikaDatabase, file: Backup.Parsed): BackupIo.Import = db.withTransaction { restore(db, file) }

    /**
     * ⚠ The order matters: categories before the labels that name them, labels before the splits that build
     * on them, and payments before the debts that point at them.
     */
    private suspend fun restore(db: SikaDatabase, file: Backup.Parsed): BackupIo.Import {
        val (categories, limits) = categories(db.categories(), file.categories)
        // Before anything is added: what is in both is what says which account is which.
        val accounts = RestoredLines.fit(file.transactions, file.lines, db.transactions().allChronological(), db.lines().all())
        val (added, labels, notes) = transactions(db.transactions(), accounts.rows)
        db.lines().upsertAll(accounts.lines)
        val splits = splits(db, file)
        val rules = rules(db.rules(), file.rules)
        val terms = terms(db.terms(), file.terms)
        val cash = db.cash().insertAll(file.cash.map { it.copy(id = 0) }).count { it != -1L }
        // Fill-only: a starting amount already on the phone is the newer count and wins.
        val cashStart = file.cashStart?.let { db.cash().restoreStart(it.copy(id = 1)) != -1L } ?: false
        val (goals, goalMoves) = goals(db.goals(), file)
        val (debts, refused) = debts(db.debts(), file.debts)
        // A sender already here keeps its tick, a wording its on/off. The automatic rows came back with the
        // transactions; the next balance pass works out their read-check again from the texts.
        val senders = db.senders().insertIfNew(file.senders).count { it != -1L }
        file.senders.forEach { s -> s.displayName?.let { db.senders().restoreName(s.key, it) } }
        val templates = db.templates().insertAll(file.templates.map { it.copy(id = 0) }).count { it != -1L }

        Log.i(
            TAG,
            "imported: added=$added labels=$labels notes=$notes categories=$categories rules=$rules " +
                "semesters=$terms splits=$splits limits=$limits cash=$cash cashStart=$cashStart goals=$goals " +
                "goalMoves=$goalMoves debts=$debts debtsRefused=${refused.size} accounts=${accounts.lines.size}",
        )
        return BackupIo.Import(
            added = added, labels = labels, notes = notes, categories = categories, rules = rules, terms = terms,
            splits = splits, problems = file.problems + refused, limits = limits, cash = cash, cashStart = cashStart,
            goals = goals, goalMoves = goalMoves, debts = debts, senders = senders, templates = templates,
            accounts = accounts.lines.size,
        )
    }

    /** How many categories were new, and how many monthly limits came back. */
    private suspend fun categories(dao: CategoryDao, file: List<CategoryEntity>): Pair<Int, Int> {
        // ⚠ Matched without case (review C9): "food" used to arrive beside "Food" and split every total.
        // By list as well (PLAN I1): a money-in "Other" is not the spending "Other".
        val here = dao.all().associateBy { it.forMoneyIn to it.name.lowercase() }
        var added = 0
        var limits = 0
        file.forEach { c ->
            val existing = here[c.forMoneyIn to c.name.lowercase()]
            if (existing == null) {
                dao.insert(c.copy(id = 0))
                added++
                if ((c.monthlyLimit ?: 0L) > 0L) limits++
                return@forEach
            }
            // A category put away before the export stays put away after the restore.
            if (c.isHidden) dao.setHidden(existing.id, true)
            c.monthlyLimit?.takeIf { it > 0L && !c.forMoneyIn }?.let { limits += dao.restoreLimit(c.name, it) }
        }
        return added to limits
    }

    /** How many payments were new, and how many labels and notes came back. */
    private suspend fun transactions(dao: TransactionDao, file: List<TransactionEntity>): Triple<Int, Int, Int> {
        // IGNORE on conflict is what makes this a merge: a payment already on the phone keeps its row,
        // label and all. REPLACE here would be catastrophic. `insertAll` gives -1 for each it ignored.
        val ids = dao.insertAll(file.map { it.copy(id = 0) })
        val added = file.filterIndexed { i, _ -> ids.getOrElse(i) { -1L } != -1L }

        // ⚠ A label that arrived INSIDE a new row counts too. It once didn't, so a restore onto an empty
        // phone never mentioned labels, the one thing the person was anxious about.
        var labels = added.count { !it.label.isNullOrBlank() }
        var notes = added.count { !it.note.isNullOrBlank() } + added.count { !it.gapNote.isNullOrBlank() }

        file.forEach { t ->
            t.label?.takeIf { it.isNotBlank() }?.let { labels += dao.restoreLabel(t.txId, it, t.labelSource) }
            t.note?.takeIf { it.isNotBlank() }?.let { notes += dao.restoreNote(t.txId, it) }
            t.gapNote?.takeIf { it.isNotBlank() }?.let { notes += dao.restoreGapNote(t.txId, it) }
            t.gapCategory?.takeIf { it.isNotBlank() }?.let { dao.restoreGapCategory(t.txId, it, t.gapAmount) }
            // PLAN W2-4/W2-5: "Count it" is only ever added; an undone move always wins.
            if (t.countAnyway) dao.restoreCountAnyway(t.txId)
            if (t.moveUndone) dao.restoreMoveUndone(t.txId) else t.moveWith?.let { dao.restoreMove(t.txId, it) }
        }
        // A pair whose other half is neither in the file nor on the phone is no pair.
        dao.dropBrokenMoves()
        return Triple(added.size, labels, notes)
    }

    /**
     * PLAN S1. ⚠ Only onto a payment whose category on the phone is the one the file split from. One
     * labelled again since the export is a newer decision, and the file's other items under it would mix
     * two different answers into one split.
     */
    private suspend fun splits(db: SikaDatabase, file: Backup.Parsed): Int {
        val labelInFile = file.transactions.associate { it.txId to it.label }
        return file.items.groupBy { it.txId }.count { (txId, items) ->
            val row = db.transactions().byTxId(txId)
            if (row?.label == null || row.label != labelInFile[txId]) return@count false
            db.items().restoreItems(
                row.id,
                items.sortedBy { it.position }.map {
                    ItemEntity(transactionId = row.id, position = it.position, name = it.name, label = it.label, amount = it.amount)
                },
            )
        }
    }

    private suspend fun rules(dao: RuleDao, file: List<RuleEntity>): Int = file.count { r ->
        val isNew = dao.forCounterparty(r.counterparty, r.direction) == null
        if (isNew) dao.put(r)
        isNew
    }

    /** ⚠ Matched on name: a semester is identified by what he called it. */
    private suspend fun terms(dao: TermDao, file: List<TermEntity>): Int {
        val here = dao.all().map { it.name }.toSet()
        val new = file.filter { it.name !in here }
        new.forEach { dao.insert(it.copy(id = 0)) }
        return new.size
    }

    /** PLAN G1: how many goals and how many amounts in them were new. */
    private suspend fun goals(dao: GoalDao, file: Backup.Parsed): Pair<Int, Int> {
        val goals = file.goals.count { dao.insertGoal(it.copy(id = 0)) != -1L }
        val idHere = file.goals.mapNotNull { g -> dao.goalByUid(g.uid)?.let { g.uid to it.id } }.toMap()
        val moves = file.goalMoves.mapNotNull { m ->
            val goalId = idHere[m.goalUid] ?: return@mapNotNull null
            GoalMoveEntity(
                uid = m.uid, goalId = goalId, occurredAt = m.occurredAt, direction = m.direction,
                amount = m.amount, note = m.note, createdAt = m.createdAt,
            )
        }
        return goals to dao.insertMoves(moves).count { it != -1L }
    }

    /**
     * PLAN D1: how many lines were new, and a sentence for each that was refused.
     *
     * ⚠ Each is checked as a save is (`DebtDao.restore`): its payment must be here and fit it, and nobody
     * may end up paid back past what they owe. Debts before repayments, so a repayment finds what it pays.
     */
    private suspend fun debts(dao: DebtDao, file: List<DebtEntity>): Pair<Int, List<String>> {
        val isRepayment = { d: DebtEntity -> d.kind == DebtKind.REPAID_TO_ME || d.kind == DebtKind.REPAID_BY_ME }
        var added = 0
        val refused = mutableListOf<String>()
        file.sortedWith(compareBy({ isRepayment(it) }, { it.occurredAt })).forEach { d ->
            when {
                dao.byUid(d.uid) != null -> Unit
                dao.restore(d.copy(id = 0)) -> added++
                // One line each, so "N rows left out" counts what was really left out.
                else -> refused += "A debt line for ${d.person} (${d.amount.asCedis()}) didn't fit " +
                    "this phone's payments or what they owe, so it was left out."
            }
        }
        return added to refused
    }
}
