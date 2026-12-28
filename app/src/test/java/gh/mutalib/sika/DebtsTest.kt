package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CashStartEntity
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.Pocket
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.Split
import gh.mutalib.sika.ledger.TransactionSearch
import gh.mutalib.sika.ledger.UNCATEGORISED
import gh.mutalib.sika.ledger.inflow
import gh.mutalib.sika.ledger.outflow
import gh.mutalib.sika.ledger.pastReports
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN D1 — who owes whom.
 *
 * Every expected figure is added up by hand in a comment, as in PeriodSummaryTest and CashTest:
 * a test that works its expectation out the way the code does would agree with a bug.
 */
class DebtsTest {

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
        balance: Long? = null,
        label: String? = null,
        who: String = "KWAME CHOP BAR",
        month: Int = 12,
    ) = TransactionEntity(
        id = id,
        txId = "96$id",
        occurredAt = at(day, month),
        direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount,
        fee = fee,
        tax = tax,
        counterparty = who,
        reference = null,
        balanceAfter = balance,
        label = label,
        rawBody = "",
    )

    private var nextId = 1L
    private fun line(
        person: String,
        kind: DebtKind,
        amount: Long,
        txId: String? = null,
        day: Int = 10,
        month: Int = 12,
        note: String? = null,
    ): DebtEntity {
        val id = nextId++
        return DebtEntity(
            id = id, uid = "d$id", person = person, kind = kind, amount = amount,
            occurredAt = at(day, month), txId = txId, note = note, createdAt = at(day, month),
        )
    }

    // The shared bill: he paid GHS 120.00 for three at the chop bar, fee 0.75, tax 0.30 (12105
    // out of MoMo). Ama and Kofi each owe 40.00 of it. His own part: 40.00 + 0.75 + 0.30 = 4105.
    private val bill = momo(1, day = 5, amount = 12_000, fee = 75, tax = 30, label = "Food", balance = 50_000)
    // Allowance in: 300.00.
    private val allowance = momo(2, day = 1, amount = 30_000, dir = Direction.IN, balance = 62_105, who = "MUM")
    // Ama sends 20.00 back on the 8th, then 20.00 more on the 12th.
    private val amaBack1 = momo(3, day = 8, amount = 2_000, dir = Direction.IN, balance = 52_000, who = "AMA OWUSU")
    private val amaBack2 = momo(4, day = 12, amount = 2_000, dir = Direction.IN, balance = 54_000, who = "AMA OWUSU")
    private val rows = listOf(allowance, bill, amaBack1, amaBack2)

    private val lentAma = line("Ama", DebtKind.LENT, 4_000, txId = bill.txId, day = 5)
    private val lentKofi = line("Kofi", DebtKind.LENT, 4_000, txId = bill.txId, day = 5)
    private val repaid1 = line("Ama", DebtKind.REPAID_TO_ME, 2_000, txId = amaBack1.txId, day = 8)
    private val repaid2 = line("ama ", DebtKind.REPAID_TO_ME, 2_000, txId = amaBack2.txId, day = 12)
    private val lines = listOf(lentAma, lentKofi, repaid1, repaid2)
    private val book = DebtBook(lines)

    // ------------------------------------------------------------------ the arithmetic

    @Test
    fun `lending the whole payment takes all of it out of spending, but not the fee`() {
        val row = momo(9, day = 6, amount = 5_000, fee = 50, tax = 25, label = "Transfer")
        val lent = DebtBook(listOf(line("Esi", DebtKind.LENT, 5_000, txId = row.txId)))
        val s = summarise(listOf(row), december, accra, today, debts = lent)
        // 5000 + 50 + 25 = 5075 out of MoMo; 5000 lent; 75 of fees and tax are still his.
        assertEquals(75L, s.moneyOut)
        assertEquals(5_000L, s.debts.lent)
        assertEquals(listOf("Transfer" to 75L), s.slices.map { it.label to it.amount })
    }

    @Test
    fun `lending part of a payment leaves the rest as spending`() {
        val row = momo(9, day = 6, amount = 5_000, label = "Food")
        val lent = DebtBook(listOf(line("Esi", DebtKind.LENT, 1_500, txId = row.txId)))
        val s = summarise(listOf(row), december, accra, today, debts = lent)
        // 5000 − 1500 = 3500
        assertEquals(3_500L, s.moneyOut)
        assertEquals(1_500L, s.debts.lent)
    }

    @Test
    fun `a shared bill lent to two people leaves only his part in Food`() {
        val s = summarise(listOf(bill), december, accra, today, debts = DebtBook(listOf(lentAma, lentKofi)))
        // 12105 − 4000 − 4000 = 4105
        assertEquals(4_105L, s.moneyOut)
        assertEquals(listOf("Food" to 4_105L), s.slices.map { it.label to it.amount })
        assertEquals(8_000L, s.debts.lent)
        assertEquals(listOf("Ama", "Kofi"), s.debtLines.getValue(bill.txId).map { it.person })
    }

    @Test
    fun `being paid back partly then fully settles the person`() {
        val afterFirst = Debts.people(listOf(lentAma, lentKofi, repaid1))
        assertEquals(2_000L, afterFirst.single { it.name == "Ama" }.owedToMe)
        val afterBoth = Debts.people(lines)
        val ama = afterBoth.single { it.key == "AMA" }
        assertEquals(0L, ama.owedToMe)
        assertTrue(ama.settled)
        // Kofi still owes all 40.00, and comes first: open amounts before settled people.
        assertEquals("Kofi", afterBoth.first().name)
        assertEquals(4_000L, afterBoth.first().owedToMe)
        assertEquals(4_000L, book.owedToMe)
        assertEquals(0L, book.iOwe)
    }

    @Test
    fun `a repayment is not money in, and the report says it on its own line`() {
        val s = summarise(rows, december, accra, today, debts = book)
        // Only the allowance: 30000. The two 2000s from Ama are repayments.
        assertEquals(30_000L, s.moneyIn)
        assertEquals(4_000L, s.debts.repaidToMe)
        // A money-in source made only of a repayment has no slice of its own.
        assertEquals(listOf(30_000L), s.sources.map { it.amount })
    }

    @Test
    fun `part of a payment in can be a repayment and the rest stays money in`() {
        val row = momo(9, day = 6, amount = 10_000, dir = Direction.IN, who = "KOFI MENSAH")
        val repay = line("Kofi", DebtKind.REPAID_TO_ME, 4_000, txId = row.txId)
        val s = summarise(listOf(row), december, accra, today, debts = DebtBook(listOf(lentKofi, repay)))
        // 10000 − 4000 = 6000
        assertEquals(6_000L, s.moneyIn)
        assertEquals(4_000L, s.debts.repaidToMe)
    }

    @Test
    fun `names match without case or extra spaces`() {
        assertEquals(Debts.key("  ama   OWUSU "), Debts.key("Ama Owusu"))
        assertEquals("Kofi Mensah", Debts.cleanName("  Kofi    Mensah "))
        assertEquals("Ama Owusu", Debts.titleCase("AMA  OWUSU"))
    }

    // ------------------------------------------------------------------ over-repayment

    @Test
    fun `paying back more than is owed is refused, with what is owed`() {
        val ama40 = listOf(lentAma)
        val row = momo(9, day = 6, amount = 5_000, dir = Direction.IN)
        assertEquals(
            "Ama owes you only GHS 40.00",
            Debts.linkProblem(row, DebtKind.REPAID_TO_ME, listOf(Debts.Part("Ama", 5_000)), ama40, split = false),
        )
        // Exactly what is owed is fine; so is marking only 40.00 of the 50.00 as the repayment.
        assertNull(Debts.linkProblem(row, DebtKind.REPAID_TO_ME, listOf(Debts.Part("Ama", 4_000)), ama40, split = false))
        assertEquals(
            "Esi doesn't owe you anything",
            Debts.linkProblem(row, DebtKind.REPAID_TO_ME, listOf(Debts.Part("Esi", 100)), ama40, split = false),
        )
        assertEquals(
            "You owe Ama only GHS 10.00",
            Debts.typedProblem("ama", "20", DebtKind.REPAID_BY_ME, listOf(line("Ama", DebtKind.BORROWED, 1_000))),
        )
    }

    @Test
    fun `owing and being owed are kept apart, never netted`() {
        val both = listOf(line("Ama", DebtKind.LENT, 4_000), line("Ama", DebtKind.BORROWED, 1_000))
        val ama = Debts.people(both).single()
        assertEquals(4_000L, ama.owedToMe)
        assertEquals(1_000L, ama.iOwe)
        // Paying her back 2000 would be past the 1000 he owes, even though she owes him 4000.
        assertEquals(
            "You owe Ama only GHS 10.00",
            Debts.typedProblem("Ama", "20", DebtKind.REPAID_BY_ME, both),
        )
    }

    @Test
    fun `deleting a loan that was partly paid back is refused`() {
        assertTrue(Debts.deleteProblem(lentAma, listOf(lentAma, repaid1)) != null)
        // Delete the repayment first, then the loan goes.
        assertNull(Debts.deleteProblem(repaid1, listOf(lentAma, repaid1)))
        assertNull(Debts.deleteProblem(lentAma, listOf(lentAma)))
    }

    @Test
    fun `the parts must fit inside the payment and go its way`() {
        assertEquals(
            "That comes to more than GHS 120.00",
            Debts.linkProblem(
                bill, DebtKind.LENT,
                listOf(Debts.Part("Ama", 8_000), Debts.Part("Kofi", 4_001)), emptyList(), split = false,
            ),
        )
        assertEquals(
            "That doesn't fit money going this way",
            Debts.linkProblem(bill, DebtKind.REPAID_TO_ME, listOf(Debts.Part("Ama", 100)), emptyList(), split = false),
        )
        assertEquals(
            "Ama is in the list twice",
            Debts.linkProblem(
                bill, DebtKind.LENT,
                listOf(Debts.Part("Ama", 100), Debts.Part(" AMA", 100)), emptyList(), split = false,
            ),
        )
        assertEquals(
            "Type an amount for each person",
            Debts.linkProblem(
                bill, DebtKind.LENT, listOf(Debts.Part("Ama", 100), Debts.Part("Kofi", null)), emptyList(), split = false,
            ),
        )
        assertEquals(
            "Type who it was",
            Debts.linkProblem(bill, DebtKind.LENT, listOf(Debts.Part("  ", 100)), emptyList(), split = false),
        )
    }

    @Test
    fun `taking the lend off a payment is refused once it was paid back`() {
        // Un-marking the bill (no parts) would leave Ama's 2000 repayment paying back nothing.
        val others = listOf(repaid1)
        assertTrue(Debts.linkProblem(bill, DebtKind.LENT, emptyList(), others, split = false) != null)
        assertNull(Debts.linkProblem(bill, DebtKind.LENT, emptyList(), emptyList(), split = false))
    }

    // ------------------------------------------------------------------ splits (S1)

    @Test
    fun `a split payment can't carry a loan, and a loan wins over a damaged split`() {
        assertEquals(
            "This payment is split into items. Remove the split first.",
            Debts.linkProblem(bill, DebtKind.LENT, listOf(Debts.Part("Ama", 100)), emptyList(), split = true),
        )
        val extra = ItemEntity(id = 1, transactionId = bill.id, position = 2, name = "Drink", label = "Treats", amount = 1_000)
        // Lent 8000: the split is ignored and the payment's own category keeps 4105.
        assertEquals(listOf("Food" to 4_105L), Split.byCategory(bill, listOf(extra), lent = 8_000))
        // No loan: the split is used as before. 12105 − 1000 = 11105 on Food, 1000 on Treats.
        assertEquals(listOf("Food" to 11_105L, "Treats" to 1_000L), Split.byCategory(bill, listOf(extra)))
    }

    // ------------------------------------------------------------------ damaged data

    @Test
    fun `lines that don't fit their payment are ignored, never trusted`() {
        val tooMuch = DebtBook(listOf(line("Ama", DebtKind.LENT, 12_001, txId = bill.txId)))
        val wrongWay = DebtBook(listOf(line("Ama", DebtKind.REPAID_TO_ME, 100, txId = bill.txId)))
        val plain = summarise(listOf(bill), december, accra, today)
        assertEquals(plain.moneyOut, summarise(listOf(bill), december, accra, today, debts = tooMuch).moneyOut)
        assertEquals(plain.moneyOut, summarise(listOf(bill), december, accra, today, debts = wrongWay).moneyOut)
        assertTrue(summarise(listOf(bill), december, accra, today, debts = tooMuch).debts.isEmpty)
    }

    // ------------------------------------------------------------------ lent is not spending

    @Test
    fun `lent money never counts toward a limit`() {
        val cats = listOf(CategoryEntity(name = "Food", sortOrder = 1, monthlyLimit = 5_000L))
        val withDebts = Budget.thisMonth(listOf(bill), cats, today, accra, debts = book).single()
        val without = Budget.thisMonth(listOf(bill), cats, today, accra).single()
        // 4105 of 5000 with the loans out; 12105 without.
        assertEquals(4_105L, withDebts.spent)
        assertEquals(12_105L, without.spent)
    }

    @Test
    fun `the total insight counts only his own spending`() {
        val november = momo(8, day = 10, amount = 4_000, label = "Food", month = 11)
        val s = summarise(listOf(bill, november), december, accra, today, debts = book)
        val total = Insights.of(s, today).first { it.kind == Insights.Kind.TOTAL }
        assertTrue(total.text, total.text.contains("GHS 41.05"))
        assertFalse(total.text, total.text.contains("GHS 121.05"))
    }

    @Test
    fun `the bars still add up to total spent`() {
        val s = summarise(rows, december, accra, today, debts = book)
        assertEquals(s.moneyOut, s.buckets.sumOf { it.amount })
        assertEquals(s.moneyIn, s.buckets.sumOf { it.moneyIn })
        assertEquals(s.moneyOut, s.slices.sumOf { it.amount })
    }

    @Test
    fun `past reports use the same totals`() {
        val past = pastReports(rows, emptyList(), accra, debts = book, today = today)
        val dec = past.months.first()
        assertEquals(4_105L, dec.moneyOut)
    }

    // ------------------------------------------------------------------ totals add up

    @Test
    fun `every cedi MoMo moved is in the report, spending or debt`() {
        val s = summarise(rows, december, accra, today, debts = book)
        val momoOut = rows.filter { it.direction == Direction.OUT }.sumOf { it.outflow() }
        val momoIn = rows.filter { it.direction == Direction.IN }.sumOf { it.inflow() }
        val pocket = s.pockets.single { it.pocket == Pocket.MTN_MOMO }
        // 12105 = 4105 spent + 8000 lent; 34000 = 30000 in + 4000 paid back.
        assertEquals(momoOut, pocket.moneyOut + pocket.debtOut)
        assertEquals(momoIn, pocket.moneyIn + pocket.debtIn)
        assertEquals(momoOut, s.moneyOut + s.debts.moneyOut)
        assertEquals(momoIn, s.moneyIn + s.debts.moneyIn)
    }

    @Test
    fun `with cash too, the pockets still add up to the headline`() {
        val cash = CashBook(
            listOf(CashEntryEntity(id = 1, uid = "c1", occurredAt = at(6), direction = Direction.OUT, amount = 500, label = "Food", createdAt = at(6))),
            CashStartEntity(amount = 2_000, setAt = at(1)),
        )
        val s = summarise(rows, december, accra, today, cash = cash, debts = book)
        assertEquals(s.moneyOut, s.pockets.sumOf { it.moneyOut })
        assertEquals(s.moneyIn, s.pockets.sumOf { it.moneyIn })
        // 4105 MoMo + 500 cash
        assertEquals(4_605L, s.moneyOut)
        // A typed loan isn't a cash pocket movement either.
        assertEquals(0L, s.pockets.single { it.pocket == Pocket.CASH }.debtOut)
    }

    @Test
    fun `no debts means every figure is exactly as before D1`() {
        val without = summarise(rows, december, accra, today)
        val empty = summarise(rows, december, accra, today, debts = DebtBook.EMPTY)
        assertEquals(without, empty)
        assertTrue(without.debts.isEmpty)
        assertFalse(without.hasDebts)
    }

    @Test
    fun `the CSV says what was lent and paid back, outside the two totals, and lists every line`() {
        val typed = line("Yaw", DebtKind.BORROWED, 1_500, day = 9, note = "=cmd")
        val s = summarise(rows, december, accra, today, debts = DebtBook(lines + typed))
        val csvLines = ReportCsv.build(s, accra, today).removePrefix("﻿").split("\r\n")
        assertTrue(csvLines.contains("Money out,41.05"))
        assertTrue(csvLines.contains("Money in,300.00"))
        assertTrue(csvLines.contains("Lent (not in money out),80.00"))
        assertTrue(csvLines.contains("Paid back to you (not in money in),40.00"))
        assertTrue(csvLines.contains(ReportCsv.DEBT_HEADER.joinToString(",")))
        assertTrue(csvLines.contains("2026-12-05,Ama,You lent,40.00,,Part of a payment,961"))
        // A typed line is listed and marked, and its note is guarded against formulas.
        assertTrue(csvLines.contains("2026-12-09,Yaw,You borrowed,15.00,'=cmd,Typed by hand,"))
    }

    @Test
    fun `the CSV and PDF of someone who never marked a debt have none of it`() {
        val s = summarise(rows, december, accra, today)
        val csv = ReportCsv.build(s, accra, today)
        assertFalse(csv.contains("Lent"))
        assertFalse(csv.contains("Debt date"))
        val pdf = ReportPdfContent.from(s, accra, today)
        assertTrue(pdf.totals.none { it.first == "Lent" })
        assertTrue(ReportPdfContent.debtNotes(s).isEmpty())
    }

    @Test
    fun `the PDF puts lent and paid back beside the totals and names the people on the row`() {
        val s = summarise(rows, december, accra, today, debts = book)
        val pdf = ReportPdfContent.from(s, accra, today)
        assertTrue(pdf.totals.contains("Money out" to "GHS 41.05"))
        assertTrue(pdf.totals.contains("Lent" to "GHS 80.00"))
        assertTrue(pdf.totals.contains("Paid back to you" to "GHS 40.00"))
        assertEquals("Food · Lent to Ama + Kofi", pdf.rows.single { it.amount == "−GHS 121.05" }.category)
        // The statement keeps the whole payment: it is what left MoMo.
        assertTrue(pdf.notes.any { it.contains("GHS 80.00 you lent or paid back") })
        assertTrue(pdf.notes.any { it.contains("GHS 40.00 paid back to you") })
    }

    // ------------------------------------------------------------------ reconciliation

    @Test
    fun `debts never reach the balance, the fees or the payees`() {
        val without = summarise(rows, december, accra, today)
        val with = summarise(rows, december, accra, today, debts = book)
        assertEquals(without.closingBalance, with.closingBalance)
        assertEquals(without.balanceLine, with.balanceLine)
        assertEquals(without.feesPaid, with.feesPaid)
        assertEquals(without.taxPaid, with.taxPaid)
        assertEquals(without.payees, with.payees)
        assertEquals(without.rows, with.rows)
        assertEquals(without.unexplainedGapOut, with.unexplainedGapOut)
    }

    /** The structural half: reconciliation code can't see a debt unless someone imports it. */
    @Test
    fun `the reconciliation, gap, sweep and SMS code never mentions debts`() {
        val momoOnly = listOf(
            "ledger/Reconciler.kt", "ledger/ReconcilePass.kt", "notify/GapAlert.kt",
            "sms/Sweeper.kt", "sms/SmsIngest.kt", "sms/SmsReceiver.kt", "sms/SmsInbox.kt",
            "ui/home/GapCard.kt", "ui/settings/ReviewQueueScreen.kt",
        )
        momoOnly.forEach { path ->
            val file = File("src/main/java/gh/mutalib/sika/$path")
            assertTrue("missing ${file.absolutePath}: the guard would pass without looking", file.exists())
            val text = file.readText()
            listOf("Debt", "debt").forEach { word -> assertFalse("$path mentions $word", text.contains(word)) }
        }
    }

    /**
     * Every place that adds up money from the ledger must pass the debts, or Home, the limits,
     * the alerts and the monthly notification would quietly count lent money as spent again.
     */
    @Test
    fun `every caller of summarise passes the debts`() {
        val callers = listOf(
            "ledger/Budget.kt", "notify/BudgetAlert.kt", "notify/MonthlyReport.kt",
            "notify/TermAlertReceiver.kt", "ui/home/HomeFold.kt", "ui/report/ReportViewModel.kt",
            // PLAN W1: Home's month figure moved here so the widget reads the same call.
            "ledger/HomeFigures.kt",
        )
        callers.forEach { path ->
            val text = File("src/main/java/gh/mutalib/sika/$path").readText()
            assertTrue("$path doesn't pass debts", text.contains("debts"))
        }
        // And nothing else calls it without being on that list.
        val main = File("src/main/java/gh/mutalib/sika")
        val calling = main.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { f -> Regex("""\bsummarise\(\s*(all|rows|demo|all,)""").containsMatchIn(f.readText()) }
            .map { it.relativeTo(main).invariantSeparatorsPath }
            .toSet()
        assertTrue("unlisted callers: ${calling - callers.toSet() - setOf("ledger/PastReports.kt", "ledger/Summarise.kt")}", (calling - callers.toSet() - setOf("ledger/PastReports.kt", "ledger/Summarise.kt")).isEmpty())
    }

    // ------------------------------------------------------------------ typed debts

    @Test
    fun `a typed debt is in the book but moves no total`() {
        val typed = listOf(line("Yaw", DebtKind.BORROWED, 1_500), line("Esi", DebtKind.LENT, 2_000))
        val without = summarise(rows, december, accra, today)
        val with = summarise(rows, december, accra, today, debts = DebtBook(typed))
        assertEquals(without.moneyOut, with.moneyOut)
        assertEquals(without.moneyIn, with.moneyIn)
        assertEquals(without.pockets, with.pockets)
        assertTrue(with.debts.isEmpty)
        assertEquals(2, with.typedDebts.size)
        val people = DebtBook(typed).people
        assertEquals(2_000L, people.single { it.name == "Esi" }.owedToMe)
        assertEquals(1_500L, people.single { it.name == "Yaw" }.iOwe)
    }

    @Test
    fun `a typed debt settled in two parts`() {
        val borrowed = line("Yaw", DebtKind.BORROWED, 1_500)
        assertNull(Debts.typedProblem("Yaw", "5", DebtKind.REPAID_BY_ME, listOf(borrowed)))
        val half = line("Yaw", DebtKind.REPAID_BY_ME, 500)
        assertEquals(1_000L, Debts.people(listOf(borrowed, half)).single().iOwe)
        assertEquals("You owe Yaw only GHS 10.00", Debts.typedProblem("Yaw", "10.01", DebtKind.REPAID_BY_ME, listOf(borrowed, half)))
        val rest = line("Yaw", DebtKind.REPAID_BY_ME, 1_000)
        assertTrue(Debts.people(listOf(borrowed, half, rest)).single().settled)
    }

    @Test
    fun `the typed form says why it can't save`() {
        assertEquals("Type who it was", Debts.typedProblem(" ", "5", DebtKind.LENT, emptyList()))
        assertEquals("Type how much", Debts.typedProblem("Ama", "", DebtKind.LENT, emptyList()))
        assertEquals("That isn't an amount Finotra can read", Debts.typedProblem("Ama", "abc", DebtKind.LENT, emptyList()))
        assertNull(Debts.typedProblem("Ama", "5", DebtKind.LENT, emptyList()))
    }

    // ------------------------------------------------------------------ words, search

    @Test
    fun `a row says who it was lent to or paid back by`() {
        assertEquals("Lent to Ama + Kofi", Debts.rowText(listOf(lentAma, lentKofi)))
        assertEquals("Lent to Ama + 2 more", Debts.rowText(listOf(lentAma, lentKofi, line("Esi", DebtKind.LENT, 1))))
        assertEquals("Ama paid you back", Debts.rowText(listOf(repaid1)))
        assertNull(Debts.rowText(emptyList()))
    }

    @Test
    fun `suggestions put who owes him first for a repayment, then the MoMo name`() {
        val people = Debts.people(listOf(lentAma, lentKofi, repaid1, repaid2, line("Yaw", DebtKind.BORROWED, 500)))
        // Ama is settled, so only Kofi owes; the payment came from AMA OWUSU, offered as typed.
        assertEquals(listOf("Kofi", "Ama Owusu"), Debts.suggestions(people, DebtKind.REPAID_TO_ME, "AMA OWUSU"))
        // The MoMo name that IS a person already in the book comes first and only once.
        assertEquals("Kofi", Debts.suggestions(people, DebtKind.LENT, "KOFI").first())
        assertEquals(1, Debts.suggestions(people, DebtKind.LENT, "KOFI").count { Debts.key(it) == "KOFI" })
    }

    @Test
    fun `search finds a payment by who it was lent to, and people by name`() {
        assertTrue(TransactionSearch.matches(bill, "ama", people = listOf("Ama", "Kofi")))
        assertTrue(TransactionSearch.matches(bill, "KOF", people = listOf("Ama", "Kofi")))
        assertFalse(TransactionSearch.matches(bill, "esi", people = listOf("Ama", "Kofi")))
        val people = Debts.people(lines)
        assertEquals(listOf("Kofi"), Debts.search(people, "kof").map { it.name })
        assertEquals(2, Debts.search(people, "  ").size)
    }

    // ------------------------------------------------------------------ backup

    @Test
    fun `debts survive a backup round trip`() {
        val typed = line("Kwesi, \"KB\"", DebtKind.BORROWED, 2_500, note = "=SUM(A1)")
        val all = lines + typed
        val back = Backup.read(Backup.write(rows, emptyList(), emptyList(), debts = all))
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(all.map { it.copy(id = 0, person = Debts.cleanName(it.person)) }.sortedBy { it.uid }, back.debts.sortedBy { it.uid })
        assertEquals("=SUM(A1)", back.debts.single { it.uid == typed.uid }.note)
        assertNull(back.debts.single { it.uid == typed.uid }.txId)
        assertEquals(bill.txId, back.debts.single { it.uid == lentAma.uid }.txId)
        // The balances, worked out from the file alone, match.
        assertEquals(4_000L, DebtBook(back.debts).owedToMe)
        assertEquals(2_500L, DebtBook(back.debts).iOwe)
    }

    @Test
    fun `a debt comes before the repayment that pays it, so a restore in file order never refuses one`() {
        // A repayment dated BEFORE its loan (he typed the loan a day late) still restores: the
        // file and the restore put loans first. Here, the order the file writes.
        val repay = line("Ama", DebtKind.REPAID_TO_ME, 1_000, day = 3)
        val loan = line("Ama", DebtKind.LENT, 1_000, day = 3)
        val text = Backup.write(emptyList(), emptyList(), emptyList(), debts = listOf(repay, loan))
        val back = Backup.read(text).debts
        assertEquals(listOf(DebtKind.LENT, DebtKind.REPAID_TO_ME), back.map { it.kind })
    }

    @Test
    fun `a format 9 backup, from before debts, still restores`() {
        val v10 = Backup.write(rows, emptyList(), emptyList(), debts = lines)
        val v9 = v10.replaceFirst("SIKA BACKUP,${Backup.VERSION}", "SIKA BACKUP,9").substringBefore("[debts]")
        val back = Backup.read(v9)
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(4, back.transactions.size)
        assertTrue(back.debts.isEmpty())
    }

    @Test
    fun `older formats with no debts section restore too`() {
        val v5 = "SIKA BACKUP,5\n[transactions]\n" +
            "txId,occurredAt,direction,shape,amount,fee,tax,counterparty,reference,balanceAfter," +
            "label,labelSource,note,parsedOk,reconciled,rawBody,gapNote,gapAmount,gapCategory\n" +
            "tx1,1000,OUT,PAYMENT_MADE,3000,30,15,SHOPRITE,,900,Food,MANUAL,Rice,1,OK,body,,,\n"
        val back = Backup.read(v5)
        assertNull(back.fatal)
        assertTrue(back.debts.isEmpty())
        assertEquals(1, back.transactions.size)
    }

    @Test
    fun `an unreadable debt is reported, not guessed`() {
        val text = Backup.write(emptyList(), emptyList(), emptyList(), debts = listOf(lentAma, lentKofi, repaid1))
            .replace("d1,Ama,LENT,4000", "d1,Ama,GIFTED,4000")
            .replace("d2,Kofi,LENT,4000", "d2,Kofi,LENT,-40")
        val back = Backup.read(text)
        assertEquals(listOf("d3"), back.debts.map { it.uid })
        assertEquals(2, back.problems.size)
    }

    /** The mechanical guard BackupTest keeps on transactions, for debts. */
    @Test
    fun `every debt field is in the backup`() {
        val text = Backup.write(emptyList(), emptyList(), emptyList(), debts = lines)
        val textLines = text.lines()
        val header = textLines[textLines.indexOf("[debts]") + 1].split(",").toSet()
        val fields = DebtEntity::class.java.declaredFields.map { it.name }
            .filterNot { it.contains("$") || it == "id" }.toSet()
        val missing = fields - header
        assertTrue("DebtEntity field(s) not in the backup: $missing", missing.isEmpty())
    }

    @Test
    fun `debts sit after the goal sections, at the end of the file`() {
        val text = Backup.write(emptyList(), emptyList(), emptyList(), debts = lines)
        assertTrue(text.indexOf("[goal-moves]") < text.indexOf("[debts]"))
        assertEquals(14, Backup.VERSION)
    }

    @Test
    fun `restoring the same lines twice is the same set`() {
        // The database half (IGNORE on the unique uid) is in DebtDaoTest on a device; here, the
        // file half: two reads of one file give identical lines, uid for uid.
        val text = Backup.write(rows, emptyList(), emptyList(), debts = lines)
        assertEquals(Backup.read(text).debts, Backup.read(text).debts)
        assertEquals(lines.map { it.uid }.toSet(), Backup.read(text).debts.map { it.uid }.toSet())
    }

    @Test
    fun `fully lent with no category, the fee is all that's uncategorised`() {
        val row = momo(9, day = 6, amount = 5_000, fee = 50)
        val s = summarise(listOf(row), december, accra, today, debts = DebtBook(listOf(line("Esi", DebtKind.LENT, 5_000, txId = row.txId))))
        assertEquals(listOf(UNCATEGORISED to 50L), s.slices.map { it.label to it.amount })
    }
}
