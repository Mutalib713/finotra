package gh.mutalib.sika.accounts

import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.Wallet

/**
 * **"Find my accounts" — the engine (PLAN W2-7).** Its screens are in `ui/accounts`.
 *
 * In plain words: it goes through the texts on the phone once, groups them by who sent them, and
 * counts how many from each sender look like money moving. A sender with money texts is offered
 * to him with one of three labels:
 *  - **Ready** — one of the four Sika has a hand-written reader for (MTN, Telecel, GCB, CalBank).
 *  - **Auto-read** — clearly sends money texts, but nobody wrote a reader for it: the automatic
 *    reader would read it, and its readings stay guesses until the balance chain agrees.
 *  - **Identify** — Sika can't tell what it is: too few money-looking texts, a name that could be
 *    anyone (`INFO`, `ALERT`, a bare number), or money texts drowned in other messages. He says
 *    what it is, or leaves it.
 *
 * ⚠ **Sacred Rule 2: the scan reads, it does not keep.** Bodies are looked at in memory to be
 * counted and then dropped; only a sender's name and its counts are ever stored, and only when he
 * saves his choices ([save]). A text from a sender he does not tick is never stored, never read
 * again. Messages from people (a phone number as the sender) are skipped without their words
 * being looked at at all.
 *
 * ⚠ **What it cannot do:** it can't know a sender it has never seen. A bank that has not texted
 * this phone yet does not appear until it does and he scans again. And the count is a guess at
 * "possible transaction messages", not a promise: the automatic reader may still set some aside.
 *
 * Pure Kotlin. The inbox query lives in `AccountScan`.
 */
object FindAccounts {

    enum class Status { READY, AUTO_READ, IDENTIFY }

    /** What he can say an Identify sender is. */
    enum class Kind { MOBILE_MONEY, BANK, PAYMENT_APP, OTHER }

    /** One sender, as the scan saw it. */
    data class Found(
        val address: String,
        val key: String,
        val total: Int,
        val possible: Int,
        val status: Status,
        /** Why it got [status], in plain words, for the screen. */
        val why: String,
        /** Never seen by an earlier scan he saved. */
        val isNew: Boolean,
        /** How many more possible money texts than at the last saved scan (0 for a new sender). */
        val newPossible: Int,
        /** Ticked when the screen opens: his earlier choice, else Ready and Auto-read on, Identify off. */
        val ticked: Boolean,
        /** PLAN A2: which of the sender's accounts this is, when its texts come in on several SIMs. */
        val line: ScanLine? = null,
    ) {
        /** The sender's own key: [key] without the account's number. */
        val senderKey: String get() = keyOf(address)
    }

    data class Report(
        val found: List<Found>,
        /** Texts from people (a phone number as sender), skipped unread. */
        val skippedPeople: Int,
        /** Senders with texts but nothing money-like: not offered. */
        val skippedSenders: Int,
        /**
         * Those senders themselves, for "Add one by hand" only: he may know an account by a sender
         * Sika saw no money in. Held in memory while the screen is open; never stored unless he
         * picks one.
         */
        val others: List<Found> = emptyList(),
    ) {
        val newSenders: List<Found> get() = found.filter { it.isNew }
    }

    /** Running totals while a scan goes on, for the screen that shows it. */
    data class Counts(val checked: Int = 0, val money: Int = 0, val accounts: Int = 0)

    /** A sender's identity everywhere: outer spaces off, capitals ignored. */
    fun keyOf(address: String): String = address.trim().lowercase()

    /**
     * A person, not a business: the sender is a phone number. Short codes (`4040`) are not
     * people; they are counted like any sender and shown as Identify.
     */
    fun isPerson(address: String): Boolean = PHONE.matches(address.trim())

    /**
     * Groups [texts] (address to body) by sender and counts. [known] is what earlier scans he saved
     * recorded, by [keyOf]. Bodies are only looked at here, never returned. [onCount] hears the
     * running totals after every text.
     */
    fun scan(
        texts: Sequence<Pair<String, String>>,
        known: Map<String, SenderEntity> = emptyMap(),
        onCount: (Counts) -> Unit = {},
    ): Report {
        class Tally(val address: String) { var total = 0; var possible = 0; var withBalance = 0 }
        val tallies = LinkedHashMap<String, Tally>()
        var people = 0
        var counts = Counts()
        for ((address, body) in texts) {
            if (address.isBlank()) continue
            if (isPerson(address)) { people++; continue }
            val t = tallies.getOrPut(keyOf(address)) { Tally(address.trim()) }
            t.total++
            val money = looksLikeMoney(address, body)
            if (money) t.possible++
            if (money && AutoReader.statesBalance(body)) t.withBalance++
            // The same rule as `offered` below: a built-in sender counts from its first text, any
            // other from its first money text.
            val newAccount = if (Wallet.forSender(address) != null) t.total == 1 else money && t.possible == 1
            counts = Counts(
                checked = counts.checked + 1,
                money = counts.money + if (money) 1 else 0,
                accounts = counts.accounts + if (newAccount) 1 else 0,
            )
            onCount(counts)
        }
        val found = tallies.map { (key, t) ->
            val (status, why) = statusOf(t.address, t.total, t.possible, t.withBalance)
            val before = known[key]
            Found(
                address = t.address,
                key = key,
                total = t.total,
                possible = t.possible,
                status = status,
                why = why,
                isNew = before == null,
                newPossible = if (before == null) 0 else (t.possible - before.possible).coerceAtLeast(0),
                ticked = before?.ticked ?: (status != Status.IDENTIFY),
            )
        }
        val offered = found.filter { it.possible > 0 || (it.status == Status.READY && it.total > 0) }
        return Report(
            found = offered.sortedWith(compareBy<Found> { it.status.ordinal }.thenByDescending { it.possible }.thenBy { it.key }),
            skippedPeople = people,
            skippedSenders = found.size - offered.size,
            others = found - offered.toSet(),
        )
    }

