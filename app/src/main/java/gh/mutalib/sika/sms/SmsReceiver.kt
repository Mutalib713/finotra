package gh.mutalib.sika.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.goAsyncIO

/**
 * The live route. Android wakes this the moment a text arrives, **while the app is closed**.
 *
 * There is nothing running in the background: this class is a note in the manifest saying
 * "start me for this event". Android reads that note at install time, keeps it for free, and
 * spins the code up for a couple of seconds when the broadcast fires.
 *
 * It is one of two routes into the ledger and neither is sufficient alone. Android can skip
 * a receiver under doze or an aggressive battery saver, and the phone can be off — but the
 * message still lands in the inbox, so [Sweeper] catches it on the next launch. Belt and
 * braces, with the dedupe on `txId` making the overlap harmless.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isNullOrEmpty()) return

        val sender = parts[0].originatingAddress.orEmpty()
        val receivedAt = System.currentTimeMillis()
        val simId = Sims.of(intent)
        // ⚠ onReceive runs on the MAIN thread and Android allows it roughly ten seconds. Reading or
        // writing the database there would block the UI and risk being killed mid-insert, so
        // goAsyncIO holds the broadcast open while the work happens on an IO thread, and calls
        // finish() on every path (see Receivers.kt). It also keeps a parse or database problem
        // from taking the receiver down: a crash here would lose this message and every one after
        // it until the app was reopened.
        goAsyncIO("live: ingest failed") {
            val app = context.applicationContext
            // Sacred Rule 2: only the senders he lets Sika read. Everything else on this phone is
            // none of Sika's business, and returning here means its body is never even put together.
            // His choices live in the database (PLAN W2-7), so this is asked off the main thread.
            // The SIM too (PLAN A2): he may have left out one of two accounts that text from one name.
            if (!ReadGate.load(SikaDatabase.get(app)).approves(sender, simId)) return@goAsyncIO
            SmsIngest.ingest(
                app,
                // ⚠ **Every part, not just parts[0].** Alerts run past 160 characters, so they
                // arrive split. The first part alone would usually still match a shape while
                // losing the fee, the balance or the transaction id at the end of the text.
                parts.joinToString("") { it.messageBody.orEmpty() },
                // Sacred Rule 5: Android's own timestamp, never the message text. The network's
                // send time, except for a sender whose network clock is measured wrong (Telecel's
                // runs two whole hours behind, PLAN W2-4): then corrected against now, the instant
                // the inbox stores as `date`, so the sweep and this route agree.
                SmsInbox.timeFor(sender, parts[0].timestampMillis, receivedAt),
                source = "live",
                // The live route is the only one that prompts — see SmsIngest.ingest.
                promptForCategory = true,
                sender = sender,
                simId = simId,
            )
        }
    }
}
