package gh.mutalib.sika.sms

import android.content.ContentResolver
import android.database.Cursor
import android.provider.Telephony
import android.util.Log
import gh.mutalib.sika.TAG

/**
 * Reads the phone's SMS store — the shared table underneath your Messages app, reached
 * through a **content provider**, Android's controlled doorway onto another app's data.
 *
 * Sacred Rule 2: only money texts from approved senders are ever read. That filter is applied
 * **in the query itself**, so other people's messages are never loaded into memory at all, let
 * alone parsed. (A diagnostic that counted every sender's messages, addresses only, was used
 * once to find MoMo's sender ID and deleted on 2026-12-06 as unused, review C8.)
 */
/**
 * MTN Ghana's transaction sender ID. Measured from the real inbox, not guessed. Lives in the
 * parser package since PLAN W2-1 (`MTN_SENDER`), beside the other wallets' senders.
 */
const val MOMO_SENDER = gh.mutalib.sika.parser.MTN_SENDER

/**
 * **The one list of senders Sika may read** — Sacred Rule 2, changed 2026-12-18 (PLAN W2-4).
 *
 * In plain words: a text is only ever opened if it came from one of these exact sender names.
 * Everything else on the phone (friends, OTPs from other apps, adverts from `T Cash`,
 * `Telecel`, `GTBank`…) is skipped before its words are even put together.
 *
 * ⚠ **One list for every route** — the live receiver, the inbox sweep, the set-aside list and
 * the review queue's re-read all ask here, so they can never disagree about what is readable.
 * PLAN W2-7 ("Find my accounts") adds the senders he ticks through [extra] and takes away the
 * built-in ones he unticked through [off]; nothing else may.
 *
 * ⚠ **Exact names, never "contains".** `MTN`, `T Cash` and `Telecel` send adverts and airtime
 * notices that carry no wallet money; a loose match would read them (measured 2026-12-18:
 * 98 `T Cash` and 475 `Telecel` texts on his phone, none of them money).
 */
object ApprovedSenders {

    /** The four with hand-written readers: MTN MoMo, Telecel Cash, GCB Bank, CalBank. */
    val BUILT_IN: List<String> = gh.mutalib.sika.parser.Wallet.entries.mapNotNull { it.sender }

    /** Built-in plus [extra] (PLAN W2-7's ticked senders), without duplicates and without [off]. */
    fun list(extra: Collection<String> = emptyList(), off: Collection<String> = emptyList()): List<String> {
        val skip = off.map { it.trim().lowercase() }.toSet()
        return (BUILT_IN + extra.map { it.trim() }.filter { it.isNotEmpty() })
            .distinctBy { it.lowercase() }
            .filterNot { it.lowercase() in skip }
    }

    /** Whether a text from [address] may be read at all. Exact, ignoring case and outer spaces. */
    fun isApproved(
        address: String?,
        extra: Collection<String> = emptyList(),
        off: Collection<String> = emptyList(),
    ): Boolean {
        val a = address?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return list(extra, off).any { it.equals(a, ignoreCase = true) }
    }
}

object SmsInbox {

    /**
     * ⚠ **Exact names, measured, not guessed** — see [ApprovedSenders]. MTN's was narrowed from
     * three loose patterns to `MobileMoney` on 2026-08-30, when the loose ones dragged in 308
     * OTPs and adverts; the other three were measured on his phone on 2026-12-18.
     */

    /**
     * When a text's money moved, by Android's clock (Sacred Rule 5): the network's send time
     * ([sentOrStored]), except for a sender whose network clock is measured wrong
     * ([gh.mutalib.sika.parser.Wallet.trustsNetworkClock] — Telecel's).
     *
     * For those, measured on his phone 2026-12-19: `date_sent` sat **exactly** two whole hours
     * before Telecel's own printed time on 59 of 67 texts that print one (and equal to it on the
     * other 8), while the phone's receipt time (`date`) came 0 to 150 seconds after it. So:
     *  - send time a whole number of hours behind receipt (give or take [CLOCK_SLACK_MS] of
     *    delivery): the send time moved forward by those whole hours;
     *  - send time within [CLOCK_SLACK_MS] of receipt: the send time, as for everyone;
     *  - anything else (the phone was off, say): the receipt time.
     *
     * ⚠ **Why not simply the receipt time.** Measured: ordering his Telecel texts by receipt
     * time put 8 pairs in the wrong order (a text sent a few seconds after another arrived
     * first), and each swap became two false gaps in the balance check — 24 gaps, against 5 when
     * the corrected send time keeps the network's own order. Both are Android's timestamps;
     * neither is read from the message text.
     */
    fun timeFor(address: String, dateSent: Long, date: Long): Long {
        val wallet = gh.mutalib.sika.parser.Wallet.forSender(address)
        if (wallet == null || wallet.trustsNetworkClock || dateSent <= 0L || date <= 0L) {
            return sentOrStored(dateSent, date)
        }
        val behind = date - dateSent
        val hours = Math.round(behind.toDouble() / HOUR_MS)
        return when {
            kotlin.math.abs(behind) <= CLOCK_SLACK_MS -> dateSent
            hours in 1..12 && kotlin.math.abs(behind - hours * HOUR_MS) <= CLOCK_SLACK_MS -> dateSent + hours * HOUR_MS
            else -> date
        }
    }

