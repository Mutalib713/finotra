package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.LineState
import gh.mutalib.sika.data.RestoredLines
import gh.mutalib.sika.data.Section
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.LineSorter
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PLAN A2-6: several accounts from one sender, into a backup and back onto another phone. All made up. */
class BackupLinesTest {

    private fun row(n: Int, line: Int = 0, by: LineBy? = LineBy.SIM, sim: Int? = null, balance: Long = 10_000L - 100L * n) = TransactionEntity(
        txId = "t$n", occurredAt = n * 60_000L, direction = Direction.OUT, shape = Shape.PAYMENT_MADE, amount = 100,
        fee = 0, tax = null, counterparty = "SAMPLE SHOP", reference = null, balanceAfter = balance, rawBody = "x",
        wallet = Wallet.MTN, sender = "MobileMoney", line = line, lineBy = by, simId = sim,
    )

    private val mine = LineEntity("MTN", 0, "My line", sims = setOf(1))
    private val shop = LineEntity("MTN", 1, "Shop line", ticked = false, sims = setOf(2))

    private fun roundTrip(rows: List<TransactionEntity>, lines: List<LineEntity>) =
        Backup.read(Backup.write(rows, emptyList(), emptyList(), lines = lines))

    @Test fun `accounts, their names and which payment is on which come back, the SIM numbers do not`() {
        val rows = listOf(row(1, sim = 1), row(2, 1, sim = 2), row(3, 1, LineBy.HIM), row(4, by = LineBy.GUESS))
        val back = roundTrip(rows, listOf(shop, mine))
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(rows.map { it.copy(simId = null) }, back.transactions)
        assertEquals(listOf(mine, shop).map { it.copy(sims = emptySet()) }, back.lines)
    }

    @Test fun `every column of an account is in the backup, but not its SIMs`() {
        val fields = LineEntity::class.java.declaredFields.map { it.name }.filterNot { it.contains("$") || it == "Companion" }.toSet()
        assertEquals(fields - "sims", Section.LINES.header.toSet())
    }

    @Test fun `an older file has one account per sender, and a damaged account is said`() {
        val old = Backup.write(listOf(row(1, by = null)), emptyList(), emptyList())
            .replaceFirst("SIKA BACKUP,${Backup.VERSION}", "SIKA BACKUP,13").substringBefore("[lines]")
            .replace(",directionFlipped,line,lineBy", ",directionFlipped").replace(",0,0,\n", ",0\n")
        val back = Backup.read(old)
        assertNull(back.fatal)
        assertTrue(back.problems.isEmpty() && back.lines.isEmpty())
        assertEquals(0 to null, back.transactions.single().let { it.line to it.lineBy })
        val damaged = Backup.read(Backup.write(emptyList(), emptyList(), emptyList(), lines = listOf(mine)).replace(",KEPT", ",SOMETHING"))
        assertEquals(0 to 1, damaged.lines.size to damaged.problems.size)
    }

    // ---- onto a phone that already has texts ----------------------------------------------------------------

    private val file = listOf(row(1), row(2, 1, balance = 700), row(3), row(4, 1, balance = 600))
    private val fileLines = listOf(mine, shop).map { it.copy(sims = emptySet()) }

    @Test fun `an empty phone takes the file as it is`() {
        val fitted = RestoredLines.fit(file, fileLines, emptyList(), emptyList())
        assertEquals(file, fitted.rows)
        assertEquals(fileLines, fitted.lines)
    }

    @Test fun `payments in both teach this phone which of its SIMs is which account`() {
        val here = listOf(row(3, by = null, sim = 8), row(4, by = null, sim = 5, balance = 600))
        val fitted = RestoredLines.fit(file, fileLines, here, emptyList())
        assertEquals(listOf(setOf(8), setOf(5)), fitted.lines.map { it.sims })
    }

    @Test fun `the same accounts in the other order are matched by the payments in both`() {
        val here = listOf(row(3, 1, sim = 8), row(4, 0, sim = 5, balance = 600))
        val phone = listOf(LineEntity("MTN", 0, sims = setOf(5)), LineEntity("MTN", 1, state = LineState.NEW, sims = setOf(8)))
        val fitted = RestoredLines.fit(file, fileLines, here, phone)
        assertEquals(listOf(1, 0, 1, 0), fitted.rows.map { it.line })
        assertEquals(listOf("Shop line", "My line"), fitted.lines.map { it.name })
        assertEquals("he named them already, so Home need not ask", listOf(LineState.KEPT, LineState.KEPT), fitted.lines.map { it.state })
        assertEquals("the phone's own answers stay", listOf(setOf(5), setOf(8)), fitted.lines.map { it.sims })
        assertTrue(fitted.lines.all { it.ticked })
        assertEquals("one shared payment is enough with two accounts", fitted.rows, RestoredLines.fit(file, fileLines, here.take(1), phone).rows)
    }

    @Test fun `with nothing in both, the file's numbers are dropped and the balances sort them`() {
        val here = listOf(row(5, 1, sim = 8, balance = 9_600), row(6, 0, sim = 5, balance = 500))
        val phone = listOf(LineEntity("MTN", 0, sims = setOf(5)), LineEntity("MTN", 1, sims = setOf(8)))
        val fitted = RestoredLines.fit(file, fileLines, here, phone)
        assertTrue(fitted.lines.isEmpty() && fitted.rows.all { it.line == 0 && it.lineBy == null })
        val all = (fitted.rows + here).mapIndexed { i, r -> r.copy(id = i + 1L) }
        val placed = LineSorter.sort(all, phone, setOf(5, 8)).placed.associate { it.id to it.line }
        assertEquals(listOf(1, 0, 1, 0), (1L..4L).map { placed[it] ?: 0 })
    }

    @Test fun `a name he gave here is never replaced, and one account here stays one`() {
        val here = listOf(row(3, 0, sim = 8), row(4, 1, sim = 5, balance = 600))
        val named = listOf(LineEntity("MTN", 0, "Mine"), LineEntity("MTN", 1))
        assertEquals(listOf("Shop line"), RestoredLines.fit(file, fileLines, here, named).lines.map { it.name })
        val joined = listOf(LineEntity("MTN", 0), LineEntity("MTN", 1, state = LineState.JOINED))
        val fitted = RestoredLines.fit(file, fileLines, here.map { it.copy(line = 0, lineBy = null) }, joined)
        assertTrue(fitted.lines.isEmpty() && fitted.rows.all { it.line == 0 && it.lineBy == null })
    }
}
