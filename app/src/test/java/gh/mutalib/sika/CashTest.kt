package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CashStartEntity
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.Pocket
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.UNCATEGORISED
import gh.mutalib.sika.ledger.pastReports
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.asPlainCedis
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN C1 — physical cash, typed by hand, a pocket of its own.
 *
 * Every expected figure is added up by hand in a comment, as in PeriodSummaryTest: a test that
 * works its expectation out the way the code does would agree with a bug.
 */
class CashTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val december = Period.monthOf(LocalDate.of(2026, 12, 15))
    private val today = LocalDate.of(2026, 12, 20)

    private fun at(day: Int, month: Int = 12, hour: Int = 12) =
        LocalDateTime.of(2026, month, day, hour, 0).atZone(accra).toInstant().toEpochMilli()

    private fun momo(
        id: Long,
        day: Int,
        amount: Long,
        fee: Long = 0,
        tax: Long? = 0,
        dir: Direction = Direction.OUT,
        shape: Shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        balance: Long? = null,
        label: String? = null,
        month: Int = 12,
        who: String = "KOFI SHOP",
    ) = TransactionEntity(
        id = id,
        txId = "tx$id",
        occurredAt = at(day, month),
        direction = dir,
        shape = shape,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = who,
        reference = null,
        balanceAfter = balance,
        label = label,
        rawBody = "",
    )

    private fun cash(
        id: Long,
        day: Int,
        amount: Long,
        dir: Direction = Direction.OUT,
        label: String? = null,
        note: String? = null,
        month: Int = 12,
        hour: Int = 12,
    ) = CashEntryEntity(
        id = id,
        uid = "uid-$id",
        occurredAt = at(day, month, hour),
        direction = dir,
        amount = amount,
        label = label,
        note = note,
        createdAt = at(day, month, hour),
    )

    private val momoRows = listOf(
        // Out: 50.00 + 0.50 fee + 0.25 tax = 5075
        momo(1, day = 3, amount = 5_000, fee = 50, tax = 25, label = "Food", balance = 20_000),
        // In: 100.00
        momo(2, day = 4, amount = 10_000, dir = Direction.IN, balance = 30_000, who = "AUNTIE AMA"),
    )
    private val cashEntries = listOf(
        // Out: 12.00 on Food
        cash(11, day = 5, amount = 1_200, label = "Food", note = "Kenkey"),
        // Out: 3.00 with no category
        cash(12, day = 6, amount = 300),
        // In: 20.00
        cash(13, day = 7, amount = 2_000, dir = Direction.IN),
    )
    private val book = CashBook(cashEntries, CashStartEntity(amount = 5_000, setAt = at(1)))

    // ------------------------------------------------------------------ totals

    @Test
    fun `cash spent and received join the period's totals`() {
        val s = summarise(momoRows, december, accra, today, cash = book)
        // 5075 MoMo + 1200 + 300 cash = 6575
        assertEquals(6_575L, s.moneyOut)
        // 10000 MoMo + 2000 cash = 12000
        assertEquals(12_000L, s.moneyIn)
        assertEquals(1_500L, s.cashOut)
        assertEquals(2_000L, s.cashIn)
        // 2 MoMo rows + 3 cash entries
        assertEquals(5, s.transactionCount)
        assertEquals(3, s.cashRows.size)
    }

    @Test
    fun `each pocket on its own, in his order, and they add up to the totals`() {
        val s = summarise(momoRows, december, accra, today, cash = book)
        assertEquals(listOf(Pocket.MTN_MOMO, Pocket.CASH), s.pockets.map { it.pocket })
        val (m, c) = s.pockets
        assertEquals(5_075L, m.moneyOut)
        assertEquals(10_000L, m.moneyIn)
        assertEquals(2, m.entries)
        assertEquals(1_500L, c.moneyOut)
        assertEquals(2_000L, c.moneyIn)
        assertEquals(3, c.entries)
        // "Both together" is the headline: the pockets must add up to it exactly.
        assertEquals(s.moneyOut, s.pockets.sumOf { it.moneyOut })
        assertEquals(s.moneyIn, s.pockets.sumOf { it.moneyIn })
    }

    @Test
    fun `with no cash ever typed there is one pocket and every figure is as before C1`() {
        val without = summarise(momoRows, december, accra, today)
        val emptyBook = summarise(momoRows, december, accra, today, cash = CashBook.EMPTY)
        assertEquals(without, emptyBook)
        assertEquals(listOf(Pocket.MTN_MOMO), without.pockets.map { it.pocket })
        assertFalse(without.hasCash)
        assertEquals(5_075L, without.moneyOut)
    }

    @Test
    fun `a starting amount alone puts the cash pocket on the report`() {
        val s = summarise(momoRows, december, accra, today, cash = CashBook(start = CashStartEntity(amount = 4_000, setAt = at(1))))
        assertTrue(s.hasCash)
        assertEquals(4_000L, s.pockets.single { it.pocket == Pocket.CASH }.left)
        assertEquals(5_075L, s.moneyOut)
    }

    @Test
    fun `a month with only cash in it is not empty`() {
        val s = summarise(emptyList(), december, accra, today, cash = CashBook(listOf(cash(1, 9, 700))))
        assertFalse(s.isEmpty)
        assertEquals(700L, s.moneyOut)
    }

    @Test
    fun `cash from another month stays out`() {
        val s = summarise(
            momoRows, december, accra, today,
            cash = CashBook(cashEntries + cash(20, day = 10, amount = 9_999, month = 11)),
        )
        assertEquals(6_575L, s.moneyOut)
        assertEquals(3, s.cashRows.size)
        // 10 Nov is inside the like-for-like window (1–20 Nov), so there is something before.
        assertTrue(s.hasPrevious)
    }

    @Test
    fun `cash spending lands in the bars on its day`() {
        val s = summarise(emptyList(), december, accra, today, cash = CashBook(listOf(cash(1, 5, 700), cash(2, 5, 300))))
        assertEquals(1_000L, s.buckets.sumOf { it.amount })
    }

    // ------------------------------------------------------------------ categories, limits, insights

    @Test
    fun `cash counts under its category, marked, and uncategorised cash is uncategorised`() {
        val s = summarise(momoRows, december, accra, today, cash = book)
        val food = s.slices.single { it.label == "Food" }
        // 5075 MoMo + 1200 cash
        assertEquals(6_275L, food.amount)
        assertEquals(1_200L, food.fromCash)
        assertTrue(food.hasCash)
        val none = s.slices.single { it.label == UNCATEGORISED }
        assertEquals(300L, none.amount)
        // The unlabelled-spending line names cash with no category too.
        assertEquals(300L, s.unlabelledOut)
        // Slices still add up to Total spent.
        assertEquals(s.moneyOut, s.slices.sumOf { it.amount })
    }

    @Test
    fun `cash received is money in under its label`() {
        val s = summarise(
            emptyList(), december, accra, today,
            cash = CashBook(listOf(cash(1, 5, 2_000, Direction.IN, label = "Allowance"))),
        )
        assertEquals(2_000L, s.sources.single { it.label == "Allowance" }.amount)
    }

    @Test
    fun `cash counts toward a limit`() {
        val s = summarise(momoRows, december, accra, today, cash = book)
        val food = Budget.progress(mapOf("Food" to 10_000L), s.slices).single()
        // 6275 of 10000
        assertEquals(6_275L, food.spent)
        assertEquals(1_200L, food.cash)
    }

    @Test
    fun `the limit check from the ledger counts cash`() {
        val cats = listOf(CategoryEntity(name = "Food", sortOrder = 1, monthlyLimit = 10_000L))
        val withCash = Budget.thisMonth(momoRows, cats, today, accra, cash = book).single()
        val without = Budget.thisMonth(momoRows, cats, today, accra).single()
        assertEquals(6_275L, withCash.spent)
        assertEquals(5_075L, without.spent)
    }

    @Test
    fun `the total insight counts cash and says how much of it was typed`() {
        // A November payment, so there is something to compare with (1–20 Nov).
        val rows = momoRows + momo(5, day = 10, amount = 4_000, month = 11)
        val s = summarise(rows, december, accra, today, cash = book)
        val total = Insights.of(s, today).first { it.kind == Insights.Kind.TOTAL }
        assertTrue(total.text, total.text.contains("GHS 15.00 of it is cash you typed."))
        assertTrue(total.text, total.text.contains("GHS 65.75"))
    }

    // ------------------------------------------------------------------ never in MoMo logic

    @Test
    fun `cash never reaches the MoMo-only figures`() {
        val gapRow = momo(3, day = 8, amount = 100, balance = 19_000)
            .copy(reconciled = Reconciled.GAP, gapAmount = -500)
        val rows = momoRows + gapRow + momo(4, day = 9, amount = 2_000, shape = Shape.CASH_OUT, fee = 100)
        val without = summarise(rows, december, accra, today)
        val with = summarise(rows, december, accra, today, cash = book)
        assertEquals(without.closingBalance, with.closingBalance)
        assertEquals(without.feesPaid, with.feesPaid)
        assertEquals(without.taxPaid, with.taxPaid)
        assertEquals(without.taxUnstated, with.taxUnstated)
        assertEquals(without.payees, with.payees)
        assertEquals(without.balanceLine, with.balanceLine)
        assertEquals(without.unexplainedGapOut, with.unexplainedGapOut)
        assertEquals(without.unlabelledCashOut, with.unlabelledCashOut)
        assertEquals(without.fromBalance, with.fromBalance)
        // MTN's rows are MTN's rows: no typed entry is ever among them.
        assertEquals(without.rows, with.rows)
        // And the MoMo pocket is the same in both.
        assertEquals(without.pockets.first(), with.pockets.first())
    }

    /**
     * ⚠ **The structural half of "never in reconciliation".** Cash lives in its own table and
     * its own type, so these files cannot see it unless someone imports it. This fails the day
     * one of them does, which is the moment to stop and ask.
     */
    @Test
    fun `the reconciliation, gap, sweep and review-queue code never mentions cash entries`() {
        val momoOnly = listOf(
            "ledger/Reconciler.kt", "ledger/ReconcilePass.kt", "notify/GapAlert.kt",
            "sms/Sweeper.kt", "sms/SmsIngest.kt", "sms/SmsReceiver.kt", "sms/SmsInbox.kt",
            "ui/home/GapCard.kt", "ui/settings/ReviewQueueScreen.kt",
        )
        momoOnly.forEach { path ->
            val file = File("src/main/java/gh/mutalib/sika/$path")
            assertTrue("missing ${file.absolutePath}: the guard would pass without looking", file.exists())
            val text = file.readText()
            listOf("CashEntry", "CashBook", "cash_entries", "cash()").forEach { word ->
                assertFalse("$path mentions $word", text.contains(word))
            }
        }
    }

    @Test
    fun `cash in a month with cash-outs is flagged as possibly counted twice`() {
        val rows = momoRows + momo(4, day = 9, amount = 2_000, shape = Shape.CASH_OUT, fee = 100)
        val s = summarise(rows, december, accra, today, cash = book)
        // 2000 + 100 fee
        assertEquals(2_100L, s.momoCashOut)
        val notes = ReportPdfContent.cashNotes(s)
        assertTrue(notes.any { it.contains("GHS 21.00") && it.contains("twice") })
        assertTrue(notes.any { it.startsWith("Money out includes GHS 15.00 of physical cash you typed") })
    }

    @Test
    fun `no cash means no cash notes`() {
        assertTrue(ReportPdfContent.cashNotes(summarise(momoRows, december, accra, today)).isEmpty())
    }

    // ------------------------------------------------------------------ cash left

    @Test
    fun `cash left is the start plus everything typed`() {
        // 5000 − 1200 − 300 + 2000 = 5500
        assertEquals(5_500L, book.leftNow)
        // Before the 6th: 5000 − 1200 = 3800
        assertEquals(3_800L, book.leftBefore(at(6, hour = 0)))
    }

    @Test
    fun `with no starting amount cash left is unknown, not zero`() {
        val b = CashBook(cashEntries)
        assertNull(b.leftNow)
        assertNull(b.leftBefore(at(31)))
        assertTrue(b.inUse)
        assertFalse(CashBook.EMPTY.inUse)
    }

    @Test
    fun `I have this much now sets the start so cash left comes to exactly that`() {
        // Typed so far: −1200 −300 +2000 = +500. Have 40.00 now → start 3500.
        val start = CashBook.startFor(4_000, cashEntries)
        assertEquals(3_500L, start)
        assertEquals(4_000L, CashBook(cashEntries, CashStartEntity(amount = start, setAt = 0)).leftNow)
        // Nothing typed yet: the start is what he has.
        assertEquals(4_000L, CashBook.startFor(4_000, emptyList()))
    }

    @Test
    fun `a past month's cash pocket shows what was left at its end`() {
        val nov = Period.monthOf(LocalDate.of(2026, 11, 10))
        val b = CashBook(
            listOf(cash(1, day = 10, amount = 1_000, month = 11), cash(2, day = 2, amount = 500)),
            CashStartEntity(amount = 5_000, setAt = 0),
        )
        val s = summarise(emptyList(), nov, accra, today, cash = b)
        // End of November: 5000 − 1000 = 4000; December's 500 is after it.
        assertEquals(4_000L, s.pockets.single { it.pocket == Pocket.CASH }.left)
    }

    @Test
    fun `cash left can go below zero and says so rather than hiding it`() {
        val b = CashBook(listOf(cash(1, 5, 2_000)), CashStartEntity(amount = 500, setAt = 0))
        assertEquals(-1_500L, b.leftNow)
    }

    // ------------------------------------------------------------------ edit and delete

    @Test
    fun `changing an entry changes every total built from it`() {
        val edited = cashEntries.map { if (it.id == 11L) it.copy(amount = 2_200, label = "Transport") else it }
        val s = summarise(momoRows, december, accra, today, cash = CashBook(edited))
        // 5075 + 2200 + 300
        assertEquals(7_575L, s.moneyOut)
        assertEquals(5_075L, s.slices.single { it.label == "Food" }.amount)
        assertEquals(2_200L, s.slices.single { it.label == "Transport" }.fromCash)
    }

    @Test
    fun `deleting an entry takes it out of every total`() {
        val s = summarise(momoRows, december, accra, today, cash = CashBook(cashEntries.filter { it.id != 11L }))
        // 5075 + 300
        assertEquals(5_375L, s.moneyOut)
        assertEquals(0L, s.slices.single { it.label == "Food" }.fromCash)
        assertEquals(2, s.cashRows.size)
    }

    // ------------------------------------------------------------------ the form

    @Test
    fun `the amount box reads cedis and refuses what it can't read`() {
        assertEquals(1_200L, CashEntries.amountOf("12"))
        assertEquals(1_250L, CashEntries.amountOf("12.5"))
        assertEquals(1_250L, CashEntries.amountOf("12.50"))
        assertEquals(120_000L, CashEntries.amountOf("1,200"))
        assertEquals(500L, CashEntries.amountOf("GHS 5"))
        assertNull(CashEntries.amountOf("0"))
        assertNull(CashEntries.amountOf(""))
        assertNull(CashEntries.amountOf("12.505"))
        assertNull(CashEntries.amountOf("1.2.3"))
        assertNull(CashEntries.amountOf("abc"))
        assertNull(CashEntries.amountOf("1234567"))
        // "I have no cash now" is a real answer for the count, never for an entry.
        assertEquals(0L, CashEntries.countOf("0"))
    }

    @Test
    fun `the form says why it can't save, and refuses a time that hasn't happened`() {
        val now = at(10)
        assertEquals("Type an amount", CashEntries.problem("", now, now))
        assertEquals("That isn't an amount Finotra can read", CashEntries.problem("1.234", now, now))
        assertEquals("That time hasn't happened yet", CashEntries.problem("5", now + 60_000, now))
        assertNull(CashEntries.problem("5", now, now))
        assertEquals(at(10, hour = 12), CashEntries.at(LocalDate.of(2026, 12, 10), LocalTime.NOON, accra))
        assertEquals("12.05", 1_205L.asPlainCedis())
    }

    // ------------------------------------------------------------------ search

    @Test
    fun `search finds cash by note, category, amount and the word cash`() {
        val kenkey = cashEntries.first()
        assertTrue(CashEntries.matches(kenkey, "kenk"))
        assertTrue(CashEntries.matches(kenkey, "food"))
        assertTrue(CashEntries.matches(kenkey, "12"))
        assertTrue(CashEntries.matches(kenkey, "cash"))
        assertTrue(CashEntries.matches(kenkey, "typed"))
        assertFalse(CashEntries.matches(kenkey, "13"))
        assertFalse(CashEntries.matches(kenkey, "trotro"))
        assertTrue(CashEntries.matches(kenkey, "  "))
    }

    // ------------------------------------------------------------------ past reports

    @Test
    fun `a month with only cash appears in past reports`() {
        val past = pastReports(
            emptyList(), emptyList(), accra, today,
            cash = CashBook(listOf(cash(1, day = 10, amount = 700, month = 10))),
        )
        val october = past.months.single { it.period.start == LocalDate.of(2026, 10, 1) }
        assertEquals(700L, october.moneyOut)
    }

    // ------------------------------------------------------------------ backup

    @Test
    fun `cash entries and the starting cash survive a backup round trip`() {
        val start = CashStartEntity(amount = 5_000, setAt = 123L)
        val text = Backup.write(emptyList(), emptyList(), emptyList(), cash = cashEntries, cashStart = start)
        val back = Backup.read(text)
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        // The phone's own row ids are not carried; everything else is.
        assertEquals(cashEntries.map { it.copy(id = 0) }.toSet(), back.cash.map { it.copy(id = 0) }.toSet())
        assertEquals(start, back.cashStart)
    }

    @Test
    fun `a note with a comma, a quote or a formula comes back as typed`() {
        val tricky = cash(1, 5, 100, note = "=1+1, \"rice\"")
        val back = Backup.read(Backup.write(emptyList(), emptyList(), emptyList(), cash = listOf(tricky)))
        assertEquals("=1+1, \"rice\"", back.cash.single().note)
    }

    @Test
    fun `a format 7 backup, from before cash, still restores`() {
        val v8 = Backup.write(listOf(momoRows.first()), emptyList(), emptyList())
        val v7 = v8.replaceFirst("SIKA BACKUP,${Backup.VERSION}", "SIKA BACKUP,7").substringBefore("[cash]")
        val back = Backup.read(v7)
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(1, back.transactions.size)
        assertTrue(back.cash.isEmpty())
        assertNull(back.cashStart)
    }

    @Test
    fun `an unreadable cash row is reported, not guessed`() {
        val text = Backup.write(emptyList(), emptyList(), emptyList(), cash = listOf(cash(1, 5, 100)))
            .replace(",100,", ",lots,")
        val back = Backup.read(text)
        assertTrue(back.cash.isEmpty())
        assertEquals(1, back.problems.size)
    }

    @Test
    fun `a second starting cash in a file is reported and the first is kept`() {
        // ⚠ The extra row goes INSIDE [cash-start]. Since format 9 (PLAN G1) [cash-start] is no
        // longer the last section, so a row tacked onto the end of the file would land under
        // [goal-moves] and be reported as a bad goal amount: the test would still pass, for the
        // wrong reason.
        val text = Backup.write(
            emptyList(), emptyList(), emptyList(),
            cashStart = CashStartEntity(amount = 5_000, setAt = 1),
        ).replaceFirst("[goals]\n", "900,2\n[goals]\n")
        assertTrue("the row must go in before [goals]", text.contains("900,2\n[goals]"))
        val back = Backup.read(text)
        assertEquals(5_000L, back.cashStart?.amount)
        assertEquals(1, back.problems.size)
    }

    /** The mechanical guard BackupTest keeps on transactions, for both cash tables. */
    @Test
    fun `every cash field is in the backup`() {
        val text = Backup.write(
            emptyList(), emptyList(), emptyList(),
            cash = cashEntries, cashStart = CashStartEntity(amount = 1, setAt = 1),
        )
        val lines = text.lines()
        fun header(section: String) = lines[lines.indexOf(section) + 1].split(",").toSet()
        fun fields(c: Class<*>, skip: Set<String>) =
            c.declaredFields.map { it.name }.filterNot { it.contains("$") || it in skip }.toSet()
        // `id` is this phone's own number; the file matches on `uid`. The start has one row, id 1.
        val missingEntry = fields(CashEntryEntity::class.java, setOf("id")) - header("[cash]")
        val missingStart = fields(CashStartEntity::class.java, setOf("id")) - header("[cash-start]")
        assertTrue("CashEntryEntity field(s) not in the backup: $missingEntry", missingEntry.isEmpty())
        assertTrue("CashStartEntity field(s) not in the backup: $missingStart", missingStart.isEmpty())
    }

    // ------------------------------------------------------------------ exports

    @Test
    fun `the CSV gives each source its line, both together, and a typed cash block`() {
        val s = summarise(momoRows, december, accra, today, cash = book)
        val csv = ReportCsv.build(s, accra, today)
        val lines = csv.removePrefix("﻿").split("\r\n")
        assertTrue(lines.contains(ReportCsv.POCKET_HEADER.joinToString(",")))
        assertTrue(lines.contains("MTN MoMo,100.00,50.75,300.00,2,Read from MTN's messages"))
        assertTrue(lines.contains("Physical cash,20.00,15.00,55.00,3,Typed by hand"))
        assertTrue(lines.contains("Both together,120.00,65.75,,5,"))
        assertTrue(lines.contains("Money out,65.75"))
        assertTrue(lines.contains(ReportCsv.CASH_HEADER.joinToString(",")))
        assertTrue(lines.contains("2026-12-05,12:00,Out,12.00,Food,Kenkey,Typed by hand"))
        assertTrue(lines.contains("Cash entries typed by hand,3"))
    }

    @Test
    fun `the CSV of someone who never typed cash has no cash in it`() {
        val csv = ReportCsv.build(summarise(momoRows, december, accra, today), accra, today)
        assertFalse(csv.contains("Physical cash"))
        assertFalse(csv.contains("Both together"))
        assertFalse(csv.contains("Typed by hand"))
    }

    @Test
    fun `the PDF has a section per source, then both together, and marks typed rows`() {
        val s = summarise(momoRows, december, accra, today, cash = book)
        val pdf = ReportPdfContent.from(s, accra, today)
        assertEquals(listOf("MTN MoMo", "Physical cash", "Both together"), pdf.pockets.map { it.name })
        assertEquals("GHS 15.00", pdf.pockets[1].moneyOut)
        assertEquals("Cash left" to "GHS 55.00", pdf.pockets[1].left)
        assertEquals("Typed by hand", pdf.pockets[1].how)
        assertEquals("GHS 65.75", pdf.pockets[2].moneyOut)
        assertEquals(5, pdf.rows.size)
        assertEquals(3, pdf.rows.count { it.typed })
        assertEquals("Cash (typed): Kenkey", pdf.rows.single { it.typed && it.amount == "−GHS 12.00" }.who)
        // Oldest first, MoMo and cash in one time order.
        assertEquals(listOf(false, false, true, true, true), pdf.rows.map { it.typed })
        assertTrue(pdf.made.endsWith("except physical cash, which was typed by hand."))
        assertTrue(pdf.totals.contains("Cash entries typed" to "3"))
    }

    @Test
    fun `the PDF of someone who never typed cash is unchanged`() {
        val pdf = ReportPdfContent.from(summarise(momoRows, december, accra, today), accra, today)
        assertTrue(pdf.pockets.isEmpty())
        assertTrue(pdf.rows.none { it.typed })
        assertNotNull(pdf.made)
        assertFalse(pdf.made.contains("cash"))
    }
}
