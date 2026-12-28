package gh.mutalib.sika.accounts

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.ledger.AutoLabel
import gh.mutalib.sika.ledger.OwnMovePass
import gh.mutalib.sika.ledger.ReconcilePass
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.Correction
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.ParsedTransaction
import gh.mutalib.sika.parser.TemplateLearner
import gh.mutalib.sika.parser.TemplateSpec
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.ReadGate
import gh.mutalib.sika.sms.SmsIngest
import gh.mutalib.sika.sms.SmsReader
import gh.mutalib.sika.widget.SikaWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * **"Fix this reading" — the engine (PLAN W2-8).** Its screens are in `ui/accounts`.
 *
 * In plain words: when he corrects one automatic reading, Sika learns that sender's wording from
 * it ([TemplateLearner]), then — before using it — tries it on every text it already holds from
 * that sender and tells him how many it now reads and how many it would change ([preview]). Only
 * when he says yes is it saved, and that sender's history re-read ([reprocess]). Switching a
 * wording off or deleting it re-reads the history the same way, back to the automatic reader.
 *
 * ⚠ **One sender only.** A wording learned from `SampleBank` is never tried on any other sender's
 * text, and never on MTN, Telecel, GCB or CalBank, whose hand-written readers always win.
 * ⚠ **Re-reading never makes a second row and never loses one** (Sacred Rules 4 and 7): a row's
 * key comes from its text, so it keeps its key, label and note; a row the new wording can't read
 * keeps the reading it had; a queued text it can now read becomes a row and leaves the queue.
 */
object Corrections {

    /** What a wording would do to a sender's history: shown before he saves it. */
    data class Preview(
        /** Stored texts from this sender the wording reads. */
        val reads: Int,
        /** Of those, rows whose reading would change (amount, direction, balance, fee, tax or name). */
        val changes: Int,
        /** Of those, texts in the review queue that would become rows. */
        val newlyRead: Int,
        /** Every stored text from this sender, read or queued. */
        val outOf: Int,
    )

    /** One reading, as far as "Fix this reading" shows it. */
    data class Side(val direction: Direction, val amount: Long, val fee: Long, val balance: Long?, val who: String)

    /** A stored text the wording would read differently. [before] is null for a queued one. */
    data class Example(val rowId: Long, val receivedAt: Long, val before: Side?, val after: Side)

    /**
     * Up to [limit] of the rows that would change, newest first, so he can see what "3 would
     * change" means before saying yes. The same test as [preview]'s count. Pure.
     */
    fun examples(spec: TemplateSpec, rows: List<TransactionEntity>, limit: Int = 3): List<Example> =
        rows.sortedByDescending { it.occurredAt }.asSequence().mapNotNull { row ->
            val r = TemplateLearner.read(spec, row.rawBody) ?: return@mapNotNull null
            if (row.parsedOk && !changes(r, row)) return@mapNotNull null
            Example(
                rowId = row.id,
                receivedAt = row.occurredAt,
                before = if (row.parsedOk) Side(row.direction, row.amount, row.fee, row.balanceAfter, row.counterparty) else null,
                after = Side(r.direction, r.amount, r.fee, r.balanceAfter, r.counterparty),
            )
        }.take(limit).toList()

    private fun changes(r: AutoReader.Reading, row: TransactionEntity): Boolean =
        r.amount != row.amount || r.direction != row.direction || r.balanceAfter != row.balanceAfter ||
            r.fee != row.fee || r.tax != row.tax || r.counterparty != row.counterparty

    /** Everything the check screen shows. */
    data class Checked(val spec: TemplateSpec, val preview: Preview, val examples: List<Example>)

    /** [teach], with the examples. */
    suspend fun check(context: Context, rowId: Long, correction: Correction): Pair<Checked?, String?> =
        withContext(Dispatchers.IO) {
            val (learned, preview) = teach(context, rowId, correction)
            when (learned) {
                is TemplateLearner.Learned.Refused -> null to learned.reason
                is TemplateLearner.Learned.Ok -> {
                    val dao = SikaDatabase.get(context).transactions()
                    val rows = dao.byId(rowId)?.let { dao.fromOtherSender(SmsReader.senderKey(SmsIngest.senderOf(it))) }.orEmpty()
                    Checked(learned.spec, preview ?: preview(learned.spec, rows), examples(learned.spec, rows)) to null
                }
            }
        }

    /** [rows] are one sender's stored rows (read and queued). Pure. */
    fun preview(spec: TemplateSpec, rows: List<TransactionEntity>): Preview {
        var reads = 0
        var changes = 0
        var newly = 0
        for (row in rows) {
            val r = TemplateLearner.read(spec, row.rawBody) ?: continue
            reads++
            if (!row.parsedOk) {
                newly++
                changes++
            } else if (changes(r, row)) {
                changes++
            }
        }
        return Preview(reads, changes, newly, rows.size)
    }