    private const val HOUR_MS = 3_600_000L

    /** How late a text may be delivered and still have its send time trusted: ten minutes. */
    private const val CLOCK_SLACK_MS = 10 * 60_000L

    /**
     * Texts from the approved senders, newest first. (Named before W2-4, when MTN's was the only
     * one; it now reads all four.)
     *
     * @param sinceExclusive only messages that arrived strictly after this instant. Null
     * reads everything, which is the first-run backfill — the reason months of history
     * appear the day the app is installed.
     */
    fun readApproved(
        resolver: ContentResolver,
        sinceExclusive: Long? = null,
        /** PLAN W2-7: the senders he ticked in "Find my accounts", read as well as the built-in four. */
        extra: Collection<String> = emptyList(),
        /** The senders he unticked: a built-in one in here is not read. */
        off: Collection<String> = emptyList(),
    ): List<RawSms> {
        val senders = ApprovedSenders.list(extra, off)
        if (senders.isEmpty()) return emptyList() // every one switched off; an empty filter is a broken query
        val where = buildString {
            append("(")
            append(senders.joinToString(" OR ") { "${Telephony.Sms.ADDRESS} = ?" })
            append(")")
            if (sinceExclusive != null) append(" AND ${Telephony.Sms.DATE} > ?")
        }
        val args = buildList {
            addAll(senders)
            if (sinceExclusive != null) add(sinceExclusive.toString())
        }.toTypedArray()

        return read(resolver, where, args).orEmpty()
    }

    /** One sender's texts, newest first, for the account scan. Null when the phone would not answer. */
    fun from(resolver: ContentResolver, address: String): List<RawSms>? =
        read(resolver, "${Telephony.Sms.ADDRESS} = ?", arrayOf(address))

    private fun read(resolver: ContentResolver, where: String, args: Array<String>): List<RawSms>? {
        val out = mutableListOf<RawSms>()
        val texts = queryWithSim(
            resolver,
            arrayOf(
                Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
                Telephony.Sms.DATE_SENT,
            ),
            where,
            args,
            "${Telephony.Sms.DATE} DESC",
        ) ?: return null
        texts.use { c ->
            val addr = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val dateSent = c.getColumnIndexOrThrow(Telephony.Sms.DATE_SENT)
            val sim = c.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
            while (c.moveToNext()) {
                out += RawSms(
                    address = c.getString(addr).orEmpty(),
                    body = c.getString(body).orEmpty(),
                    // ⚠ Sacred Rule 5. Android's own record, never the message text — only
                    // one of the four known MoMo shapes carries a time in its text.
                    //
                    // ⚠ **`date_sent` first, to match the live receiver (review S12).**
                    // SmsReceiver stamps a row with `SmsMessage.timestampMillis`, the time
                    // MTN's network sent the text; `date` is when THIS phone stored it. A
                    // phone that was off overnight stores a 23:50 payment at 07:00, so the
                    // sweep and the live path disagreed about which day the money moved.
                    // Some phones leave `date_sent` as 0; then `date` is the best there is.
                    // PLAN W2-4: …corrected for a sender whose network clock is measured wrong
                    // (Telecel's runs two whole hours behind).
                    receivedAt = timeFor(c.getString(addr).orEmpty(), c.getLong(dateSent), c.getLong(date)),
                    simId = c.simAt(sim),
                )
            }
        }
        return out
    }

    /**
     * The inbox with the SIM each text came in on (PLAN A2). ⚠ Some older phones have no such column and
     * refuse the whole question, so it is asked again without it: a text without a SIM is still read.
     */
    internal fun queryWithSim(
        resolver: ContentResolver,
        columns: Array<String>,
        where: String?,
        args: Array<String>?,
        order: String?,
    ): Cursor? = try {
        resolver.query(Telephony.Sms.Inbox.CONTENT_URI, columns + Telephony.Sms.SUBSCRIPTION_ID, where, args, order)
    } catch (e: SecurityException) {
        throw e // no SMS access: asking again would only hide it
    } catch (e: RuntimeException) {
        Log.w(TAG, "inbox: this phone keeps no SIM with its texts", e)
        resolver.query(Telephony.Sms.Inbox.CONTENT_URI, columns, where, args, order)
    }

    /** The SIM in column [index], or null when there is no such column or the phone did not know. */
    internal fun Cursor.simAt(index: Int): Int? =
        if (index < 0 || isNull(index)) null else Sims.known(getInt(index))

    /** The network's send time when the phone recorded one, else when the phone stored it. */
    internal fun sentOrStored(dateSent: Long, date: Long): Long =
        if (dateSent > 0L) dateSent else date
}

/** One message as it sits in the phone's store, before anything tries to understand it. */
data class RawSms(
    val address: String,
    val body: String,
    /** Epoch millis, from Android. Never from the message text. */
    val receivedAt: Long,
    /** The SIM it came in on, or null when Android did not say (PLAN A2). */
    val simId: Int? = null,
)
