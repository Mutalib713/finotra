package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import gh.mutalib.sika.parser.Direction
import kotlinx.coroutines.flow.Flow

// The queries on payments, the biggest table.

@Dao
interface TransactionDao {

    /**
     * ⚠ **`IGNORE`, and this is the single most important line in the data layer.**
     *
     * The obvious choice here is `REPLACE`, and `REPLACE` would be a disaster. Room
     * implements it as *delete the old row, insert the new one* — so every inbox sweep
     * would destroy the label Mutalib set, the cash-out answer he tapped, and the
     * reconciliation result, replacing them with a freshly parsed row that knows none of
     * it. Silently. On every launch.
     *
     * `IGNORE` keeps what is already there. A message the app has seen before is simply
     * not re-inserted, which is exactly what Sacred Rule 4 asks for: the sweep must be
     * safe to run infinitely.
     *
     * Returns -1 when the row was ignored, or the new rowId when it was inserted, so the
     * sweep can report how many were genuinely new.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(transaction: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(transactions: List<TransactionEntity>): List<Long>

    @Query("SELECT * FROM transactions WHERE txId = :txId LIMIT 1")
    suspend fun byTxId(txId: String): TransactionEntity?

    /** One row by its own id — what the cash-out prompt needs to re-post itself. */
    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): TransactionEntity?

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    /** Newest first, for the Home list. Two texts sent in the same second keep one fixed order (by id). */
    @Query("SELECT * FROM transactions WHERE parsedOk = 1 ORDER BY occurredAt DESC, id DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    /** Oldest first — the order the reconciliation pass has to walk. */
    @Query("SELECT * FROM transactions WHERE parsedOk = 1 ORDER BY occurredAt ASC, id ASC")
    suspend fun allChronological(): List<TransactionEntity>

    /** The review queue: messages the parser refused. Sacred Rule 7. */
    @Query("SELECT * FROM transactions WHERE parsedOk = 0 ORDER BY occurredAt DESC, id DESC")
    fun observeReviewQueue(): Flow<List<TransactionEntity>>

    /** The same queue as a one-shot read, for the sweep report. */
    @Query("SELECT * FROM transactions WHERE parsedOk = 0 ORDER BY occurredAt DESC, id DESC")
    suspend fun reviewQueue(): List<TransactionEntity>

    /**
     * The oldest transaction, which is where a semester starts until Mutalib says otherwise.
     * Watched, because a scan can bring in older texts while the app is open.
     */
    @Query("SELECT MIN(occurredAt) FROM transactions WHERE parsedOk = 1")
    fun observeOldest(): Flow<Long?>

    /**
     * Sets a label by hand. Writes [LabelSource.MANUAL] so a rule can never overwrite it —
     * a human decision outranks a guess.
     */
    @Query("UPDATE transactions SET label = :label, labelSource = :source WHERE id = :id")
    suspend fun setLabel(id: Long, label: String?, source: LabelSource)

    /**
     * Applies a learned rule, **skipping anything a human already decided.** Without that
     * `labelSource` guard, editing a rule would silently overwrite hand-set labels.
     */
    @Query(
        """
        UPDATE transactions SET label = :label, labelSource = 'AUTO_RULE'
        WHERE counterparty = :counterparty
          AND direction = :direction
          AND labelSource IN ('NONE', 'AUTO_KEYWORD', 'AUTO_RULE')
          AND shape NOT IN ('CASH_OUT', 'CASH_IN')
        """,
    )
    // ⚠ Review C6 + S6, 2026-12-06: a rule now overrides a keyword GUESS (it used to skip
    // AUTO_KEYWORD rows, so a guess outranked a rule you set yourself), and never touches a
    // cash-out, whose counterparty is the agent, not what the money bought.
    // ⚠ PLAN I1: only rows going the SAME way as the rule. A rule taught on paying someone
    // used to label money received from them too. A cash-in is skipped for the cash-out's
    // reason: its counterparty is the agent, which says nothing about where the money came from.
    suspend fun applyRule(counterparty: String, label: String, direction: Direction): Int

    /**
     * How many readable transactions going [direction] carry this name — the count the sheet's
     * "Always" box starts ticked past (`PromptRules.alwaysStartsTicked`). Cash-outs and
     * cash-ins are left out for the reason [applyRule] skips them: their name is the agent's.
     */
    @Query(
        """
        SELECT COUNT(*) FROM transactions
        WHERE counterparty = :counterparty
          AND direction = :direction
          AND parsedOk = 1
          AND shape NOT IN ('CASH_OUT', 'CASH_IN')
        """,
    )
    suspend fun countWithName(counterparty: String, direction: Direction): Int

    /**
     * Fills in a guessed label, and **only** where nothing has claimed the row yet.
     *
     * ⚠ The `label IS NULL` clause is the whole safety property. Without it a keyword guess
     * could overwrite a hand-set label or a prompt answer, which is precisely the failure
     * `labelSource` exists to prevent.
     */
    @Query("UPDATE transactions SET label = :label, labelSource = :source WHERE id = :id AND label IS NULL")
    suspend fun setLabelIfUnset(id: Long, label: String, source: LabelSource): Int


    /** Drops one row by its own id: a review-queue placeholder that has become a real row. */
    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /**
     * Sets or clears a row's note.
     *
     * Separate from [setLabel] on purpose: a note and a category are different facts about a
     * transaction, and writing one must never disturb the other. Passing null clears it.
     */
    @Query("UPDATE transactions SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String?)

    /**
     * Restores a label from a backup, **only onto a row he has not labelled himself**.
     *
     * ⚠ Keyed on `txId`, never on the row id — ids are local to one install and mean nothing
     * in a file. MTN's transaction id is the same number on any phone, which is why it is the
     * dedupe key in the first place (Sacred Rule 4).
     *
     * The guard is the promise that importing can only add: a two-week-old backup can never
     * silently undo two weeks of labelling. ⚠ A guess from a word ([LabelSource.AUTO_KEYWORD]) is
     * not his labelling. On a new phone setup reads the texts and guesses BEFORE he restores, and
     * those guesses used to keep his own labels out.
     */
    @Query(
        "UPDATE transactions SET label = :label, labelSource = :source WHERE txId = :txId AND " +
            "(label IS NULL OR (labelSource = 'AUTO_KEYWORD' AND :source IN ('MANUAL', 'PROMPT')))",
    )
    suspend fun restoreLabel(txId: String, label: String, source: LabelSource): Int

    /** Same promise for notes: fills a blank, never replaces words already there. */
    @Query("UPDATE transactions SET note = :note WHERE txId = :txId AND note IS NULL")
    suspend fun restoreNote(txId: String, note: String): Int

    /** And for what the missing money was. Same add-only guarantee. */
    @Query("UPDATE transactions SET gapNote = :note WHERE txId = :txId AND gapNote IS NULL")
    suspend fun restoreGapNote(txId: String, note: String): Int

    /**
     * ⚠ **`gapAmount` comes back with it, and that is the point.** The category says where the
     * money was counted; the amount is how much. Restoring the first without the second files
     * a gap under Food and contributes nothing to Food's total — a category that looks answered
     * and changes no figure, which is worse than one that is plainly still open.
     *
     * Fill-only, like every other restore here: a decision already on the phone is newer than
     * the file and wins.
     */
    @Query(
        "UPDATE transactions SET gapCategory = :category, gapAmount = :amount " +
            "WHERE txId = :txId AND gapCategory IS NULL",
    )
    suspend fun restoreGapCategory(txId: String, category: String, amount: Long?): Int

    /**
     * Records what the money before this row actually was.
     *
     * ⚠ Sets the note and **nothing else**. It deliberately does not touch `reconciled`: the
     * gap is a fact about messages MTN did not send, and remembering the purchase does not
     * make the message exist. A check that can be cleared by typing is not a check.
     */
    @Query("UPDATE transactions SET gapNote = :note WHERE id = :id")
    suspend fun setGapNote(id: Long, note: String?)

    /**
     * Stores the state and the size of the hole together.
     *
     * ⚠ **One statement, because they are one fact.** Written separately, a crash between the
     * two would leave a row flagged GAP with no amount — which reads on screen as a gap of
     * GHS 0.00, a sentence that is both wrong and impossible.
     *
     * ⚠ Clears `gapAmount` on any non-GAP state, so a row that stops being a gap after a
     * parser fix does not keep a stale figure that nothing displays but export would carry.
     */
    @Query(
        "UPDATE transactions SET reconciled = :state, " +
            "gapAmount = CASE WHEN :state = 'GAP' THEN :amount ELSE NULL END WHERE id = :id",
    )
    suspend fun setReconciled(id: Long, state: Reconciled, amount: Long?)

    /**
     * PLAN W2-8: what the balance chain says about an automatic reading (`ledger/AutoCheck`).
     * ⚠ Guarded to automatic shapes, so no slip can mark a hand-written reader's row as a guess.
     */
    @Query(
        "UPDATE transactions SET direction = :direction, directionFlipped = :flipped, readCheck = :check " +
            "WHERE id = :id AND shape IN ('AUTO_READ', 'AUTO_TEMPLATE')",
    )
    suspend fun setAutoCheck(id: Long, direction: Direction, flipped: Boolean, check: ReadCheck)

    /** How many transactions one built-in wallet has in the ledger ([wallet] is the enum's name). */
    @Query("SELECT COUNT(*) FROM transactions WHERE wallet = :wallet AND parsedOk = 1")
    suspend fun countRead(wallet: String): Int

    /** Every stored text from one unknown sender, read or queued: what a learned wording is tried on. */
    @Query("SELECT * FROM transactions WHERE wallet = 'OTHER' AND LOWER(TRIM(sender)) = :senderKey ORDER BY occurredAt ASC")
    suspend fun fromOtherSender(senderKey: String): List<TransactionEntity>

    /**
     * PLAN W2-8, re-reading history after a learned wording is added or removed: the row's
     * reading changes, its key ([TransactionEntity.txId]), date, label and note do not.
     * The balance pass that follows works out readCheck again.
     */
    @Query(
        "UPDATE transactions SET shape = :shape, direction = :direction, amount = :amount, fee = :fee, " +
            "tax = :tax, counterparty = :counterparty, reference = :reference, balanceAfter = :balanceAfter, " +
            "account = :account, directionFlipped = 0, readCheck = 'GUESSED' " +
            "WHERE id = :id AND wallet = 'OTHER'",
    )
    suspend fun setReading(
        id: Long,
        shape: gh.mutalib.sika.parser.Shape,
        direction: Direction,
        amount: Long,
        fee: Long,
        tax: Long?,
        counterparty: String,
        reference: String?,
        balanceAfter: Long?,
        account: String?,
    ): Int

    /**
     * Files remembered money under a category, or takes it back out again.
     *
     * ⚠ **`AND reconciled = 'GAP'` is a guard, not a filter.** Only a gap has money that no
     * message accounts for; letting this write to an ordinary row would put an amount into a
     * total twice — once as the transaction, once as a phantom gap.
     */
    @Query("UPDATE transactions SET gapCategory = :category WHERE id = :id AND reconciled = 'GAP'")
    suspend fun setGapCategory(id: Long, category: String?)

    /**
     * PLAN W2-4: "Count it" (true) / "Don't count it" (false) on a bank debit whose balance didn't
     * move. Stored, and reversible either way. Only an UNMOVED row is ever changed.
     */
    @Query("UPDATE transactions SET countAnyway = :count WHERE id = :id AND reconciled = 'UNMOVED'")
    suspend fun setCountAnyway(id: Long, count: Boolean): Int

    @Query("UPDATE transactions SET moveWith = :other WHERE id = :id AND moveWith IS NULL AND moveUndone = 0")
    suspend fun linkMoveHalf(id: Long, other: String): Int

    @Query("UPDATE transactions SET moveWith = NULL, moveUndone = 1 WHERE txId IN (:txIds)")
    suspend fun unlinkMove(txIds: List<String>): Int

    /**
     * PLAN W2-5: ties an out and an in together as "Moved between my wallets". Both or neither:
     * if either row is already in a pair, or was undone by him, nothing is written.
     */
    @Transaction
    suspend fun linkMove(outId: Long, inId: Long): Boolean {
        val from = byId(outId) ?: return false
        val into = byId(inId) ?: return false
        if (from.moveWith != null || into.moveWith != null || from.moveUndone || into.moveUndone) return false
        linkMoveHalf(from.id, into.txId)
        linkMoveHalf(into.id, from.txId)
        return true
    }

    /**
     * PLAN W2-5: "Not a move" on either row. Both rows are unlinked and marked undone, so the
     * matcher never ties them again. Returns how many rows changed (2, or 1 if the partner is gone).
     */
    @Transaction
    suspend fun undoMove(id: Long): Int {
        val row = byId(id) ?: return 0
        return unlinkMove(listOfNotNull(row.txId, row.moveWith))
    }

    /**
     * PLAN W2-5: a pair whose other half is gone (a parser fix re-keyed it) is no pair at all, and
     * nor is one whose other half points somewhere else (a restore can bring back only one side).
     */
    @Query(
        "UPDATE transactions SET moveWith = NULL WHERE moveWith IS NOT NULL " +
            "AND txId NOT IN (SELECT b.moveWith FROM transactions a JOIN transactions b " +
            "ON a.moveWith = b.txId AND b.moveWith = a.txId)",
    )
    suspend fun dropBrokenMoves(): Int

    /** Restore (format 12): "Count it" from the file. Fill-only: never un-counts a row. */
    @Query("UPDATE transactions SET countAnyway = 1 WHERE txId = :txId")
    suspend fun restoreCountAnyway(txId: String): Int

    /** Restore (format 12): a pair the file had, onto rows that are free. */
    @Query("UPDATE transactions SET moveWith = :other WHERE txId = :txId AND moveWith IS NULL AND moveUndone = 0")
    suspend fun restoreMove(txId: String, other: String): Int

    /** Restore (format 12): an undo from the file. An undo always wins over a match. */
    @Query("UPDATE transactions SET moveWith = NULL, moveUndone = 1 WHERE txId = :txId")
    suspend fun restoreMoveUndone(txId: String): Int

    /**
     * The rows just inserted that still carry no category — what [gh.mutalib.sika.ledger.AutoLabel]
     * looks at, so it works on new money instead of walking the whole ledger every launch.
     *
     * `parsedOk = 1` keeps the review queue out of it. A message the parser refused has an
     * empty counterparty and no amount; auto-labelling it would file a failure under Food.
     */
    @Query("SELECT * FROM transactions WHERE id IN (:ids) AND label IS NULL AND parsedOk = 1")
    suspend fun unlabelledIn(ids: List<Long>): List<TransactionEntity>

    /**
     * Applies **every** learned rule to **every** row that still has no category, in one
     * statement — the catch-up half of the 2026-09-06 fix.
     *
     * ⚠ **Naming new arrivals was not enough, and his own ledger is the proof.** Rules were
     * applied at two moments only: when a rule was created, and (after the fix) when a row
     * was inserted. Anything that landed in the gap between those — a payment arriving after
     * its rule existed, which is precisely what the bug caused — stayed unnamed forever, and
     * no later event would ever come back for it. Three of his rows were in exactly that
     * state. Running this on every sweep turns "applied at two moments" into an invariant
     * that simply holds, which also covers a restored backup and a re-read after a parser fix.
     *
     * ⚠ **`label IS NULL`, which is STRICTER than [applyRule]'s `labelSource` guard, and
     * deliberately so.** `applyRule` runs when Mutalib has just asked for a rule, so
     * rewriting an older `AUTO_RULE` label is him changing his mind. This runs unattended on
     * every launch, where the only safe act is filling a blank.
     *
     * ⚠ `counterparty <> ''` because a rule keyed on the empty string would otherwise claim
     * every row in the review queue at once.
     */
    @Query(
        """
        UPDATE transactions SET
            label = (
                SELECT r.label FROM rules r
                WHERE r.counterparty = transactions.counterparty AND r.direction = transactions.direction
            ),
            labelSource = 'AUTO_RULE'
        WHERE label IS NULL
          AND parsedOk = 1
          AND counterparty <> ''
          AND shape NOT IN ('CASH_OUT', 'CASH_IN')
          AND EXISTS (
              SELECT 1 FROM rules r
              WHERE r.counterparty = transactions.counterparty AND r.direction = transactions.direction
          )
        """,
    )
    suspend fun applyAllRules(): Int

    /**
     * How many of one day's transactions still have no category — what the end-of-day
     * nudge counts before deciding whether it has anything worth saying.
     *
     * ⚠ **`direction = 'OUT'` matters, and its absence was a real bug.** Money *arriving*
     * needs no category — the report only ever breaks down spending — so counting incoming
     * rows made the nudge announce work that does not exist, and disagree with the figure
     * Home shows for the same day. Home has always counted outgoing only.
     */
    @Query(
        "SELECT COUNT(*) FROM transactions " +
            "WHERE parsedOk = 1 AND label IS NULL AND direction = 'OUT' " +
            // PLAN W2-4/W2-5: a greyed bank debit and an own move wait for no category.
            "AND NOT (reconciled = 'UNMOVED' AND countAnyway = 0) AND moveWith IS NULL " +
            "AND occurredAt >= :fromInclusive AND occurredAt < :toExclusive",
    )
    suspend fun countUnlabelledBetween(fromInclusive: Long, toExclusive: Long): Int

}
