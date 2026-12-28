package gh.mutalib.sika

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * K2: what the PDF report says. The drawing itself needs Android, so this tests every decision
 * that can be wrong before it reaches paper — totals, signs, order, notes and page breaks.
 */
class ReportPdfContentTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val december = Period.monthOf(LocalDate.of(2026, 12, 1))
    private val today = LocalDate.of(2026, 12, 6)

    private fun row(
        id: Long,
        day: Int,
        dir: Direction,
        amount: Long,
        fee: Long = 0,
        tax: Long? = null,
        who: String = "KFC OSU",
        label: String? = null,
        balance: Long? = null,
    ) = TransactionEntity(
        id = id,
        txId = "9600000000$id",
        occurredAt = LocalDateTime.of(2026, 12, day, 12, 5).atZone(accra).toInstant().toEpochMilli(),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = who,
        reference = null,
        balanceAfter = balance,
        label = label,
        note = null,
        rawBody = "",
    )

    private fun content(rows: List<TransactionEntity>) =
        ReportPdfContent.from(summarise(rows, december, accra, today), accra, today)

    private val sample = listOf(
        row(2, 3, Direction.OUT, 8_844, fee = 27, tax = null, balance = 84_992),
        row(1, 2, Direction.OUT, 5_427, fee = 48, tax = 0, label = "Food"),
        row(3, 4, Direction.IN, 20_000, who = "AMA MENSAH", balance = 104_992),
    )

    @Test
    fun `totals match the CSV and the screen, and in minus out carries its sign`() {
        val c = content(sample)
        val totals = c.totals.toMap()
        assertEquals("GHS 143.46", totals["Money out"]) // 54.27 + 0.48 + 88.44 + 0.27
        assertEquals("GHS 200.00", totals["Money in"])
        assertEquals("+GHS 56.54", totals["In minus out"])
        assertEquals("GHS 0.75", totals["Fees paid"])
        assertEquals("3", totals["Transactions"])
        // PLAN W2-6: renamed "Transaction report", with the period and the accounts under it.
        assertEquals("Transaction report", c.title)
        assertEquals("December 2026 · All accounts", c.subtitle)
        assertEquals("1 Dec – 6 Dec 2026", c.covers) // still running: up to today, not the 31st
    }

    @Test
    fun `spending more than came in shows a minus, not a bare number`() {
        val c = content(listOf(row(1, 2, Direction.OUT, 5_000), row(2, 3, Direction.IN, 1_000)))
        assertEquals("−GHS 40.00", c.totals.toMap()["In minus out"])
    }

    @Test
    fun `rows run oldest first, money out includes the fee, money in does not`() {
        val rows = content(sample).rows
        assertEquals(listOf("2 Dec", "3 Dec", "4 Dec"), rows.map { it.date })
        assertEquals("−GHS 54.75", rows[0].amount) // 54.27 + 0.48 fee
        assertEquals("Food", rows[0].category)
        assertEquals("No category", rows[1].category)
        assertEquals("—", rows[0].balance) // MTN printed none: a dash, not zero
        assertEquals("GHS 849.92", rows[1].balance)
        assertEquals("+GHS 200.00", rows[2].amount)
        assertEquals("", rows[2].category) // money in is not asked for a category
        assertTrue(rows[0].out && !rows[2].out)
    }

    @Test
    fun `an unstated tax is named in a note, never shown as zero tax`() {
        val notes = content(sample).notes
        assertEquals(1, notes.size)
        assertTrue(notes[0], notes[0].contains("did not state the tax on 1 payment"))
        assertTrue(content(listOf(row(1, 2, Direction.OUT, 100, tax = 0))).notes.isEmpty())
    }

    @Test
    fun `rows split into pages with nothing lost and nothing repeated`() {
        assertEquals(listOf(0 until 0), ReportPdfContent.paginate(0, 40, 48))
        assertEquals(listOf(0 until 40), ReportPdfContent.paginate(40, 40, 48))
        val pages = ReportPdfContent.paginate(150, 40, 48)
        assertEquals(listOf(0 until 40, 40 until 88, 88 until 136, 136 until 150), pages)
        assertEquals((0 until 150).toList(), pages.flatMap { it.toList() })
    }

    @Test
    fun `the PDF and the CSV share one file name, apart from the ending`() {
        assertEquals("transaction-report-all-accounts-2026-12-01-to-2026-12-06.pdf", ReportCsv.fileName(december, today, "pdf"))
    }
}
