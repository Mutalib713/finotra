package gh.mutalib.sika

import gh.mutalib.sika.data.Csv
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.asPlainCedis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** R6: the shared report file. Read back with Sika's own CSV parser, as a spreadsheet would. */
class ReportCsvTest {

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
        note: String? = null,
        balance: Long? = null,
        hour: Int = 12,
    ) = TransactionEntity(
        id = id,
        txId = "9600000000$id",
        occurredAt = LocalDateTime.of(2026, 12, day, hour, 5).atZone(accra).toInstant().toEpochMilli(),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = who,
        reference = null,
        balanceAfter = balance,
        label = label,
        note = note,
        rawBody = "",
    )

    private fun parse(rows: List<TransactionEntity>): List<List<String?>> {
        val text = ReportCsv.build(summarise(rows, december, accra, today), accra, today)
        assertTrue("starts with a BOM so Excel reads UTF-8", text.startsWith("\uFEFF"))
        return Csv.parse(text.removePrefix("\uFEFF"))
    }

    private fun List<List<String?>>.value(name: String): String? = first { it.firstOrNull() == name }[1]

    @Test
    fun `totals are plain decimals that match the report`() {
        val lines = parse(
            listOf(
                row(1, 2, Direction.OUT, 5_427, fee = 48, tax = 0, label = "Food"),
                row(2, 3, Direction.OUT, 8_844, fee = 27, tax = null),
                row(3, 4, Direction.IN, 20_000),
            ),
        )
        // PLAN W2-6: renamed "Transaction report" (his decision), and it says which accounts.
        assertEquals("December 2026", lines.value("Transaction report"))
        assertEquals("All accounts", lines.value("Accounts"))
        assertEquals("2026-12-01", lines.value("From"))
        assertEquals("2026-12-06", lines.value("To")) // still running: up to today, not the 31st
        assertEquals("143.46", lines.value("Money out")) // 54.27 + 0.48 + 88.44 + 0.27
        assertEquals("200.00", lines.value("Money in"))
        assertEquals("0.75", lines.value("Fees paid"))
        assertEquals("1", lines.value("Payments with no tax stated"))
        assertEquals("3", lines.value("Transactions"))
    }

    @Test
    fun `every transaction is listed oldest first, with an unstated tax left empty`() {
        val lines = parse(
            listOf(
                row(2, 5, Direction.OUT, 8_844, fee = 27, tax = null, balance = 84_992),
                row(1, 2, Direction.OUT, 5_427, fee = 48, tax = 0, label = "Food", note = "lunch, with Ama"),
            ),
        )
        val header = lines.indexOf(ReportCsv.HEADER)
        assertTrue(header > 0)
        val first = lines[header + 1]
        val second = lines[header + 2]
        assertEquals(listOf("2026-12-02", "12:05", "Out", "KFC OSU", "54.27", "0.48", "0.00"), first.take(7))
        assertEquals("Food", first[8])
        assertEquals("lunch, with Ama", first[9]) // the comma survives, quoted
        assertEquals("96000000001", first[10])
        assertEquals(null, second[6]) // MTN printed "-": not a zero
        assertEquals("849.92", second[7])
        assertEquals(header + 3, lines.size)
    }

    @Test
    fun `a name that starts like a formula cannot run in a spreadsheet`() {
        val lines = parse(listOf(row(1, 2, Direction.OUT, 100, who = "=HYPERLINK(\"x\")")))
        val tx = lines[lines.indexOf(ReportCsv.HEADER) + 1]
        assertEquals("'=HYPERLINK(\"x\")", tx[3])
    }

    @Test
    fun `a finished month runs to its last day, and the file name carries the dates`() {
        val november = Period.monthOf(LocalDate.of(2026, 11, 1))
        assertEquals("transaction-report-all-accounts-2026-11-01-to-2026-11-30.csv", ReportCsv.fileName(november, today))
        assertEquals("transaction-report-all-accounts-2026-12-01-to-2026-12-06.csv", ReportCsv.fileName(december, today))
        assertEquals("-0.50", (-50L).asPlainCedis())
        assertFalse(19_315L.asPlainCedis().contains("GHS"))
    }

    @Test
    fun `a one-account report says which account, in the file and its name (W2-6)`() {
        val s = gh.mutalib.sika.ledger.summarise(emptyList(), december, accra, today)
        val text = ReportCsv.build(s, accra, today, account = "GCB Bank ending 0002")
        assertTrue(text.contains("Accounts,GCB Bank ending 0002"))
        assertTrue(text.removePrefix("\uFEFF").startsWith("Transaction report,December 2026"))
        assertEquals(
            "transaction-report-gcb-bank-ending-0002-2026-12-01-to-2026-12-06.csv",
            ReportCsv.fileName(december, today, account = "GCB Bank ending 0002"),
        )
    }
}