    /** Learns a wording from one of his rows and previews it. Nothing is saved. */
    suspend fun teach(context: Context, rowId: Long, correction: Correction): Pair<TemplateLearner.Learned, Preview?> =
        withContext(Dispatchers.IO) {
            val dao = SikaDatabase.get(context).transactions()
            val row = dao.byId(rowId)
                ?: return@withContext TemplateLearner.Learned.Refused("That transaction is gone.") to null
            if (row.wallet != Wallet.OTHER) {
                return@withContext TemplateLearner.Learned.Refused(
                    "This sender has its own reader in Finotra, so it can't be taught a wording.",
                ) to null
            }
            val learned = TemplateLearner.learn(row.rawBody, correction)
            val preview = (learned as? TemplateLearner.Learned.Ok)?.let {
                preview(it.spec, dao.fromOtherSender(SmsReader.senderKey(SmsIngest.senderOf(row))))
            }
            learned to preview
        }

    /**
     * Saves a wording he approved for the sender of [rowId], and re-reads that sender's history.
     * A rule he already had for the very same sentence is replaced: the newest rule always wins,
     * so the older one could never be used again and would only confuse the list.
     */
    suspend fun save(context: Context, rowId: Long, spec: TemplateSpec, now: Long = System.currentTimeMillis()): Long? =
        withContext(Dispatchers.IO) {
            val db = SikaDatabase.get(context)
            val row = db.transactions().byId(rowId) ?: return@withContext null
            if (row.wallet != Wallet.OTHER) return@withContext null
            val key = SmsReader.senderKey(SmsIngest.senderOf(row))
            db.templates().forSender(key).filter { it.pattern == spec.pattern }.forEach { db.templates().delete(it.id) }
            val id = db.templates().insert(
                TemplateEntity(
                    uid = UUID.randomUUID().toString(), senderKey = key, pattern = spec.pattern,
                    direction = spec.direction, fixedWho = spec.fixedWho, fixedFee = spec.fixedFee,
                    fixedTax = spec.fixedTax, enabled = true, createdAt = now,
                ),
            )
            reprocess(context, key)
            id
        }

    /** Switches a wording on or off, and re-reads its sender's history. */
    suspend fun setEnabled(context: Context, template: TemplateEntity, enabled: Boolean) = withContext(Dispatchers.IO) {
        SikaDatabase.get(context).templates().setEnabled(template.id, enabled)
        reprocess(context, template.senderKey)
    }

    /** Deletes a wording, and re-reads its sender's history. */
    suspend fun delete(context: Context, template: TemplateEntity) = withContext(Dispatchers.IO) {
        SikaDatabase.get(context).templates().delete(template.id)
        reprocess(context, template.senderKey)
    }

    /** What one re-read changed. */
    data class Reprocessed(val changed: Int, val newlyRead: Int)

    /**
     * Re-reads every stored text from one sender with the wordings switched on now (Sacred Rule 6:
     * the raw text is kept for exactly this). Then the balance check, own moves and labels run.
     */
    suspend fun reprocess(context: Context, senderKey: String): Reprocessed = withContext(Dispatchers.IO) {
        val db = SikaDatabase.get(context)
        val dao = db.transactions()
        val stored = db.templates().enabled()
        val newIds = mutableListOf<Long>()
        var changed = 0
        db.withTransaction {
            for (row in dao.fromOtherSender(senderKey)) {
                val sender = SmsIngest.senderOf(row)
                // His own stored texts: re-read even if he has since unticked the sender, so the
                // rows already here stay consistent with the wordings he chose.
                val gate = ReadGate(ticked = listOf(sender), templates = stored)
                val t = (SmsReader.read(row.rawBody, sender, row.occurredAt, gate) as? ParseResult.Parsed)?.transaction
                    ?: continue // unreadable now: the row keeps what it had (Rule 7), never dropped
                if (row.parsedOk) {
                    if (differs(row, t)) {
                        dao.setReading(
                            row.id, t.shape, t.direction, t.amount, t.fee, t.tax, t.counterparty,
                            t.reference, t.balanceAfter, t.account,
                        )
                        changed++
                    }
                } else {
                    val id = dao.insert(t.toEntity(row.occurredAt, row.rawBody, sender))
                    dao.deleteById(row.id)
                    if (id != -1L) newIds += id
                }
            }
        }
        if (changed > 0 || newIds.isNotEmpty()) {
            if (newIds.isNotEmpty()) AutoLabel.run(context, newIds)
            ReconcilePass.run(context)
            OwnMovePass.run(context)
            // Figures moved, so a limit may have been passed, and the widget's numbers are old.
            BudgetAlert.check(context)
            SikaWidget.refresh(context)
        }
        Log.i(TAG, "re-read one sender: $changed changed, ${newIds.size} newly read")
        Reprocessed(changed, newIds.size)
    }

    private fun differs(row: TransactionEntity, t: ParsedTransaction): Boolean =
        row.shape != t.shape || row.amount != t.amount || row.fee != t.fee || row.tax != t.tax ||
            row.counterparty != t.counterparty || row.reference != t.reference ||
            row.balanceAfter != t.balanceAfter || row.account != t.account ||
            // A row the balance chain turned round is compared on the reader's own guess.
            (if (row.directionFlipped) row.direction.opposite() else row.direction) != t.direction
}
