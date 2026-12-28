package gh.mutalib.sika.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import gh.mutalib.sika.TAG
import gh.mutalib.sika.logPrivate
import gh.mutalib.sika.warnPrivate
import androidx.room.withTransaction
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.StarterPrefs
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AutoLabel
import gh.mutalib.sika.ledger.LinePass
import gh.mutalib.sika.ledger.OwnMovePass
import gh.mutalib.sika.ledger.ReconcilePass
import gh.mutalib.sika.ledger.ReconcileReport
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.widget.SikaWidget
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.sms.SecondHalf.asStored
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads the approved senders' texts (MTN MoMo, Telecel Cash, GCB, CalBank since PLAN W2-4) out
 * of the inbox and into the ledger.
 *
 * Runs on every launch, not just the first — that is the catch-up half of the design. The
 * live receiver (task 6) can be skipped by Android under doze or a battery saver, but the
 * message still lands in the inbox, so this picks up anything the broadcast missed.
 *
 * Safe to run infinitely, because the unique index on `txId` and `OnConflictStrategy.IGNORE`
 * mean a message already seen is simply not re-inserted. Sacred Rule 4.
 */
object Sweeper {

    suspend fun sweep(context: Context): SweepReport = withContext(Dispatchers.IO) {
        val db = SikaDatabase.get(context)
        val dao = db.transactions()

        // Seeds a new phone, tops up an existing one. Onboarding calls the same function, so
        // whichever runs first leaves a usable table — see ensureCategories.
        SikaDatabase.ensureCategories(db.categories(), StarterPrefs.deleted(context))

        // ⚠ **Before the inbox is read** (review S7): a queued message the parser has since
        // learned to read becomes a real row here, so the inbox insert below finds its txId
        // already taken and the dedupe keeps one copy.
        // PLAN W2-7/W2-8: the senders he ticked and the wordings he taught, read once per sweep.
        val gate = ReadGate.load(db)
        val reprocessed = reprocessQueue(db, gate)

        val inbox = readInbox(context, gate)
        // Sacred Rule 4: one ID as money out AND as money in is two entries (SecondHalf).
        val rows = SecondHalf.keyed(inbox.rows, db.lines().storedTexts())
        val insertedIds = dao.insertAll(rows)
        val newlyAdded = insertedIds.count { it != -1L }
        fillSims(db, rows)

        // ⚠ **The sweep never categorised anything until 2026-09-06, and a comment in
        // SmsIngest said it did.** The keyword guess lived inline in `ingest`, which this
        // route does not call — it batches its own inserts for speed — so the first-run
        // backfill of months of history arrived entirely unlabelled, and so did anything the
        // live receiver missed under doze. The learned rules were worse: nothing applied
        // those on either route. Both now go through one function, which is the only way the
        // two paths can be relied on to agree.
        //
        // No notification from here, deliberately, for the same reason `ingest` takes a flag:
        // a sweep re-reads everything, so prompting from it would post hundreds of questions
        // about money spent months ago. Naming is silent; asking is not.
        val autoLabelled = AutoLabel.run(context, insertedIds + reprocessed)

        // ⚠ **And the rows that are already here.** Naming new arrivals leaves behind every
        // row that landed during the months when nothing consulted the rules at all — three
        // of Mutalib's on 2026-09-06 — and no later event would ever come back for those.
        // Fills blanks only; never rewrites a label. See TransactionDao.applyAllRules.
        val caughtUp = AutoLabel.catchUp(dao)

        // PLAN A2: which of a sender's accounts each row is on, before each account's balance is checked.
        LinePass.run(context)

        // Sacred Rule 3: the check runs on every sweep rather than on request. It is cheap,
        // and a verification you have to remember to trigger is one that stops happening.
        val reconcile = ReconcilePass.run(context)

        // PLAN W2-5: tie up moves between his own wallets. After the balance check, because a
        // bank debit it greys out is never half of a move.
        OwnMovePass.run(context)

        // PLAN B1. Here as well as on the live route because a payment the receiver missed
        // (doze, a force-stop) only arrives through the sweep. Safe to run on every launch:
        // only this month is measured, and a crossing already recorded never posts again.
        BudgetAlert.check(context)

        // PLAN W1: and the home-screen widget, once per sweep (not once per message), after
        // labels, reconciliation and the budget check have settled. Every launch sweeps, so
        // opening Sika always leaves the card up to date. Never throws.
        SikaWidget.refresh(context)

        // The stored queue, not just what this sweep happened to miss. A message queued by
        // the live receiver last week has to show up here too, or the count lies.
        val queued = dao.reviewQueue()

        // PLAN T2: the newest money text of any kind, adverts included — "are texts arriving".
        if (inbox.opened) LastRead.mark(context, newest = inbox.messages.maxOfOrNull { it.receivedAt })

        SweepReport(
            // Which sender each *transaction* came from, so the address filter can be narrowed: the
            // first sweep matched 465 messages on a loose pattern, and only 118 were money.
            senders = inbox.readable
                .groupingBy { it.address }
                .eachCount()
                .entries.sortedByDescending { it.value }
                .map { it.key to it.value },
            found = inbox.messages.size,
            parsed = inbox.readable.size,
            notTransactions = inbox.messages.size - inbox.readable.size - inbox.unrecognised.size,
            unrecognised = inbox.unrecognised.size,
            newlyAdded = newlyAdded,
            autoLabelled = autoLabelled + caughtUp,
            oldest = inbox.readable.minOfOrNull { it.receivedAt },
            newest = inbox.readable.maxOfOrNull { it.receivedAt },
            totalInLedger = dao.count(),
            queued = queued.size,
            queuedSamples = queued.take(5).map { SmsIngest.reasonFor(it) to it.rawBody },
            reconcile = reconcile,
        ).also { log(it, inbox.unrecognised) }
    }

