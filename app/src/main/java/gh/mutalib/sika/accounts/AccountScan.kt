package gh.mutalib.sika.accounts

import android.content.ContentResolver
import android.content.Context
import android.provider.Telephony
import android.util.Log
import androidx.room.withTransaction
import gh.mutalib.sika.TAG
import gh.mutalib.sika.accounts.FindAccounts.Counts
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.sms.RawSms
import gh.mutalib.sika.sms.Sims
import gh.mutalib.sika.sms.SmsInbox
import gh.mutalib.sika.sms.Sweeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The phone half of "Find my accounts" (PLAN W2-7): reads the inbox for [FindAccounts.scan] and
 * stores his choices.
 *
 * ⚠ **Two passes, so a person's texts are never opened** (Sacred Rule 2): the first query asks
 * for sender names only; bodies are then fetched sender by sender, and never for a sender that is
 * a phone number.
 */
object AccountScan {

    /** Where a scan has got to, for the scanning screen. Real steps, not a timer. */
    sealed interface Progress {
        data object Senders : Progress

        /** Counting the money-looking texts of sender [done] of [of]; [counts] is the total so far. */
        data class Texts(val done: Int, val of: Int, val counts: Counts) : Progress
        data class Grouping(val counts: Counts) : Progress
    }

    /**
     * Scans the inbox. Null when SMS access is off. Stores nothing: see [save]. Stops between two
     * senders when its coroutine is cancelled (he pressed back). Throws when the phone would not
     * hand over its texts, so "the scan failed" is never shown as "nothing found".
     *
     * @param stopped asked between two senders. Once true, the report holds what was found so far;
     * a sender is never counted halfway.
     */
    suspend fun run(
        context: Context,
        stopped: () -> Boolean = { false },
        onProgress: (Progress) -> Unit = {},
    ): FindAccounts.Report? = withContext(Dispatchers.IO) {
        if (!Sweeper.canRead(context)) return@withContext null
        val known = SikaDatabase.get(context).senders().all().associateBy { it.key }
        val resolver = context.contentResolver
        onProgress(Progress.Senders)
        val job = coroutineContext
        val addresses = addresses(resolver)
        val people = addresses.count { FindAccounts.isPerson(it) }
        val senders = addresses.filterNot { FindAccounts.isPerson(it) }
        var at = 0
        var counts = Counts()
        fun tell() = onProgress(Progress.Texts(at, senders.size, counts))
        // Kept until the end only for a sender whose texts came in on more than one SIM.
        val onSeveralSims = mutableMapOf<String, List<RawSms>>()
        val texts = senders.asSequence().takeWhile { !stopped() }.flatMap { address ->
            job.ensureActive()
            at++
            tell()
            val mine = SmsInbox.from(resolver, address) ?: throw IOException(NO_ANSWER)
            if (mine.mapNotNull { it.simId }.distinct().size > 1) onSeveralSims.merge(FindAccounts.keyOf(address), mine) { a, b -> a + b }
            mine.asSequence().map { address to it.body }
        }
        val report = FindAccounts.scan(texts, known) { counts = it; tell() }
        onProgress(Progress.Grouping(counts))
        val inPhone = Sims.inPhone(onSeveralSims.values.flatten().mapNotNull { it.simId }.distinct())
        val found = report.found.flatMap { SimSplit.split(it, onSeveralSims[it.key].orEmpty(), inPhone, Sims::label) }
        report.copy(found = found, skippedPeople = report.skippedPeople + people).also {
            Log.i(TAG, "find accounts: ${it.found.size} offered, ${it.newSenders.size} new, ${it.skippedSenders} not money")
        }
    }

    /**
     * Stores what he chose (PLAN W2-7). ⚠ The caller sweeps afterwards, so a newly ticked sender's
     * texts are read at once instead of at the next launch.
     */
    suspend fun save(
        context: Context,
        report: FindAccounts.Report,
        ticks: Map<String, Boolean>,
        identified: Map<String, Pair<FindAccounts.Kind?, String?>> = emptyMap(),
        now: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val db = SikaDatabase.get(context)
        val known = db.senders().all().associateBy { it.key }
        val names = identified.mapNotNull { (key, said) -> said.second?.let { key to it } }.toMap()
        db.withTransaction {
            db.senders().upsertAll(FindAccounts.save(report, known, now, ticks, identified))
            db.lines().upsertAll(SimSplit.lines(report.found, ticks, names))
        }
    }

    /** Stores the one account he added by hand. The caller sweeps afterwards, as for [save]. */
    suspend fun saveByHand(
        context: Context,
        picked: FindAccounts.Found,
        kind: FindAccounts.Kind,
        name: String,
        now: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val dao = SikaDatabase.get(context).senders()
        dao.upsertAll(listOf(FindAccounts.saveByHand(picked, kind, name, dao.byKey(picked.key), now)))
    }

    /** Every distinct sender in the inbox. Names only. */
    private fun addresses(resolver: ContentResolver): List<String> {
        val out = LinkedHashSet<String>()
        resolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS), null, null, null,
        ).let { it ?: throw IOException(NO_ANSWER) }.use { c ->
            val a = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            while (c.moveToNext()) c.getString(a)?.takeIf { it.isNotBlank() }?.let(out::add)
        }
        return out.toList()
    }

    /** Android answers a broken query with null, which would otherwise look like an empty inbox. */
    private const val NO_ANSWER = "The phone's message list did not answer."
}