    /**
     * The money-likeness test: for the four, their own reader says whether it is a transaction;
     * for anyone else, the automatic reader's test ([AutoReader.moneyLike]): a cedi amount, a word
     * saying money moved or a balance, and not a code, an advert or a failed transfer.
     */
    fun looksLikeMoney(address: String, body: String): Boolean =
        if (Wallet.forSender(address) != null) MomoParser.parse(body, address) is ParseResult.Parsed
        else AutoReader.moneyLike(body)

    /**
     * The rule, written down (PLAN W2-7, "Chosen — confirm with him"):
     *  1. one of the four → READY;
     *  2. fewer than [MIN_POSSIBLE] money-looking texts → IDENTIFY (too few to tell);
     *  3. a sender that is only digits (a short code) or a name that could be anyone → IDENTIFY;
     *  4. money texts under a quarter of everything it sent → IDENTIFY (mostly adverts or notices);
     *  5. no money text ever shows a balance → IDENTIFY. That is a shop's or payment app's receipt,
     *     not an account: the wallet or bank that paid texts about the same money, so reading both
     *     would count it twice. He can still tick it if he knows better;
     *  6. otherwise → AUTO_READ.
     */
    fun statusOf(address: String, total: Int, possible: Int, withBalance: Int): Pair<Status, String> = when {
        Wallet.forSender(address) != null -> Status.READY to "Finotra has its own reader for this sender."
        possible < MIN_POSSIBLE -> Status.IDENTIFY to "Only $possible text${if (possible == 1) "" else "s"} looked like money — too few to tell."
        address.trim().all { it.isDigit() || it == '+' } -> Status.IDENTIFY to "A number, not a name: Finotra can't tell who this is."
        keyOf(address).replace(Regex("""[^a-z]"""), "") in GENERIC -> Status.IDENTIFY to "The name could be anyone."
        possible * 4 < total -> Status.IDENTIFY to "Most of its texts are not money ($possible of $total looked like money)."
        withBalance == 0 -> Status.IDENTIFY to "Its texts never show a balance, like a shop's receipts. If another account pays there, reading both would count the money twice."
        else -> Status.AUTO_READ to "$possible of its $total texts look like money. Finotra can read them automatically."
    }

    /**
     * What to store when he saves (PLAN W2-7): every offered sender, with his ticks and, for an
     * Identify sender, what he said it is. A sender stored before and not in this scan is kept as
     * it was. The four built-in senders start ticked and can be unticked like any other (2026-12-23).
     *
     * @param ticks his choice per [Found.key]; a key missing from it keeps [Found.ticked].
     * @param identified what he said a sender is: its kind, its name, or both.
     *
     * A sender split in several accounts is one row here all the same, read while any of them is ticked. Which
     * of them, and their names, are [SimSplit.lines].
     */
    fun save(
        report: Report,
        known: Map<String, SenderEntity>,
        now: Long,
        ticks: Map<String, Boolean> = emptyMap(),
        identified: Map<String, Pair<Kind?, String?>> = emptyMap(),
    ): List<SenderEntity> = report.found.groupBy { it.senderKey }.map { (key, accounts) ->
        val f = accounts.first()
        val before = known[key]
        val said = identified[f.key].takeIf { f.line == null }
        SenderEntity(
            key = key,
            address = f.address,
            status = f.status.name,
            possible = accounts.sumOf { it.possible },
            total = accounts.sumOf { it.total },
            ticked = accounts.any { ticks[it.key] ?: it.ticked },
            kind = said?.first?.name ?: before?.kind,
            displayName = said?.second?.trim()?.takeIf { it.isNotEmpty() } ?: before?.displayName,
            firstSeenAt = before?.firstSeenAt ?: now,
            lastScanAt = now,
        )
    }

    /**
     * PLAN W2-7, "Add one by hand": the one sender he picked, ticked, with the name and kind he
     * typed. Nothing else from the scan is stored, so the next scan still offers the rest as new.
     */
    fun saveByHand(picked: Found, kind: Kind, name: String, known: SenderEntity?, now: Long): SenderEntity =
        SenderEntity(
            key = picked.key,
            address = picked.address,
            status = picked.status.name,
            possible = picked.possible,
            total = picked.total,
            ticked = true,
            kind = kind.name,
            displayName = name.trim().takeIf { it.isNotEmpty() },
            firstSeenAt = known?.firstSeenAt ?: now,
            lastScanAt = now,
        )

    /** A built-in sender no scan has stored yet, as "Your accounts" lists it: read, under its own name. */
    fun builtIn(address: String): SenderEntity = SenderEntity(
        key = keyOf(address), address = address, status = Status.READY.name, possible = 0, total = 0,
        ticked = true, kind = null, displayName = null, firstSeenAt = 0, lastScanAt = 0,
    )

    /** Below this many money-looking texts, a sender is Identify: too little to go on. */
    const val MIN_POSSIBLE = 3

    /** Names that say nothing about who is sending (letters only, lower case). */
    private val GENERIC = setOf(
        "info", "alert", "alerts", "notice", "notify", "sms", "message", "msg", "update", "updates",
        "service", "services", "verify", "bank", "payment", "pay", "money", "wallet",
        "otp", "auth", "account", "txn", "transaction", "noreply", "system",
    )

    /** A phone number: an optional +, then at least eight digits. */
    private val PHONE = Regex("""\+?\d{8,}""")
}
