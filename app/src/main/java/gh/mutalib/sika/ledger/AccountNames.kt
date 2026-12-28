package gh.mutalib.sika.ledger

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.ledger.LineSorter.split

/**
 * The names he gave the senders Sika reads, for every place that names an account (PLAN W2-7).
 *
 * In plain words: a payment app may send its texts as `PAYAPPGH`, and he calls it "Pay App". The
 * ledger row keeps the sender's own spelling, because that is the fact; this is the lookup from
 * that spelling to his name. The heading, cards, rows, report, exports, notifications and widget
 * all ask [Accounts.name], and that asks here, so a rename reaches every one of them at once.
 *
 * Held in memory and filled from the `senders` table: by the screens as the table changes, and by
 * [gh.mutalib.sika.sms.ReadGate] before any text is read, so a notification posted while the app
 * is closed has the names too. Compose state, so a screen that has drawn a name redraws it.
 *
 * The built-in four can be renamed too (since 2026-12-23). ⚠ One sender can hold two GCB accounts,
 * so his name for GCB names both, exactly as "GCB Bank" did; the last digits still tell them apart.
 */
object AccountNames {

    data class Named(val name: String?, val group: AccountGroup)

    private var known: Map<String, Named> by mutableStateOf(emptyMap())

    /** PLAN A2: the accounts of a sender that has several, by chain. Empty for everyone else. */
    var lines: Map<String, List<LineEntity>> by mutableStateOf(emptyMap())
        private set

    fun set(senders: List<SenderEntity>, lines: List<LineEntity>) {
        val next = senders.associate { it.key to Named(it.displayName?.trim()?.ifEmpty { null }, groupOf(it.kind)) }
        if (next != known) known = next
        setLines(lines)
    }

    fun setLines(all: List<LineEntity>) {
        val next = all.groupBy { it.chain }.mapValues { it.value.split() }.filterValues { it.size > 1 }
        if (next != lines) lines = next
    }

    /**
     * What one of a sender's accounts is called: his name for it, else [sender]'s name, with a number from the
     * second on ("MTN MoMo", "MTN MoMo 2").
     */
    fun ofLine(chain: String, line: Int, sender: String): String {
        val mine = lines[chain] ?: return sender
        val at = mine.indexOfFirst { it.line == line }
        if (at < 0) return sender
        return mine[at].name ?: plainName(sender, at)
    }

    /** "MTN MoMo", "MTN MoMo 2": [place] counts the sender's accounts from 0. */
    fun plainName(sender: String, place: Int): String = if (place == 0) sender else "$sender ${place + 1}"

    fun of(sender: String?): Named? = sender?.let { known[FindAccounts.keyOf(it)] }

    /** Where the switcher lists it: what he said it is, else "Other senders". */
    fun groupOf(kind: String?): AccountGroup = when (kind) {
        FindAccounts.Kind.MOBILE_MONEY.name -> AccountGroup.MOBILE_MONEY
        FindAccounts.Kind.BANK.name -> AccountGroup.BANKS
        FindAccounts.Kind.PAYMENT_APP.name -> AccountGroup.PAYMENT_APPS
        else -> AccountGroup.OTHER
    }
}
