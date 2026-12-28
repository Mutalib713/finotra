package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.Csv
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.Split
import gh.mutalib.sika.ledger.TransactionSearch
import gh.mutalib.sika.ledger.UNCATEGORISED
import gh.mutalib.sika.ledger.outflow
import gh.mutalib.sika.ledger.summarise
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

/**
 * PLAN S1: one payment, more than one thing bought. His words, 2026-12-07: "i send 30 but i
 * bought two different things" and "the split should add up the amount".
 *
 * The running example: GHS 30.00 to SHOPRITE, fee 0.30, tax 0.15. Rice under Food is the
 * payment itself (the first item); a GHS 10.00 trotro under Transport is the extra item. So Food
 * holds 20.00 + 0.30 + 0.15 = 20.45 and Transport 10.00 — together the 30.45 that left the wallet.
 */
class SplitTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val december = Period.monthOf(LocalDate.of(2026, 12, 1))
    private val today = LocalDate.of(2026, 12, 7)

    private fun pay(
        id: Long = 1,
        amount: Long = 3_000,
        fee: Long = 30,
        tax: Long? = 15,
        label: String? = "Food",
        note: String? = "Rice",
        day: Int = 3,
        month: Int = 12,
        who: String = "SHOPRITE",
    ) = TransactionEntity(
        id = id,
        txId = "9700000000$id",
        occurredAt = LocalDateTime.of(2026, month, day, 12, 0).atZone(accra).toInstant().toEpochMilli(),
        direction = Direction.OUT,
        shape = Shape.PAYMENT_MADE,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = who,
        reference = null,
        balanceAfter = null,
        label = label,
        labelSource = if (label == null) LabelSource.NONE else LabelSource.MANUAL,
        note = note,
        rawBody = "",
    )

    private fun item(amount: Long, label: String = "Transport", name: String? = "Trotro", tx: Long = 1, pos: Int = 1) =
        ItemEntity(transactionId = tx, position = pos, name = name, label = label, amount = amount)

    // ------------------------------------------------------------- the arithmetic

    @Test
    fun `the first item takes exactly what the others leave`() {
        assertEquals(2_000L, Split.firstAmount(3_000, listOf(1_000)))
        assertEquals(500L, Split.firstAmount(3_000, listOf(1_000, 1_500)))
        // Nothing split: the first item is the whole payment.
        assertEquals(3_000L, Split.firstAmount(3_000, emptyList()))
    }

    @Test
    fun `items always add up to the payment exactly, pesewa for pesewa`() {
        // Awkward amounts on purpose: no rounding anywhere, because nothing is divided.
        val amount = 2_777L
        val extras = listOf(1_389L, 333L, 1L)
        assertEquals(amount, Split.firstAmount(amount, extras) + extras.sum())
    }

    @Test
    fun `a split that does not fit is refused`() {
        assertTrue("no extras is an ordinary payment", Split.isValid(3_000, emptyList()))
        assertTrue(Split.isValid(3_000, listOf(2_999)))
        assertFalse("the first item must keep something", Split.isValid(3_000, listOf(3_000)))
        assertFalse("more than the payment", Split.isValid(3_000, listOf(2_000, 1_500)))
        assertFalse("an item of nothing", Split.isValid(3_000, listOf(0)))
        assertFalse("a negative item", Split.isValid(3_000, listOf(-100)))
    }

    @Test
    fun `only money out can be split, cash-outs included`() {
        assertTrue(Split.canSplit(pay()))
        assertTrue(Split.canSplit(pay().copy(shape = Shape.CASH_OUT)))
        assertFalse(Split.canSplit(pay().copy(direction = Direction.IN, shape = Shape.PAYMENT_RECEIVED)))
        assertFalse("a review-queue placeholder", Split.canSplit(pay().copy(parsedOk = false)))
        assertFalse("one pesewa cannot hold two items", Split.canSplit(pay(amount = 1)))
    }

    @Test
    fun `an unsplit payment is counted exactly as before, fee and tax included`() {
        val row = pay()
        assertEquals(listOf("Food" to 3_045L), Split.byCategory(row, emptyList()))
        assertEquals(listOf(UNCATEGORISED to 3_045L), Split.byCategory(pay(label = null), emptyList()))
    }

    @Test
    fun `MTN's fee and tax ride with the first item`() {
        val parts = Split.byCategory(pay(), listOf(item(1_000)))
        assertEquals(listOf("Food" to 2_045L, "Transport" to 1_000L), parts)
        assertEquals("the parts are what left the wallet", pay().outflow(), parts.sumOf { it.second })
    }

    @Test
    fun `extras that do not fit are ignored, so the totals still add up`() {
        // Only a damaged backup could hold this; the screen and the DAO refuse it.
        val parts = Split.byCategory(pay(), listOf(item(5_000)))
        assertEquals(listOf("Food" to 3_045L), parts)
    }

    @Test
    fun `how a split payment reads in a list`() {
        val row = pay()
        assertEquals("Food", Split.summaryLabel(row, emptyList()))
        assertEquals("Food + Transport", Split.summaryLabel(row, listOf(item(1_000))))
        assertEquals(
            "Food + 2 more",
            Split.summaryLabel(row, listOf(item(500), item(500, label = "Data", pos = 2))),
        )
        assertEquals("Rice, Trotro", Split.itemNames(row, listOf(item(1_000))))
        assertNull(Split.itemNames(pay(note = null), listOf(item(1_000, name = null))))
        // Two items in one category read as one category, not "Food + Food".
        assertEquals("Food", Split.summaryLabel(row, listOf(item(1_000, label = "Food"))))
    }

    // ------------------------------------------------------------- the report

    @Test
    fun `a split payment counts under each of its categories`() {
        val s = summarise(listOf(pay()), december, accra, today, items = mapOf(1L to listOf(item(1_000))))
        assertEquals(3_045L, s.moneyOut)
        assertEquals(2_045L, s.slices.first { it.label == "Food" }.amount)
        assertEquals(1_000L, s.slices.first { it.label == "Transport" }.amount)
        assertEquals("categories add up to Total spent", s.moneyOut, s.slices.sumOf { it.amount })
        assertEquals(mapOf(1L to listOf(item(1_000))), s.items)
    }

    @Test
    fun `splitting changes no total, only where it sits`() {
        val rows = listOf(pay(), pay(id = 2, amount = 1_000, fee = 0, tax = null, label = "Data", note = null))
        val plain = summarise(rows, december, accra, today)
        val split = summarise(rows, december, accra, today, items = mapOf(1L to listOf(item(1_000))))
        assertEquals(plain.moneyOut, split.moneyOut)
        assertEquals(plain.moneyIn, split.moneyIn)
        assertEquals(plain.feesPaid, split.feesPaid)
        assertEquals(plain.buckets.map { it.amount }, split.buckets.map { it.amount })
        assertEquals(plain.payees, split.payees)
    }

    @Test
    fun `with nothing split, the report is identical to before items existed`() {
        val rows = listOf(pay(), pay(id = 2, label = null, note = null, day = 4))
        assertEquals(summarise(rows, december, accra, today), summarise(rows, december, accra, today, items = emptyMap()))
    }

    @Test
    fun `items of a payment outside the period do not leak into it`() {
        val november = pay(id = 5, month = 11, day = 20)
        val s = summarise(listOf(pay(), november), december, accra, today, items = mapOf(5L to listOf(item(1_000, tx = 5))))
        assertNull("no Transport this month", s.slices.firstOrNull { it.label == "Transport" })
        assertTrue(s.items.isEmpty())
        assertEquals(3_045L, s.moneyOut)
    }

    @Test
    fun `last month's comparison reads the split too`() {
        val november = pay(id = 5, month = 11, day = 2)
        val s = summarise(
            listOf(pay(), november), december, accra, LocalDate.of(2026, 12, 31),
            items = mapOf(5L to listOf(item(1_000, tx = 5))),
        )
        assertEquals("last month's Food is the payment less the trotro", 2_045L, s.slices.first { it.label == "Food" }.previousAmount)
    }

    // ------------------------------------------------------------- CSV and PDF agree with the screen

    @Test
    fun `the CSV carries the split, and its lines add up to the categories`() {
        val s = summarise(listOf(pay()), december, accra, today, items = mapOf(1L to listOf(item(1_000))))
        val lines = Csv.parse(ReportCsv.build(s, accra, today).removePrefix("﻿"))

        assertEquals("20.45", lines.first { it.firstOrNull() == "Food" }[1])
        assertEquals("10.00", lines.first { it.firstOrNull() == "Transport" }[1])

        val head = lines.indexOfFirst { it == ReportCsv.SPLIT_HEADER }
        assertTrue("a split-payments block", head > 0)
        val block = lines.drop(head + 1).takeWhile { it.size > 1 }
        assertEquals(listOf("Rice", "Food", "20.45"), block[0].subList(2, 5))
        assertEquals(listOf("Trotro", "Transport", "10.00"), block[1].subList(2, 5))

        val tx = lines.first { it.getOrNull(ReportCsv.HEADER.indexOf("Transaction ID")) == "97000000001" }
        assertEquals("Food + Transport", tx[ReportCsv.HEADER.indexOf("Category")])
        assertEquals("Rice, Trotro", tx[ReportCsv.HEADER.indexOf("Note")])
    }

    @Test
    fun `a CSV with nothing split has no split block`() {
        val s = summarise(listOf(pay()), december, accra, today)
        val lines = Csv.parse(ReportCsv.build(s, accra, today).removePrefix("﻿"))
        assertFalse(lines.any { it == ReportCsv.SPLIT_HEADER })
        assertEquals("Food", lines.first { it.getOrNull(ReportCsv.HEADER.indexOf("Transaction ID")) == "97000000001" }[ReportCsv.HEADER.indexOf("Category")])
    }

    @Test
    fun `the PDF lists the same categories and names the split`() {
        val s = summarise(listOf(pay()), december, accra, today, items = mapOf(1L to listOf(item(1_000))))
        val pdf = ReportPdfContent.from(s, accra, today)
        assertEquals(s.slices.map { it.label }, pdf.categories.map { it.name })
        assertEquals("Food + Transport", pdf.rows.single().category)
    }

    // ------------------------------------------------------------- search

    @Test
    fun `search finds a payment by what it bought`() {
        val row = pay(note = null)
        val items = listOf(item(1_000))
        assertTrue("the item's name", TransactionSearch.matches(row, "trotro", items))
        assertTrue("the item's category", TransactionSearch.matches(row, "transport", items))
        assertTrue("the item's own amount", TransactionSearch.matches(row, "10", items))
        assertFalse("not without the items", TransactionSearch.matches(row, "trotro"))
        assertTrue("the first item's name is the note", TransactionSearch.matches(pay(), "rice"))
    }

    // ------------------------------------------------------------- backup format 6

    @Test
    fun `items survive a backup round trip, keyed on MTN's id`() {
        val row = pay()
        val extras = listOf(item(1_000), item(500, label = "Data", name = null, pos = 2))
        val back = Backup.read(Backup.write(listOf(row), emptyList(), emptyList(), items = extras))
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(
            listOf(
                Backup.BackupItem("97000000001", 1, "Trotro", "Transport", 1_000),
                Backup.BackupItem("97000000001", 2, null, "Data", 500),
            ),
            back.items,
        )
        assertEquals("the payment itself is untouched", row.copy(id = 0), back.transactions.single())
    }

    @Test
    fun `an item whose payment is not in the file is not written`() {
        val text = Backup.write(listOf(pay()), emptyList(), emptyList(), items = listOf(item(1_000, tx = 99)))
        assertTrue(Backup.read(text).items.isEmpty())
    }

    @Test
    fun `a damaged item is reported, never guessed`() {
        // Damaged rows go INSIDE the items block. Since format 8 (PLAN C1) [items] is no longer
        // the last section, so rows tacked onto the end of the file would land under
        // [cash-start] instead and test nothing about items.
        val damaged = Csv.row(listOf("97000000001", "2", "Bread", "Food", "zero")) + "\n" +
            Csv.row(listOf("97000000001", "3", "Air", "Data", "-5")) + "\n"
        val text = Backup.write(listOf(pay()), emptyList(), emptyList(), items = listOf(item(1_000)))
            .replaceFirst("[cash]\n", damaged + "[cash]\n")
        assertTrue("the rows must go in before [cash]", text.contains(damaged + "[cash]"))
        val back = Backup.read(text)
        assertEquals(1, back.items.size)
        assertEquals(2, back.problems.size)
    }

    @Test
    fun `a format-5 file still restores, with every payment unsplit`() {
        val v5 = "SIKA BACKUP,5\n[transactions]\n" +
            "txId,occurredAt,direction,shape,amount,fee,tax,counterparty,reference,balanceAfter," +
            "label,labelSource,note,parsedOk,reconciled,rawBody,gapNote,gapAmount,gapCategory\n" +
            "tx1,1000,OUT,PAYMENT_MADE,3000,30,15,SHOPRITE,,900,Food,MANUAL,Rice,1,OK,body,,,\n" +
            "[categories]\nname,sortOrder,isDefault,isProtected,isHidden,forMoneyIn\nFood,0,1,0,0,0\n" +
            "[rules]\ncounterparty,label,createdAt,direction\n" +
            "[semesters]\nname,startDay,endExclusiveDay\n"
        val back = Backup.read(v5)
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertEquals("Rice", back.transactions.single().note)
        assertEquals("Food", back.transactions.single().label)
        assertTrue(back.items.isEmpty())
    }

    @Test
    fun `a file from a newer Sika is refused`() {
        assertTrue(Backup.read("SIKA BACKUP,${Backup.VERSION + 1}\n").fatal != null)
        // 6 was S1's [items]; 7 is B1's monthlyLimit column (2026-12-07); 8 is C1's [cash] and
        // [cash-start] (2026-12-08); 9 is G1's [goals] and [goal-moves] (2026-12-08); 10 is D1's
        // [debts] (2026-12-15); 11 is W2-1's wallet, sender and account columns (2026-12-18); 12 is W2-4/W2-5's
        // countAnyway, moveWith and moveUndone columns (2026-12-19); 13 is W2-7/W2-8's readCheck and
        // directionFlipped columns and [senders] and [templates] sections (2026-12-19); 14 is A2's line and lineBy
        // columns and [lines] (2026-12-30).
        // Bump on purpose only.
        assertEquals(14, Backup.VERSION)
    }

    /** The same mechanical guard `BackupTest` keeps on transactions, for items. */
    @Test
    fun `every item field is in the backup`() {
        // `id` and `transactionId` are this phone's own numbers; the file uses MTN's txId.
        val notBackedUp = setOf("id", "transactionId")
        val fields = ItemEntity::class.java.declaredFields
            .map { it.name }
            .filterNot { it.contains("$") || it in notBackedUp }
            .toSet()
        val text = Backup.write(listOf(pay()), emptyList(), emptyList(), items = listOf(item(1_000)))
        val lines = text.lines()
        val header = lines[lines.indexOf("[items]") + 1].split(",").toSet()
        val missing = fields - header
        assertTrue("ItemEntity has field(s) the backup does not carry: $missing", missing.isEmpty())
    }
}
