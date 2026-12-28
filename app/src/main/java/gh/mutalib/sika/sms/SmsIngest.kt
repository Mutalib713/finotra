package gh.mutalib.sika.sms

import android.content.Context
import android.util.Log
import gh.mutalib.sika.TAG
import gh.mutalib.sika.logPrivate
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.ledger.AutoLabel
import gh.mutalib.sika.ledger.LinePass
import gh.mutalib.sika.ledger.OwnMovePass
import gh.mutalib.sika.ledger.ReconcilePass
import gh.mutalib.sika.ledger.ReconcileReport
import gh.mutalib.sika.ledger.isOwnMove
import gh.mutalib.sika.ledger.notCounted
import gh.mutalib.sika.notify.BudgetAlert
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.notify.GapAlert
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.widget.SikaWidget
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.SecondHalf.asStored

/**
 * One message in, one row (or nothing) out.
 *
 * **Both routes share this classification on purpose.** The live receiver calls [ingest]
 * per message; [Sweeper] batches its inserts for speed but builds rows through the same
 * parser and the same [unparsedRow]. They must not drift: a shape the sweep understands and
 * the receiver does not would mean a transaction that only appears once you open the app,
 * which is the kind of difference nobody notices until the totals disagree.
 */
object SmsIngest {

    /**
     * @param promptForCategory ask what this spending was for, via a notification, when
     * nothing has managed to name it automatically.
     *
     * ⚠ **Only the live route passes true, and that is load-bearing.** The sweep re-reads
     * the whole inbox on every launch, so a backfill would fire one notification per historic
     * payment — hundreds at once on first run, for money spent months ago that nobody can
     * remember. The prompt is only worth anything at the moment the money leaves.
     *
     * @return true if this message became a new row.
     */
    suspend fun ingest(
        context: Context,
        body: String,
        receivedAt: Long,
        source: String,
        promptForCategory: Boolean = false,
        /**
         * The SMS address (PLAN W2-1): it picks the wallet and so the parser. Defaults to MTN's.
         * The caller has already checked it against [ApprovedSenders] (Sacred Rule 2).
         */
        sender: String = MTN_SENDER,
        /** The SIM it came in on, when Android said (PLAN A2). */
        simId: Int? = null,
    ): Boolean {
        val dao = SikaDatabase.get(context).transactions()

        // PLAN T2. Before the parse on purpose: a text that turns out to be an advert still
        // proves MTN's texts are reaching Sika, which is the question this answers.
        LastRead.mark(context, newest = receivedAt)

        // PLAN W2-8: the hand-written reader for the four, a learned wording or the automatic
        // reader for a sender he ticked — one function for every route (SmsReader).
        val gate = ReadGate.load(SikaDatabase.get(context))
        val row = when (val result = SmsReader.read(body, sender, receivedAt, gate)) {
            is ParseResult.Parsed -> result.transaction.toEntity(receivedAt, body, sender, simId)
                // Sacred Rule 4: the other half of a move carries the same ID and is kept beside it.
                .let { row -> SecondHalf.keyed(row, dao.byTxId(row.txId)?.asStored()) }
            // Sacred Rule 7: held for review, never guessed at.
            is ParseResult.Unrecognised -> unparsedRow(body, receivedAt, result.reason, sender, simId)
            // OTPs, adverts, failed payments. Not money — dropped, not queued.
            is ParseResult.NotATransaction -> {
                Log.i(TAG, "$source: ignored — ${result.reason}")
                return false
            }
        }

        val id = dao.insert(row)
        val isNew = id != -1L
        // ⚠ Debug only: the counterparty is a real person or shop and the amount is real
        // money. A release build logs the shape of what happened and nothing identifying.
        logPrivate {
            "$source: ${if (isNew) "recorded" else "already had"} ${row.shape} " +
                "${row.direction} ${row.amount}p to '${row.counterparty}' txId=${row.txId}"
        }
        Log.i(TAG, "$source: ${if (isNew) "recorded a" else "already had a"} ${row.shape}")

        // A learned rule first, then a guess from the words in the reference. Runs on both
        // routes — genuinely, now: [Sweeper] calls the same function after its batch insert,
        // where the old inline keyword guess never reached. See AutoLabel for what that cost.
        if (isNew) AutoLabel.run(context, listOf(id))

        // ⚠ **The arithmetic check runs on the live route too, and alerts if it fails.**
        // Mutalib's request, 2026-09-01: "add an alert immediately the balance doesn't tally".
        // PLAN W2-4: it runs for every new row (it also decides whether a bank debit moved any
        // money at all), BEFORE the limit check and the category question, which both depend on
        // that answer. Only the ALERT is gated on `promptForCategory` — which really means "this
        // message just arrived" — because the sweep re-reads everything, and alerting from it
        // would post one notification per historic gap on first run.
        // PLAN A2: which of the sender's accounts it is on comes first, because each has its own balance.
        if (isNew) LinePass.run(context)
        val report = if (isNew) ReconcilePass.run(context) else null
        // PLAN W2-5: and the second half of a move between his own wallets ties up here.
        if (isNew) OwnMovePass.run(context)
        if (promptForCategory && report != null) alertIfGap(context, id, report)

        // PLAN B1: a payment that a rule just named can push its category past 80% of a limit.
        // After AutoLabel, because an unnamed payment counts toward no category yet; when it
        // gets one (sheet, shade), that path checks again. The sweep checks once at its end.
        if (isNew && promptForCategory && row.parsedOk && row.direction == Direction.OUT) {
            BudgetAlert.check(context)
        }

        // PLAN W1: a new row is the widget's newest transaction, and may move its "spent".
        // After AutoLabel and the budget check, so the card shows the category a rule just gave.
        // Money in too: the card's newest line is any direction. Never throws.
        if (isNew) SikaWidget.refresh(context)

        // `isNew` so a re-read never asks twice; money arriving needs no category; and a message the
        // parser refused belongs in the review queue, not in a question about groceries.
        if (isNew && promptForCategory && row.parsedOk && row.direction == Direction.OUT) askWhatFor(context, id, source)
        return isNew
    }