    /** What the inbox held, sorted by what the readers made of it. */
    private class Inbox(
        val opened: Boolean,
        val messages: List<RawSms>,
        val readable: List<RawSms>,
        val unrecognised: List<RawSms>,
        val rows: List<TransactionEntity>,
    )

    /**
     * Reads every approved text, every time. "Since the newest row" would be faster, but it would
     * permanently skip anything that arrived out of order or was repaired later, and the dedupe makes
     * the full read cheap enough. Each message is parsed once.
     *
     * Without SMS access there is no inbox, but the rest of the sweep still runs: cash he types and a
     * backup he restored need categories, labels and the balance check too.
     */
    private fun readInbox(context: Context, gate: ReadGate): Inbox {
        val opened = canRead(context)
        val messages = if (!opened) emptyList() else {
            SmsInbox.readApproved(context.contentResolver, extra = gate.ticked, off = gate.off)
                .filter { gate.approves(it.address, it.simId) }
        }
        val readable = mutableListOf<RawSms>()
        val unrecognised = mutableListOf<RawSms>()
        val rows = mutableListOf<TransactionEntity>()
        for (sms in messages) {
            when (val result = SmsReader.read(sms.body, sms.address, sms.receivedAt, gate)) {
                is ParseResult.Parsed -> {
                    readable += sms
                    rows += result.transaction.toEntity(sms.receivedAt, sms.body, sms.address, sms.simId)
                }
                is ParseResult.Unrecognised -> {
                    unrecognised += sms
                    // Sacred Rule 7: held, not dropped. It goes in with parsedOk = false, so it surfaces
                    // in the review queue rather than vanishing.
                    rows += SmsIngest.unparsedRow(sms.body, sms.receivedAt, result.reason, sms.address, sms.simId)
                }
                // OTPs, fraud warnings, bundle adverts. Counted, never stored: a review queue full of
                // adverts is one nobody opens.
                is ParseResult.NotATransaction -> Unit
            }
        }
        return Inbox(opened, messages, readable, unrecognised, rows)
    }

    /**
     * PLAN A2: rows from before schema 16 get the SIM their text came in on, if it is still in the inbox.
     * Nothing else about them changes. Once filled they are not looked at again.
     */
    private suspend fun fillSims(db: SikaDatabase, rows: List<TransactionEntity>) {
        val without = db.lines().keysWithoutSim().toHashSet()
        val fill = rows.filter { it.simId != null && it.txId in without }
        if (fill.isEmpty()) return
        db.withTransaction { fill.forEach { db.lines().fillSim(it.txId, it.simId!!) } }
        Log.i(TAG, "sweep: ${fill.size} row(s) now have their SIM")
    }

