package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.accountBalance
import gh.mutalib.sika.parser.Wallet

/**
 * Which account the screens are showing (PLAN W2-6, his pick 2026-12-19: "A, tap the heading").
 *
 * In plain words: Sika now reads several wallets (MTN, Telecel, two GCB accounts, CalBank) plus
 * the cash he types. Home, Activity and Report can show all of them together ("All accounts") or
 * one at a time. This is that choice, in one value every screen reads, so the three can never be
 * showing different accounts without saying so.
 *
 * ⚠ **One account is one balance chain** ([Reconciler.chainOf]), not one wallet. His two GCB
 * accounts each keep their own balance, so each is its own choice; a wallet with one account
 * (MTN, Telecel) is just the wallet.
 *
 * Pure, like [summarise]: `AccountsTest` checks every rule on the JVM.
 */
sealed interface AccountChoice {

    /** What is saved, so the last choice survives a restart. Never shown. */
    val key: String

    /** Whether a ledger row belongs to this choice. */
    fun includes(row: TransactionEntity): Boolean

    /** Whether the cash he typed belongs to this choice. */
    val includesCash: Boolean

    /** Everything together. Home opens here (his decision, 2026-12-18). */
    data object All : AccountChoice {
        override val key = "ALL"
        override fun includes(row: TransactionEntity) = true
        override val includesCash = true
    }

    /** Physical cash only: what he typed by hand. */
    data object Cash : AccountChoice {
        override val key = "CASH"
        override fun includes(row: TransactionEntity) = false
        override val includesCash = true
    }

    /**
     * One wallet's account. [account] is set for a bank (and for an unknown sender whose texts
     * name one); [sender] only for [Wallet.OTHER], where the sender is what names the wallet.
     * [line] is which of the sender's accounts it is (PLAN A2), 0 for the first or only one.
     */
    data class One(
        val wallet: Wallet,
        val account: String? = null,
        val sender: String? = null,
        val line: Int = 0,
    ) : AccountChoice {
        override val key: String =
            listOf("ONE" + Reconciler.lineSuffix(line), wallet.name, account.orEmpty(), sender.orEmpty()).joinToString(SEP)

        /** The key before a sender's accounts are told apart, as [Reconciler.senderChainOf] gives it. */
        val senderChain: String = when (wallet) {
            Wallet.OTHER -> "OTHER:" + sender.orEmpty().trim().lowercase() + ":" + account.orEmpty()
            else -> wallet.name + if (wallet.isBank) ":" + account.orEmpty() else ""
        }

        /** The same key [Reconciler.chainOf] gives this account's rows. */
        val chain: String = senderChain + Reconciler.lineSuffix(line)

        override fun includes(row: TransactionEntity) = Reconciler.chainOf(row) == chain
        override val includesCash = false

        // One account is one [chain]. A sender whose texts change capitals ("PayApp", "PAYAPP")
        // would otherwise look like two choices, and the saved one would lose its balance.
        override fun equals(other: Any?) = other is One && other.chain == chain
        override fun hashCode() = chain.hashCode()
    }

    companion object {
        private const val SEP = "|"

        /**
         * The saved key back into a choice. Nothing saved, or anything unreadable (a key from a
         * future build, a wallet name that no longer exists), opens on All — the screen he
         * picked as the default, and never a made-up account.
         */
        fun fromKey(key: String?): AccountChoice {
            if (key.isNullOrBlank()) return All
            if (key == All.key) return All
            if (key == Cash.key) return Cash
            val parts = key.split(SEP, limit = 4)
            val line = if (parts[0] == "ONE") 0 else parts[0].removePrefix("ONE#").toIntOrNull()
            if (parts.size != 4 || line == null) return All
            val wallet = runCatching { Wallet.valueOf(parts[1]) }.getOrNull() ?: return All
            return One(wallet, parts[2].ifEmpty { null }, parts[3].ifEmpty { null }, line)
        }

        /** The account a row belongs to. */
        fun of(row: TransactionEntity): One = when (row.wallet) {
            Wallet.OTHER -> One(Wallet.OTHER, row.account, row.sender?.trim(), row.line)
            else -> One(row.wallet, row.account.takeIf { row.wallet.isBank }, line = row.line)
        }
    }
}

/**
 * Remembers the choice between launches. The two functions are SharedPreferences in the app and
 * a map in `AccountsTest`, so the saving rule is tested without a phone.
 */