    private fun alertIfGap(context: Context, id: Long, report: ReconcileReport) {
        val gap = report.gaps.firstOrNull { it.rowId == id && it.explained == null } ?: return
        GapAlert.show(
            context = context,
            rowId = gap.rowId,
            difference = gap.difference,
            sinceMillis = gap.sinceMillis,
            untilMillis = gap.whenMillis,
            zone = ACCRA,
            sender = gap.sender,
        )
    }

    /**
     * Asks about any payment that still has no name on it.
     *
     * ⚠ **Every payment, not only cash-outs** (Mutalib, 2026-09-06: *"did some transactions the app didnt
     * notify me abt it when there was no category"*). The ledger knowing WHO got the money is not knowing
     * what it was FOR.
     *
     * ⚠ The row is read back rather than passed in: the one built before the insert has no label yet, and
     * asking off that would interrupt him about a payment a rule had just named.
     */
    private suspend fun askWhatFor(context: Context, id: Long, source: String) {
        val db = SikaDatabase.get(context)
        val saved = db.transactions().byId(id) ?: return
        when {
            // A greyed bank debit moved no money, and a move to his own wallet is not spending.
            saved.notCounted || saved.isOwnMove -> Log.i(TAG, "$source: no prompt, not counted as spending")
            saved.label != null -> logPrivate { "$source: no prompt, already '${saved.label}' (${saved.labelSource})" }
            else -> CategoryPrompt.show(
                context = context,
                rowId = id,
                amount = saved.amount,
                shape = saved.shape,
                counterparty = saved.counterparty,
                // Visible only: a category put away in Settings must not come back as a button in the
                // shade, which is the one place it cannot be corrected from.
                categories = db.categories().visible().map { it.name },
            )
        }
    }

    /**
     * A placeholder row for a message the parser refused, so it appears in the review queue.
     *
     * Every money field is zero and `parsedOk` is false, so it is excluded from every total,
     * every report and the reconciliation walk. It exists to be looked at, not counted.
     *
     * The synthetic id comes from the body, so re-reading the same unreadable message —
     * which the sweep does on every launch — does not pile up duplicates of it either.
     */
    fun unparsedRow(
        body: String,
        receivedAt: Long,
        reason: String,
        /** PLAN W2-1: which sender, so the row knows its wallet and is re-read by the right parser. */
        sender: String = MTN_SENDER,
        simId: Int? = null,
    ) = unparsedWallet(sender).let { wallet -> TransactionEntity(
        // ⚠ Scoped like every key (Sacred Rule 4): MTN's stays `unparsed:<time>:<hash>` exactly
        // as before schema 13, so a queued MTN text already on the phone keeps its key.
        txId = "unparsed:" + wallet.dedupeKey("$receivedAt:${body.hashCode()}", sender),
        occurredAt = receivedAt,
        direction = Direction.OUT,
        shape = Shape.PAYMENT_MADE,
        amount = 0,
        fee = 0,
        tax = null,
        // ⚠ **Empty, not the failure reason.** An earlier version stored the reason here,
        // which was wrong twice over: `counterparty` is what a learn-once rule is keyed on,
        // so a review row could have acquired a rule for a sentence of English; and the
        // reason would have been frozen at the moment of failure.
        //
        // The reason is derived on read instead, by re-parsing [rawBody] — which Sacred
        // Rule 6 guarantees is kept. That makes it always current: fix the parser and a
        // queued message stops reporting a failure, because it no longer is one.
        counterparty = "",
        reference = null,
        balanceAfter = null,
        rawBody = body,
        parsedOk = false,
        wallet = wallet,
        sender = sender,
        simId = simId,
    ) }

    /** A known sender's wallet, else [Wallet.OTHER] — never MTN by default for a stranger. */
    private fun unparsedWallet(sender: String): Wallet = Wallet.forSender(sender) ?: Wallet.OTHER

    /**
     * The sender to re-read a stored row with: its own, else its wallet's, else MTN's (every row
     * from before schema 13 is MTN's and stored no sender).
     */
    fun senderOf(row: TransactionEntity): String = row.sender ?: row.wallet.sender ?: MTN_SENDER

    /**
     * Why this queued message could not be read, worked out now rather than recalled from
     * when it failed. [reason] is unused by callers but kept in the signature so the log
     * line at the moment of failure still says something useful.
     */
    fun reasonFor(row: TransactionEntity): String = when (
        // PLAN W2-8: a stored text from a sender he ticked is re-read the way it was read, by
        // the automatic reader — never refused as "not approved" just for being in the queue.
        val r = SmsReader.read(row.rawBody, senderOf(row), row.occurredAt, ReadGate(ticked = listOf(senderOf(row))))
    ) {
        is ParseResult.Unrecognised -> r.reason
        is ParseResult.NotATransaction -> r.reason
        // The parser has since been taught this shape. The row is stale, not broken.
        // Since review S7 the next sweep records it and drops this placeholder.
        is ParseResult.Parsed -> "Now readable — the next refresh records it as ${r.transaction.shape}."
    }
}
