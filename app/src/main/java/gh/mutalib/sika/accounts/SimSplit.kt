package gh.mutalib.sika.accounts

import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Status
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.LineSorter
import gh.mutalib.sika.ledger.LineSorter.split
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.sms.RawSms
import gh.mutalib.sika.sms.ReadGate
import gh.mutalib.sika.sms.SmsReader

/** One of a sender's accounts as a scan saw it, before anything is stored. */
data class ScanLine(
    val chain: String,
    val line: Int,
    val sims: Set<Int>,
    /** 0 for the sender's first account, 1 for the next. */
    val place: Int,
    /** "SIM 1", when the phone knows it. */
    val simName: String?,
)

/**
 * PLAN A2-4: when a sender's texts come in on two SIMs, "We found" shows one row for each account, with its own
 * tick and its own name.
 *
 * In plain words: a split sender becomes several [Found]s, whose keys end in `#1`, `#2`. So the lists, ticks and
 * names work on them as on any other account, and only [FindAccounts.save] and [lines] know they share a sender.
 *
 * ⚠ The texts are sorted in memory by the same rules the ledger uses ([LineSorter]) and then dropped (Sacred
 * Rule 2). Pure Kotlin: `AccountScan` reads the phone.
 */
object SimSplit {

    /** [found] as one row per account, or as it was when [texts] show one account or can't tell. */
    fun split(found: Found, texts: List<RawSms>, inPhone: Set<Int>, simName: (Set<Int>) -> String?): List<Found> {
        // A sender Finotra can't place yet is asked about whole. One known before is already in the ledger.
        if (found.status == Status.IDENTIFY || !found.isNew || texts.mapNotNull { it.simId }.distinct().size < 2) return listOf(found)
        val gate = ReadGate(ticked = listOf(found.address))
        val rows = texts.mapNotNull { sms ->
            val read = SmsReader.read(sms.body, sms.address, sms.receivedAt, gate) as? ParseResult.Parsed ?: return@mapNotNull null
            read.transaction.toEntity(sms.receivedAt, sms.body, sms.address, sms.simId)
        }.distinctBy { it.txId to it.direction }.mapIndexed { i, row -> row.copy(id = i + 1L) }
        val sorted = LineSorter.sort(rows, emptyList(), inPhone)
        val lines = sorted.lines.split()
        if (lines.size < 2) return listOf(found)
        val lineOf = sorted.placed.associate { it.id to it.line }
        val money = rows.groupingBy { lineOf[it.id] ?: 0 }.eachCount()
        return lines.mapIndexed { i, line ->
            val possible = money[line.line] ?: 0
            found.copy(
                key = found.key + if (line.line == 0) "" else "$MARK${line.line}",
                possible = possible,
                total = maxOf(possible, texts.count { it.simId in line.sims }),
                line = ScanLine(line.chain, line.line, line.sims, i, simName(line.sims)),
            )
        }
    }

    /** What to store about each account of a split sender: his tick and his name for it. */
    fun lines(found: List<Found>, ticks: Map<String, Boolean>, names: Map<String, String>): List<LineEntity> =
        found.mapNotNull { f ->
            f.line?.let {
                LineEntity(
                    it.chain, it.line,
                    name = names[f.key]?.trim()?.ifEmpty { null }?.takeIf { typed -> typed != plainName(f) },
                    ticked = ticks[f.key] ?: f.ticked,
                    sims = it.sims,
                )
            }
        }

    /** "MTN MoMo", "MTN MoMo 2", before he calls it anything. */
    fun plainName(found: Found): String =
        AccountNames.plainName(gh.mutalib.sika.parser.Wallet.forSender(found.address)?.title ?: found.address, found.line?.place ?: 0)

    private const val MARK = "#"
}
