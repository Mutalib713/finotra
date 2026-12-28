package gh.mutalib.sika.ui.accounts

import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.parser.Wallet

/** One account on the "Your accounts" screen: a sender, or one of a sender's several (PLAN A2). */
data class AccountLine(
    val sender: SenderEntity,
    /** Its transactions already in the ledger. */
    val transactions: Int,
    val line: Int? = null,
) {
    val key: String get() = sender.key + if (line == null) "" else "#$line"
}

/** "Your accounts": the built-in ones, those he added, and those he left out. */
data class YourAccounts(
    val builtIn: List<AccountLine> = emptyList(),
    val added: List<AccountLine> = emptyList(),
    val notRead: List<AccountLine> = emptyList(),
    /** For the last setup screen: accounts found and ticked, and transactions read. */
    val connected: Int = 0,
    val imported: Int = 0,
)

/** What "Your accounts" calls a sender: his name for it, else the wallet's, else its own spelling. */
internal fun nameOf(sender: SenderEntity): String =
    sender.displayName ?: Wallet.forSender(sender.address)?.title ?: sender.address
