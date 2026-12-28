package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.LineState
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.accountBalance
import gh.mutalib.sika.ledger.LineSorter.split

/** One of a sender's accounts, as Home's card, the naming sheet, the switcher and Settings show it (PLAN A2). */
data class SenderAccount(
    val line: Int,
    /** What it is called now: his name, or "MTN MoMo 2". */
    val name: String,
    /** What it would be called without his name. */
    val plainName: String,
    /** "SIM 1", when it has a SIM the sender's other accounts don't use. */
    val sim: String?,
    val balance: Long?,
    val last: TransactionEntity?,
    val transactions: Int,
    val ticked: Boolean,
    /** It goes on and off together with another account, because they share a SIM. */
    val tied: Boolean = false,
) {
    val named: Boolean get() = name != plainName
}

/** A sender with several accounts, or one that may have several. */
data class SenderAccounts(
    val chain: String,
    /** "MTN MoMo". */
    val sender: String,
    /** The sender's name on the texts themselves: "MobileMoney". */
    val address: String,
    /** The accounts kept apart now. One, while it is only a question or once he said it is one. */
    val accounts: List<SenderAccount>,
    /** Finotra split it and Home has not been answered. */
    val isNew: Boolean,
    /** Finotra can't tell and asks: the texts changed SIM, or one SIM's balance keeps jumping between two amounts. */
    val asks: Boolean,
    /** When the first text on the other SIM came, when that is why it asks. */
    val otherSimSince: Long?,
    /** He said it is one account; that can be taken back. */
    val joined: Boolean,
) {
    val several: Boolean get() = accounts.size > 1

    companion object {
        /** @param simName what the phone calls a set of SIMs ([gh.mutalib.sika.sms.Sims.label]). */
        fun from(
            lines: List<LineEntity>,
            rows: List<TransactionEntity>,
            simName: (Set<Int>) -> String?,
        ): List<SenderAccounts> {
            if (lines.isEmpty()) return emptyList()
            val byChain = rows.filter { it.parsedOk }.groupBy { Reconciler.senderChainOf(it) }
            return lines.groupBy { it.chain }.map { (chain, of) -> one(chain, of, byChain[chain].orEmpty(), simName) }
        }

        private fun one(
            chain: String,
            lines: List<LineEntity>,
            rows: List<TransactionEntity>,
            simName: (Set<Int>) -> String?,
        ): SenderAccounts {
            val split = lines.split()
            val newest = rows.maxWithOrNull(OLDEST_FIRST)
            val address = newest?.sender?.trim() ?: lines.first().senderKey
            val sender = newest?.let { Accounts.senderName(AccountChoice.of(it)) }
                ?: Accounts.senderNameOf(address)
            val asked = lines.filter { it.state == LineState.MAYBE }
            return SenderAccounts(
                chain = chain,
                sender = sender,
                address = address,
                accounts = split.mapIndexed { i, line ->
                    val mine = rows.filter { it.line == line.line }
                    val shared = split.filter { it.line != line.line }.flatMap { it.sims }.toSet()
                    val plain = AccountNames.plainName(sender, i)
                    SenderAccount(
                        line = line.line,
                        name = line.name ?: plain,
                        plainName = plain,
                        sim = (line.sims - shared).takeIf { it.isNotEmpty() }?.let(simName),
                        balance = mine.filter { it.accountBalance != null }.maxWithOrNull(OLDEST_FIRST)?.accountBalance,
                        last = mine.maxWithOrNull(OLDEST_FIRST),
                        transactions = mine.size,
                        ticked = line.ticked,
                        tied = split.any { it.line != line.line && it.sharesSimWith(line) },
                    )
                },
                isNew = lines.any { it.state == LineState.NEW },
                asks = asked.isNotEmpty(),
                otherSimSince = asked.firstOrNull { it.sims != lines.first().sims }
                    ?.let { other -> rows.filter { it.simId in other.sims }.minOfOrNull { it.occurredAt } },
                joined = lines.any { it.state == LineState.JOINED },
            )
        }
    }
}
