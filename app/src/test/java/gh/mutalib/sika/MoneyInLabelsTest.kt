package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.RuleEntity
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AutoLabel
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.UNLABELLED_IN
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.notify.PromptRules
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** PLAN I1: money-in labels — kept apart from spending everywhere they could leak across. */
class MoneyInLabelsTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val december = Period.monthOf(LocalDate.of(2026, 12, 1))
    private val today = LocalDate.of(2026, 12, 6)

    private fun row(
        id: Long,
        dir: Direction,
        amount: Long,
        label: String? = null,
        source: LabelSource = if (label == null) LabelSource.NONE else LabelSource.MANUAL,
        who: String = "AUNTIE AMA",
    ) = TransactionEntity(
        id = id,
        txId = "9700000000$id",
        occurredAt = LocalDateTime.of(2026, 12, 2, 12, 0).plusMinutes(id).atZone(accra).toInstant().toEpochMilli(),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = 0,
        tax = 0,
        counterparty = who,
        reference = null,
        balanceAfter = null,
        label = label,
        labelSource = source,
        rawBody = "",
    )

    // ---------------------------------------------------------------- automatic labelling

    @Test
    fun `money in is never guessed from a spending keyword`() {
        // "MTN AIRTIME" would be guessed as Airtime on a payment; money received is not airtime.
        assertEquals(
            "Airtime" to LabelSource.AUTO_KEYWORD,
            AutoLabel.pick(emptyMap(), "MTN AIRTIME", reference = null, direction = Direction.OUT),
        )
        assertNull(AutoLabel.pick(emptyMap(), "MTN AIRTIME", reference = null, direction = Direction.IN))
    }

    @Test
    fun `money in follows a money-in rule, and a cash-in follows none`() {
        val inRules = mapOf("AUNTIE AMA" to "From family")
        assertEquals(
            "From family" to LabelSource.AUTO_RULE,
            AutoLabel.pick(inRules, "AUNTIE AMA", null, Shape.PAYMENT_RECEIVED, direction = Direction.IN),
        )
        // A cash-in's counterparty is the agent, which says nothing about where money came from.
        assertNull(AutoLabel.pick(inRules, "AUNTIE AMA", null, Shape.CASH_IN, direction = Direction.IN))
        assertFalse(PromptRules.offersAlways(Shape.CASH_IN, "AGENT 4410"))
        assertTrue(PromptRules.offersAlways(Shape.PAYMENT_RECEIVED, "AUNTIE AMA"))
    }

    // ---------------------------------------------------------------- starters

    @Test
    fun `the money-in starters are their own list, with their own Other`() {
        assertTrue(SikaDatabase.SEED_MONEY_IN.all { it.forMoneyIn })
        assertTrue(SikaDatabase.SEED_CATEGORIES.none { it.forMoneyIn })
        assertEquals(
            listOf("Allowance", "From family", "Refund", "Work", "Other"),
            SikaDatabase.SEED_MONEY_IN.map { it.name },
        )
        assertTrue(SikaDatabase.SEED_MONEY_IN.single { it.name == "Other" }.isProtected)
        // Deleting the money-in "Other" can never read as deleting the spending one.
        assertEquals("other", SikaDatabase.starterKey(false, "Other"))
        assertEquals("in:other", SikaDatabase.starterKey(true, " Other "))
    }

    // ---------------------------------------------------------------- the report

    @Test
    fun `where it came from adds up to money in, with unlabelled money as one slice`() {
        val s = summarise(
            listOf(
                row(1, Direction.IN, 20_000, "Allowance"),
                row(2, Direction.IN, 5_000, "Allowance"),
                row(3, Direction.IN, 10_000),
                row(4, Direction.OUT, 3_000, "Food"),
            ),
            december, accra, today,
        )
        assertEquals(35_000L, s.moneyIn)
        assertEquals(listOf("Allowance", UNLABELLED_IN), s.sources.map { it.label })
        assertEquals(listOf(25_000L, 10_000L), s.sources.map { it.amount })
        assertEquals(s.moneyIn, s.sources.sumOf { it.amount })
        // Spending is untouched by money in.
        assertEquals(listOf("Food"), s.slices.map { it.label })
    }

    @Test
    fun `with the switch off, no file shows a label on money in`() {
        val rows = listOf(row(1, Direction.IN, 20_000, "Allowance"), row(2, Direction.OUT, 3_000, "Food"))
        val s = summarise(rows, december, accra, today)

        val offPdf = ReportPdfContent.from(s, accra, today, labelMoneyIn = false)
        assertEquals("", offPdf.rows.first { !it.out }.category)
        assertTrue(offPdf.sources.isEmpty())
        val onPdf = ReportPdfContent.from(s, accra, today, labelMoneyIn = true)
        assertEquals("Allowance", onPdf.rows.first { !it.out }.category)
        assertEquals(listOf("Allowance"), onPdf.sources.map { it.name })

        val offCsv = ReportCsv.build(s, accra, today, labelMoneyIn = false)
        assertFalse(offCsv.contains("Allowance"))
        assertFalse(offCsv.contains("Money in by label"))
        val onCsv = ReportCsv.build(s, accra, today, labelMoneyIn = true)
        assertTrue(onCsv.contains("Money in by label"))
        assertTrue(onCsv.contains("Allowance"))
    }

    // ---------------------------------------------------------------- backups

    @Test
    fun `a backup keeps which list a label is in and which way a rule goes`() {
        val back = Backup.read(
            Backup.write(
                emptyList(),
                listOf(CategoryEntity(name = "Other", sortOrder = 99, forMoneyIn = true)),
                listOf(
                    RuleEntity("AUNTIE AMA", "From family", 1L, Direction.IN),
                    RuleEntity("AUNTIE AMA", "Food", 2L, Direction.OUT),
                ),
            ),
        )
        assertTrue(back.categories.single().forMoneyIn)
        assertEquals(
            setOf(Direction.IN to "From family", Direction.OUT to "Food"),
            back.rules.map { it.direction to it.label }.toSet(),
        )
    }

    @Test
    fun `restoring an old backup does not bring back what the upgrade cleared`() {
        val rows = listOf(
            row(1, Direction.IN, 100, "Airtime", LabelSource.AUTO_RULE),
            row(2, Direction.IN, 100, "Sent home", LabelSource.AUTO_KEYWORD),
            row(3, Direction.IN, 100, "Other", LabelSource.MANUAL),
            row(4, Direction.OUT, 100, "Airtime", LabelSource.AUTO_RULE),
        )
        val v5 = Backup.write(rows, emptyList(), emptyList())
        // Whatever format Sika writes now (6 since PLAN S1), rewritten as a format-4 file.
        val v4 = v5.replaceFirst("SIKA BACKUP,${Backup.VERSION}", "SIKA BACKUP,4")
        assertTrue(v4 != v5)

        val old = Backup.read(v4).transactions.associateBy { it.txId }
        assertNull(old.getValue(rows[0].txId).label)
        assertNull(old.getValue(rows[1].txId).label)
        assertEquals("Other", old.getValue(rows[2].txId).label) // a human's choice stays
        assertEquals("Airtime", old.getValue(rows[3].txId).label) // spending is untouched

        // A format-5 file is trusted as written: its labels were made after the split.
        assertEquals("Airtime", Backup.read(v5).transactions.first { it.txId == rows[0].txId }.label)
    }
}
