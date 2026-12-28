package gh.mutalib.sika.sms

import android.content.Context
import gh.mutalib.sika.parser.ParseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One text from an approved sender that Sika judged not to be money, and why. */
data class SetAsideSms(val body: String, val receivedAt: Long, val reason: String)

/**
 * The MoMo texts Sika decided were not money — codes, adverts, failed payments — so they can
 * be looked through instead of vanishing (PLAN T1, 2026-12-06).
 *
 * ⚠ **Read from the inbox on request, never stored.** These are adverts and one-time codes;
 * copying them into the ledger's database would keep things nobody asked to keep, and grow it
 * for nothing. The cost is honest and stated on screen: a text deleted from the phone's
 * messages is gone from this list too.
 *
 * ⚠ **Only the approved senders' texts** (MTN MoMo, Telecel Cash, GCB, CalBank since PLAN
 * W2-4), through the same query the sweep uses. Sacred Rule 2.
 */
object SetAside {

    /** Pure, so the filter is testable without a phone. */
    fun from(messages: List<RawSms>, gate: ReadGate = ReadGate.BUILT_IN_ONLY): List<SetAsideSms> = messages.mapNotNull { sms ->
        val r = SmsReader.read(sms.body, sms.address, sms.receivedAt, gate) as? ParseResult.NotATransaction
            ?: return@mapNotNull null
        SetAsideSms(sms.body, sms.receivedAt, r.reason)
    }

    /** Newest first. Empty when SMS access is off — there is nothing Sika may read then. */
    suspend fun load(context: Context): List<SetAsideSms> = withContext(Dispatchers.IO) {
        if (!Sweeper.canRead(context)) {
            emptyList()
        } else {
            // PLAN W2-7: a ticked sender's non-money texts are listed too, and only those.
            val gate = ReadGate.load(gh.mutalib.sika.data.SikaDatabase.get(context))
            from(SmsInbox.readApproved(context.contentResolver, extra = gate.ticked, off = gate.off), gate)
        }
    }
}
