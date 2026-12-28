package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction

// Who was paid, added up per name.

/**
 * One person or shop over a period (R3): "how much went to SportyBet", the question the
 * research kept finding.
 *
 * Names are grouped by [payeeKey], so "KFC OSU" and "KFC  OSU " are one payee. They are NOT
 * merged any further: "KFC OSU" and "KFC ACCRA MALL" stay two, because guessing that two
 * names are one business is a guess, and a total built on a guess is the thing this app does
 * not show.
 */
data class PayeeTotal(
    /** As the sender wrote it most recently, shown the way [RowFacts.name] shows it. */
    val name: String,
    val key: String,
    /** Everything that left for them, fees and tax included — the same rule as the headline. */
    val moneyOut: Long,
    val payments: Int,
    /** Anything they sent back in the same period. Usually zero. */
    val moneyIn: Long = 0L,
)

/** How two counterparty names are judged to be the same: case and spacing only. */
fun payeeKey(name: String): String = name.trim().replace(WHITESPACE, " ").uppercase()

private val WHITESPACE = Regex("""\s+""")

/** Who the money went to, biggest first. Blank names (unreadable messages) are left out. */
internal fun payeesOf(rows: List<TransactionEntity>): List<PayeeTotal> = rows
    .filter { it.counterparty.isNotBlank() }
    .groupBy { payeeKey(it.counterparty) }
    .mapNotNull { (key, list) ->
        val outs = list.filter { it.direction == Direction.OUT }
        if (outs.isEmpty()) return@mapNotNull null
        PayeeTotal(
            name = RowFacts.name(list.maxBy { it.occurredAt }.counterparty),
            key = key,
            moneyOut = outs.sumOf { it.outflow() },
            payments = outs.size,
            moneyIn = list.filter { it.direction == Direction.IN }.sumOf { it.inflow() },
        )
    }
    // Ties broken by name so the order never shuffles between two looks at the same month.
    .sortedWith(compareByDescending<PayeeTotal> { it.moneyOut }.thenBy { it.key })
