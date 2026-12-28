package gh.mutalib.sika.accounts

import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Kind
import gh.mutalib.sika.accounts.FindAccounts.Report
import gh.mutalib.sika.accounts.FindAccounts.Status

/**
 * What the "Find my accounts" screens show and save, worked out here so it can be tested without
 * a phone (PLAN W2-7). The scan itself is [FindAccounts]; the screens are `ui/accounts`.
 */
object FindFlow {

    enum class Step {
        /** What it does and what it looks at, before anything is looked at. */
        INTRO,
        SCANNING,
        RESULTS,
        /** No sender on this phone has money-looking texts. */
        NOTHING,
        /** A second scan found no sender he has not already been shown. */
        NOTHING_NEW,
        /** SMS access is off. */
        NO_ACCESS,
        FAILED,
        /** Add one by hand: the form. */
        MANUAL,
        SAVING,
        DONE,
    }

    /** What he said an account is: a kind, and a name or null for the sender's own. */
    data class Said(val kind: Kind, val name: String?)

    data class Group(val status: Status, val rows: List<Found>)

    /** A sender whose texts are now read, and what reading them brought in. */
    data class Added(
        val name: String,
        /** Its transactions in the ledger now. */
        val transactions: Int,
        /** Its texts Sika could not read, waiting under "Messages Sika couldn't read". */
        val unread: Int,
    )

    data class Done(
        val added: List<Added>,
        /** The choices were saved but reading the texts failed; the next launch reads them. */
        val readLater: Boolean = false,
    )

    /** Some earlier scan was saved: only what is new is shown (PLAN W2, "Discover"). */
    fun isRescan(report: Report): Boolean = report.found.any { !it.isNew }

    /** The senders on the results screen: all of them the first time, only the new ones after. */
    fun shown(report: Report): List<Found> = if (isRescan(report)) report.newSenders else report.found

    /** The report with every sender counted as new, so setup lists all of them. */
    fun allNew(report: Report): Report = report.copy(found = report.found.map { it.copy(isNew = true) })

    fun afterScan(report: Report): Step = when {
        report.found.isEmpty() -> Step.NOTHING
        shown(report).isEmpty() -> Step.NOTHING_NEW
        else -> Step.RESULTS
    }

    /** Ready, then Auto-read, then Identify; a group with nothing in it is left out. */
    fun groups(report: Report): List<Group> = Status.entries.mapNotNull { status ->
        shown(report).filter { it.status == status }.takeIf { it.isNotEmpty() }?.let { Group(status, it) }
    }

    /** The box as drawn. */
    fun ticked(found: Found, ticks: Map<String, Boolean>): Boolean = ticks[found.key] ?: found.ticked

    /** Everything ticked on the results screen, the built-in four included: what setup connects. */
    fun chosen(report: Report, ticks: Map<String, Boolean>): List<Found> = shown(report).filter { ticked(it, ticks) }

    /**
     * What Save would START reading. The built-in four are left out, because outside setup they
     * are being read already.
     */
    fun toAdd(report: Report, ticks: Map<String, Boolean>): List<Found> =
        chosen(report, ticks).filter { it.status != Status.READY }

    /** "12 texts look like money, of 40". Never claimed as all valid: the reader may set some aside. */
    fun counts(found: Found): String {
        val texts = if (found.total == 1) "1 text" else "${found.total} texts"
        return when (found.possible) {
            0 -> "$texts, none look like money"
            found.total -> if (found.total == 1) "1 text, looks like money" else "$texts, all look like money"
            1 -> "1 of $texts looks like money"
            else -> "${found.possible} of $texts look like money"
        }
    }

    /** What a sender is called on screen: his name for it, else the wallet's, else its own spelling. */
    fun name(found: Found, typed: String?, said: Said?): String =
        typed?.trim()?.ifEmpty { null } ?: said?.name ?: SimSplit.plainName(found)

    /** The names on screen for [Status], exactly as PLAN W2 words them. */
    fun title(status: Status): String = when (status) {
        Status.READY -> "Ready"
        Status.AUTO_READ -> "Auto-read"
        Status.IDENTIFY -> "Identify"
    }

    /** What that name means for him, in one line under it (he asked for these, 2026-12-23). */
    fun note(status: Status): String = when (status) {
        Status.READY -> "Finotra already knows how these write their texts."
        Status.AUTO_READ -> "New to Finotra. It works these out by itself and marks each one Guessed until the balance agrees."
        Status.IDENTIFY -> "Finotra isn’t sure what these are. Tell it, and it will read them too."
    }

    fun title(kind: Kind): String = when (kind) {
        Kind.MOBILE_MONEY -> "Mobile money"
        Kind.BANK -> "Bank"
        Kind.PAYMENT_APP -> "Payment app"
        Kind.OTHER -> "Other"
    }

    /**
     * What he picked for an Identify sender, or null while he has said nothing: a kind, or only a
     * name (PLAN: "Mobile money / Bank / Payment app / Other, **or** type a name").
     */
    fun said(kind: Kind?, name: String): Said? {
        val clean = name.trim().takeIf { it.isNotEmpty() }
        return when {
            kind != null -> Said(kind, clean)
            clean != null -> Said(Kind.OTHER, clean)
            else -> null
        }
    }

    /** What to store about each sender: what he said it is, and the name he typed over it. */
    fun identified(said: Map<String, Said>, names: Map<String, String>): Map<String, Pair<Kind?, String?>> =
        (said.keys + names.keys).associateWith { key ->
            said[key]?.kind to (names[key]?.trim()?.ifEmpty { null } ?: said[key]?.name)
        }

    // ---- add one by hand ----------------------------------------------------------------------

    /** The senders offered on the hand form: everything on the phone Sika doesn't read yet. */
    fun candidates(report: Report): List<Found> = (report.found + report.others)
        .filter { it.status != Status.READY && !(it.ticked && !it.isNew) }
        .sortedWith(compareByDescending<Found> { it.possible }.thenByDescending { it.total }.thenBy { it.key })

    /** Why the form can't be saved yet, in words, or null when it can. */
    fun manualProblem(kind: Kind?, name: String, digits: String, sender: Found?): String? = when {
        kind == null -> "Pick what kind of account it is"
        name.isBlank() -> "Give it a name"
        digits.isNotEmpty() && digits.length < 3 -> "Type 3 or 4 digits, or none"
        sender == null -> "Pick who sends its texts"
        else -> null
    }

    /**
     * His name for the account, with the last digits he typed on the end.
     *
     * ⚠ The digits are kept in the name because Sika has nowhere else to put them: the ledger's
     * account number comes from the texts, and these are his word, not the sender's.
     */
    fun manualName(name: String, digits: String): String =
        name.trim() + if (digits.isEmpty()) "" else " ending $digits"
}