class AccountChoiceStore(private val read: () -> String?, private val write: (String) -> Unit) {
    fun load(): AccountChoice = AccountChoice.fromKey(read())
    fun save(choice: AccountChoice) = write(choice.key)
}

/** The sheet's groups, in his mockup's order. */
enum class AccountGroup(val title: String) {
    MOBILE_MONEY("Mobile money"),
    BANKS("Banks"),
    PAYMENT_APPS("Payment apps"),
    OTHER("Other senders"),
    CASH("Cash"),
}

/**
 * One account as Home's cards and the switcher sheet show it.
 *
 * @param balance the newest balance the sender printed for it (cash: what he has now by his own
 * typing). Null = "Not available": nothing printed one, and Sika never makes one up.
 * @param tracked false only for cash he has never typed anything into. It is still offered in
 * the sheet, but it is not "an account with no balance" on Home.
 */
data class AccountCard(
    val choice: AccountChoice,
    val name: String,
    val ending: String?,
    val balance: Long?,
    val group: AccountGroup,
    val tracked: Boolean = true,
)

/** "Left now" over the accounts in a choice: the known balances added up, and which are unknown. */
data class LeftNow(
    /** Null when not one included account has a known balance. */
    val total: Long?,
    /** The accounts whose balance is not available, so the screen can say which. */
    val missing: List<AccountCard>,
)

/** The rows and the cash a choice shows: what Home, Activity and Report then fold. */
data class AccountView(val rows: List<TransactionEntity>, val cash: CashBook)

object Accounts {

    /** "All accounts", "MTN MoMo", "GCB Bank", "Physical cash", or his own name for an account. */
    fun name(choice: AccountChoice): String = when (choice) {
        AccountChoice.All -> "All accounts"
        AccountChoice.Cash -> "Physical cash"
        is AccountChoice.One -> AccountNames.ofLine(choice.senderChain, choice.line, senderName(choice))
    }

    /** The sender's name, whichever of its accounts [choice] is: "MTN MoMo", "GCB Bank", or what he calls it. */
    fun senderName(choice: AccountChoice.One): String =
        if (choice.wallet == Wallet.OTHER) otherName(choice)
        else AccountNames.of(choice.wallet.sender)?.name ?: choice.wallet.title

    /**
     * A sender he added: his name for it (PLAN W2-7), else its own spelling. Last digits he typed
     * by hand are part of his name; when the texts print the account number too, theirs is shown
     * and his is dropped, so it is never said twice.
     */
    private fun otherName(choice: AccountChoice.One): String {
        val his = AccountNames.of(choice.sender)?.name
            ?.let { if (ending(choice) != null) it.replace(TYPED_ENDING, "") else it }
        return his ?: choice.sender?.trim()?.ifEmpty { null } ?: Wallet.OTHER.title
    }

    private val TYPED_ENDING = Regex(""" ending \d{3,4}$""")

    /**
     * The last digits of a masked account the texts print — `XXXX1234` → `1234`, CalBank's
     * `100*******123` → `123`. At most four. Null when the texts name no account (MTN and Telecel
     * never print his own number: PLAN W2 "Not possible as drawn").
     */
    fun ending(choice: AccountChoice): String? {
        val account = (choice as? AccountChoice.One)?.account ?: return null
        return Regex("""(\d{1,4})\s*$""").find(account)?.groupValues?.get(1)
    }

    /** One line: "GCB Bank ending 1234", "All accounts". */
    fun label(choice: AccountChoice): String =
        name(choice) + (ending(choice)?.let { " ending $it" } ?: "")

    /** A sender with nothing in the ledger yet, by its spelling on the texts. */
    fun senderNameOf(address: String): String =
        AccountNames.of(address)?.name ?: Wallet.forSender(address)?.title ?: address

    /** The short name for a sentence: "MTN", "Telecel", "GCB", an unknown sender's name, or one of several accounts. */
    fun short(choice: AccountChoice.One): String =
        if (choice.wallet == Wallet.OTHER || choice.isOneOfSeveral) name(choice) else choice.wallet.short

    fun short(row: TransactionEntity): String = short(AccountChoice.of(row))

    /** Who sends the texts, whichever of its accounts [row] is on: "MTN". */
    fun sentBy(row: TransactionEntity): String = sentBy(AccountChoice.of(row))

    fun sentBy(choice: AccountChoice.One): String =
        if (choice.wallet == Wallet.OTHER) senderName(choice) else choice.wallet.short