    /**
     * ⚠ **Counts for everyone; words only in a debug build.** A sender address can be a person's number,
     * and a message is an amount, a name and a balance. Neither may be in a release build's log.
     */
    private fun log(report: SweepReport, unrecognised: List<RawSms>) {
        Log.i(
            TAG,
            "sweep: ${report.found} matched, ${report.parsed} transactions, " +
                "${report.notTransactions} not transactions, ${report.unrecognised} unrecognised, " +
                "${report.newlyAdded} new, ${report.autoLabelled} auto-labelled, " +
                "${report.totalInLedger} in ledger, ${report.queued} queued for review",
        )
        Log.i(TAG, "transaction senders: ${report.senders.size} distinct")
        logPrivate { "senders: " + report.senders.joinToString { s -> "${s.first}=${s.second}" } }
        report.queuedSamples.forEach { (reason, body) ->
            warnPrivate { "queued: $reason  <<< ${body.take(150)}" }
            Log.w(TAG, "queued a message the parser refused: $reason")
        }
        // Grouped by opening phrase: 39 unrecognised messages are only a handful of distinct shapes.
        unrecognised
            .groupBy { it.body.take(38) }
            .entries.sortedByDescending { it.value.size }
            .forEach { (_, same) -> warnPrivate { "shape x${same.size}: ${same.first().body.take(200)}" } }
    }

    /** Whether Android lets Sika open the inbox. */
    fun canRead(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /**
     * Turns queued messages the parser can now read into real rows, and drops their
     * placeholders. Returns the new rows' ids, for auto-labelling.
     *
     * ⚠ **Sacred Rule 6 keeps every message's text "so a parser fix can reprocess history",
     * and until 2026-12-06 nothing did** (review S7). A queued message became a transaction
     * only if it was still in the SMS inbox, its placeholder stayed in the queue for ever
     * saying "re-sweep to record it", and a message deleted from the phone could never be
     * recorded even though Sika held its full text.
     *
     * The text kept on the placeholder is used, never the inbox, and the placeholder's own
     * time is kept as the transaction's. One database transaction: a crash halfway leaves
     * either the placeholder or the row, never neither.
     *
     * ⚠ Only touches the queue. Correcting rows that already parsed is a separate, deliberate
     * job: it would change figures that have already been seen.
     */
    internal suspend fun reprocessQueue(db: SikaDatabase, gate: ReadGate = ReadGate.BUILT_IN_ONLY): List<Long> = db.withTransaction {
        val dao = db.transactions()
        dao.reviewQueue().mapNotNull { queued ->
            // PLAN W2-1: re-read with the parser of the wallet it came from.
            val sender = SmsIngest.senderOf(queued)
            // PLAN W2-4, Sacred Rule 2: only a sender still on the approved list is re-read
            // (PLAN W2-7: an unticked sender's queued texts stay as they are).
            if (!gate.approves(sender)) return@mapNotNull null
            val parsed = SmsReader.read(queued.rawBody, sender, queued.occurredAt, gate) as? ParseResult.Parsed
                ?: return@mapNotNull null
            // IGNORE on insert: if the real row already exists (the inbox got there first),
            // this returns -1 and the placeholder is still dropped, which is correct.
            val row = parsed.transaction.toEntity(queued.occurredAt, queued.rawBody, sender, queued.simId)
            val id = dao.insert(SecondHalf.keyed(row, dao.byTxId(row.txId)?.asStored()))
            dao.deleteById(queued.id)
            id.takeIf { it != -1L }
        }.also { ids ->
            if (ids.isNotEmpty()) Log.i(TAG, "sweep: ${ids.size} queued message(s) now readable, recorded")
        }
    }
}

/**
 * What one sweep found. PLAN task 5's verification is the four numbers in the middle, and
 * [queuedSamples] is the one that decides whether the parser is finished: **every message
 * held for review becomes a golden test before the parser is touched.**
 */
data class SweepReport(
    /** Senders that produced actual transactions, so the address filter can be narrowed. */
    val senders: List<Pair<String, Int>>,
    /** Messages the sender filter matched, before anything looked at their content. */
    val found: Int,
    val parsed: Int,
    /** OTPs, fraud warnings, adverts. Discarded, not queued. */
    val notTransactions: Int,
    val unrecognised: Int,
    val newlyAdded: Int,
    /** How many of those [AutoLabel] managed to name by itself, with no question asked. */
    val autoLabelled: Int,
    val oldest: Long?,
    val newest: Long?,
    val totalInLedger: Int,
    /** Everything held for review, however it got there. */
    val queued: Int,
    /** reason (worked out now) to raw message body. */
    val queuedSamples: List<Pair<String, String>>,
    val reconcile: ReconcileReport,
)
