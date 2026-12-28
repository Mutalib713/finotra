package gh.mutalib.sika.sms

import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.TemplateLearner
import gh.mutalib.sika.parser.Wallet

/**
 * What a reading needs to know beyond the text itself: which extra senders he ticked in "Find my
 * accounts" (PLAN W2-7), which senders he left unticked, and which wordings he taught (PLAN
 * W2-8). Loaded once per sweep.
 */
data class ReadGate(
    val ticked: Collection<String> = emptyList(),
    val templates: List<TemplateEntity> = emptyList(),
    /** Unticked senders. This is what lets him switch off MTN or Telecel; with no choice saved they are read. */
    val off: Collection<String> = emptyList(),
    /** PLAN A2: by sender, the SIMs of the accounts he left out when one sender has several. */
    val offSims: Map<String, Set<Int>> = emptyMap(),
) {
    /**
     * Sacred Rule 2: built-in or ticked, and not switched off. ⚠ A text that says no SIM is read, because
     * nothing but its words could tell which account it is on.
     */
    fun approves(address: String?, simId: Int? = null): Boolean =
        ApprovedSenders.isApproved(address, ticked, off) &&
            (simId == null || simId !in offSims[SmsReader.senderKey(address.orEmpty())].orEmpty())

    companion object {
        /** The built-in four only: what every route used before PLAN W2-7. */
        val BUILT_IN_ONLY = ReadGate()

        suspend fun load(db: SikaDatabase): ReadGate {
            // His names for the senders he added, in place before anything read now is named in a
            // notification or on the widget (PLAN W2-7).
            val senders = db.senders().all()
            val lines = db.lines().all()
            gh.mutalib.sika.ledger.AccountNames.set(senders, lines)
            val (on, off) = senders.partition { it.ticked }
            return ReadGate(on.map { it.address }, db.templates().enabled(), off.map { it.address }, offSims(lines))
        }

        /** A SIM two of a sender's accounts share is never off: its texts can't be told apart unopened. */
        fun offSims(lines: List<LineEntity>): Map<String, Set<Int>> = lines.groupBy { it.senderKey }
            .mapValues { (_, of) ->
                val (on, off) = of.partition { it.ticked }
                off.flatMap { it.sims }.toSet() - on.flatMap { it.sims }.toSet()
            }
    }
}

/**
 * **Which reader reads a text — one function, every route** (PLAN W2-8).
 *
 * In plain words, in order:
 *  1. A sender he has not ticked, or has switched off: not read at all (Sacred Rule 2).
 *  2. MTN, Telecel, GCB or CalBank: their own hand-written reader, and nothing else. A learned
 *     wording can never override one (PLAN W2-8: hand-written readers win).
 *  3. A ticked sender with a wording he taught that fits this text: that wording.
 *  4. Otherwise the automatic reader, whose reading is a guess until the balance chain agrees.
 *
 * The live receiver, the inbox sweep, the review queue's re-read and the set-aside list all
 * call this, so they can never disagree about how a text is read.
 */
object SmsReader {

    /** How a sender is matched everywhere: outer spaces off, capitals ignored. */
    fun senderKey(address: String): String = address.trim().lowercase()

    fun read(body: String, sender: String, receivedAt: Long, gate: ReadGate): ParseResult {
        if (!gate.approves(sender)) {
            return ParseResult.NotATransaction("Not from an approved sender (Sacred Rule 2).")
        }
        if (Wallet.forSender(sender) != null) return MomoParser.parse(body, sender)
        val key = senderKey(sender)
        for (t in gate.templates) {
            if (!t.enabled || t.senderKey != key) continue
            val reading = TemplateLearner.read(t.spec(), body) ?: continue
            return ParseResult.Parsed(AutoReader.toParsed(reading, body, receivedAt, Shape.AUTO_TEMPLATE))
        }
        return AutoReader.read(body, receivedAt)
    }
}