    /** "MTN", or "MTN (Shop line)" when it matters which of its accounts a text is missing from. */
    fun sentTo(row: TransactionEntity): String = sentBy(row) +
        if (AccountChoice.of(row).isOneOfSeveral) " (${name(AccountChoice.of(row))})" else ""

    private val AccountChoice.One.isOneOfSeveral: Boolean get() = senderChain in AccountNames.lines

    /** Which group of the sheet an account sits in. */
    fun group(choice: AccountChoice): AccountGroup = when (choice) {
        AccountChoice.All, AccountChoice.Cash -> AccountGroup.CASH
        is AccountChoice.One -> when {
            // Where he said it belongs, once he has said (PLAN W2-7).
            choice.wallet == Wallet.OTHER -> AccountNames.of(choice.sender)?.group ?: AccountGroup.OTHER
            choice.wallet.isBank -> AccountGroup.BANKS
            else -> AccountGroup.MOBILE_MONEY
        }
    }

    /**
     * Every account the ledger has seen, one per balance chain, in wallet order (MTN, Telecel,
     * GCB's accounts, CalBank, other senders), then cash.
     *
     * Each balance is the newest the sender printed for that account, at any date: "left now",
     * not "left at the end of the month". A greyed GCB debit printed a real balance, so it is read
     * here like any other row.
     *
     * @param cashOffered false in demo mode, where his real cash must not appear beside made-up rows.
     */
    fun cards(
        rows: List<TransactionEntity>,
        cash: CashBook,
        cashOffered: Boolean = true,
        /** Balances as they stood just before this instant (a report's end); null means now. */
        beforeMillis: Long? = null,
    ): List<AccountCard> {
        val wallets = rows.filter { it.parsedOk && (beforeMillis == null || it.occurredAt < beforeMillis) }
            .groupBy { Reconciler.chainOf(it) }
            .values
            .map { chain ->
                val choice = AccountChoice.of(chain.first())
                val newest = chain.filter { it.accountBalance != null }
                    .maxWithOrNull(compareBy({ it.occurredAt }, { it.id }))
                AccountCard(choice, name(choice), ending(choice), newest?.accountBalance, group(choice))
            }
            .sortedWith(
                compareBy<AccountCard>({ (it.choice as AccountChoice.One).wallet.ordinal })
                    .thenBy { (it.choice as AccountChoice.One).sender.orEmpty().lowercase() }
                    .thenBy { (it.choice as AccountChoice.One).account.orEmpty() }
                    .thenBy { (it.choice as AccountChoice.One).line },
            )
        if (!cashOffered) return wallets
        return wallets + AccountCard(
            AccountChoice.Cash, name(AccountChoice.Cash), null,
            if (beforeMillis == null) cash.leftNow else cash.leftBefore(beforeMillis),
            AccountGroup.CASH, tracked = cash.inUse,
        )
    }

    /**
     * What was left in [choice] when a period ended ([beforeMillis]), by the same rule as
     * [leftNow]: each account's newest printed balance before then, added up; unknown ones named.
     * The report uses it, so its balance follows the chosen account instead of being MTN's alone.
     */
    fun leftAt(rows: List<TransactionEntity>, cash: CashBook, choice: AccountChoice, beforeMillis: Long): LeftNow =
        leftNow(cards(rows, cash, beforeMillis = beforeMillis), choice)

    /**
     * "Left now" for a choice: every included account's balance added up where it is known.
     *
     * ⚠ **Never a made-up number.** An account with no printed balance adds nothing and is named
     * in [LeftNow.missing], so the screen can say "Not available" for it rather than pass a part
     * for the whole. Cash he never typed is left out of All entirely (it is not a missing balance,
     * it is an unused pocket).
     */
    fun leftNow(cards: List<AccountCard>, choice: AccountChoice): LeftNow {
        val mine = cards.filter { card ->
            when (choice) {
                AccountChoice.All -> card.tracked
                else -> card.choice == choice
            }
        }
        val known = mine.mapNotNull { it.balance }
        return LeftNow(known.takeIf { it.isNotEmpty() }?.sum(), mine.filter { it.balance == null })
    }

    /** The rows and cash a choice shows. */
    fun view(rows: List<TransactionEntity>, cash: CashBook, choice: AccountChoice): AccountView = AccountView(
        rows = if (choice == AccountChoice.All) rows else rows.filter { choice.includes(it) },
        cash = if (choice.includesCash) cash else CashBook.EMPTY,
    )
}
