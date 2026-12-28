package gh.mutalib.sika

import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.HomeFigures
import gh.mutalib.sika.ledger.MOVED_LABEL
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.Pocket
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.countedInflow
import gh.mutalib.sika.ledger.noMessage
import gh.mutalib.sika.ledger.countedOutflow
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.ledger.unmovedNote
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.ApprovedSenders
import gh.mutalib.sika.sms.SmsInbox
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-4 and W2-5 — what more wallets do to the totals, the read gate and the exports.
 *
 * Every expected figure is added up by hand in a comment, as in PeriodSummaryTest. All values
 * are placeholders.
 */
class WalletTotalsTest {

    private val accra: ZoneId = ZoneId.of("Africa/Accra")
    private val december = Period.monthOf(LocalDate.of(2026, 12, 15))
    private val today = LocalDate.of(2026, 12, 20)

    private fun at(day: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 12, day, 12, minute).atZone(accra).toInstant().toEpochMilli()

    private fun tx(
        id: Long,
        day: Int,
        amount: Long,
        dir: Direction = Direction.OUT,
        fee: Long = 0,
        wallet: Wallet = Wallet.MTN,
        account: String? = null,
        balance: Long? = null,
        shape: Shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        who: String = "KOFI SHOP",
        label: String? = null,
        minute: Int = 0,
    ) = TransactionEntity(
        id = id,
        txId = "${wallet.name}:$id",
        occurredAt = at(day, minute),
        direction = dir,
        shape = shape,
        amount = amount,
        fee = fee,
        tax = if (wallet == Wallet.MTN) 0L else null,
        counterparty = who,
        reference = null,
        balanceAfter = balance,
        label = label,
        rawBody = "",
        wallet = wallet,
        account = account,
    )

    // MTN: paid a shop 39.00 (fee 0.40); moved 28.00 (fee 0.20) to his Telecel.
    private val shop = tx(1, 5, 3_900, fee = 40, balance = 52_340, label = "Food")
    private val moveOut = tx(2, 6, 2_800, fee = 20, balance = 49_180, who = "TELECEL PUSH")
        .copy(moveWith = "TELECEL:3")
    // Telecel: the 28.00 arriving; then a 45.00 bundle.
    private val moveIn = tx(3, 6, 2_800, dir = Direction.IN, wallet = Wallet.TELECEL, balance = 6_410, minute = 1)
        .copy(moveWith = "MTN:2", shape = Shape.TELECEL_RECEIVED)
    private val bundle = tx(4, 7, 4_500, wallet = Wallet.TELECEL, balance = 1_910, shape = Shape.TELECEL_BUNDLE)
    // GCB, two accounts: a 24.00 charge that moved nothing (greyed), a real 26.00 card payment,
    // and a 42.00 credit on the second account.
    private val unmoved = tx(5, 8, 2_400, wallet = Wallet.GCB, account = "XXXX0001", balance = -870, shape = Shape.GCB_DEBITED)
        .copy(reconciled = Reconciled.UNMOVED)
    private val card = tx(6, 9, 2_600, wallet = Wallet.GCB, account = "XXXX0001", balance = 8_800, shape = Shape.GCB_DEBITED)
    private val credit = tx(7, 9, 4_200, dir = Direction.IN, wallet = Wallet.GCB, account = "XXXX0002", balance = 6_340, shape = Shape.GCB_CREDITED, minute = 5)

    private val rows = listOf(shop, moveOut, moveIn, bundle, unmoved, card, credit)

    // ---- one row ------------------------------------------------------------------------------

    @Test
    fun `what each kind of row counts as`() {
        assertEquals(3_940L, shop.countedOutflow())
        assertEquals("an own move keeps only its fee", 20L, moveOut.countedOutflow())
        assertEquals(0L, moveIn.countedInflow())
        assertEquals("a greyed bank debit adds nothing", 0L, unmoved.countedOutflow())
        assertEquals("…until he taps Count it", 2_400L, unmoved.copy(countAnyway = true).countedOutflow())
        assertEquals("GCB said debited, but your balance didn't change", unmovedNote(unmoved))
    }

    @Test
    fun `neither kind waits for a category`() {
        assertFalse(HomeFigures.needsCategory(unmoved))
        assertFalse(HomeFigures.needsCategory(moveOut))
        assertTrue(HomeFigures.needsCategory(card))
        assertTrue(HomeFigures.needsCategory(unmoved.copy(countAnyway = true)))
    }

    // ---- the totals ---------------------------------------------------------------------------

    @Test
    fun `moves and greyed debits are listed but stay out of money in and out`() {
        val s = summarise(rows, december, accra, today)
        // Out: shop 39.40 + move fee 0.20 + bundle 45.00 + card 26.00 = 110.60. Not the 28.00
        // moved, not the 24.00 that moved nothing.
        assertEquals(11_060L, s.moneyOut)
        // In: GCB credit 42.00 only. The 28.00 that arrived on Telecel came from his own MTN.
        assertEquals(4_200L, s.moneyIn)
        assertEquals(2_800L, s.moved)
        assertEquals(2_800L, s.movedIn)
        assertEquals(2_400L, s.notCounted)
        assertEquals(1, s.notCountedRows)
        // Every row is still listed: nothing disappears, the greyed one included.
        assertEquals(7, s.rows.size)
        // Moving money to himself is not paying anyone.
        assertFalse(s.payees.any { it.name == "TELECEL PUSH" })
    }

    @Test
    fun `Count it puts the greyed debit back in every total`() {
        val counted = rows.map { if (it.id == 5L) it.copy(countAnyway = true) else it }
        val s = summarise(counted, december, accra, today)
        assertEquals(11_060L + 2_400L, s.moneyOut)
        assertEquals(0L, s.notCounted)
    }

    @Test
    fun `an undone move counts as ordinary spending and money in again`() {
        val undone = rows.map { if (it.id == 2L || it.id == 3L) it.copy(moveWith = null, moveUndone = true) else it }
        val s = summarise(undone, december, accra, today)
        assertEquals(11_060L + 2_800L, s.moneyOut)
        assertEquals(4_200L + 2_800L, s.moneyIn)
        assertEquals(0L, s.moved)
    }

    @Test
    fun `the move's fee is filed like any payment, never the amount`() {
        val s = summarise(rows, december, accra, today)
        // Uncategorised: move fee 0.20 + bundle 45.00 + card 26.00 = 71.20. Food: 39.40.
        val byLabel = s.slices.associate { it.label to it.amount }
        assertEquals(3_940L, byLabel["Food"])
        assertEquals(7_120L, byLabel.values.sum() - 3_940L)
    }

    @Test
    fun `one source per wallet, in order, adding up to the totals`() {
        val s = summarise(rows, december, accra, today)
        assertEquals(listOf(Pocket.MTN_MOMO, Pocket.TELECEL, Pocket.GCB), s.pockets.map { it.pocket })
        assertEquals(s.moneyOut, s.pockets.sumOf { it.moneyOut })
        assertEquals(s.moneyIn, s.pockets.sumOf { it.moneyIn })
        // MTN 39.40 + 0.20; Telecel 45.00; GCB 26.00.
        assertEquals(listOf(3_960L, 4_500L, 2_600L), s.pockets.map { it.moneyOut })
        // GCB's two accounts each end on their own balance: 88.00 + 63.40.
        assertEquals(15_140L, s.pockets[2].left)
        assertEquals(1_910L, s.pockets[1].left)
        // Home's balance stays MTN's (W2-6 redesigns it): the newest MTN balance, 491.80.
        assertEquals(49_180L, s.closingBalance)
        assertTrue(s.hasSources)
    }

    @Test
    fun `MTN alone reads exactly as before - one source, no By source`() {
        val s = summarise(listOf(shop), december, accra, today)
        assertEquals(listOf(Pocket.MTN_MOMO), s.pockets.map { it.pocket })
        assertFalse(s.hasSources)
        assertFalse(s.hasMoves)
    }

    @Test
    fun `each balance line is one chain, never two wallets mixed`() {
        val s = summarise(rows, december, accra, today)
        assertEquals(setOf("MTN", "TELECEL", "GCB:XXXX0001", "GCB:XXXX0002"), s.balanceLines.keys)
        assertEquals(s.balanceLine, s.balanceLines["MTN"])
    }

    /** What the report draws for one choice: the same rows the report view model folds. */
    private fun report(choice: AccountChoice) =
        summarise(Accounts.view(rows, CashBook.EMPTY, choice).rows, december, accra, today)

    @Test
    fun `the balance line is the chosen account's, never MTN's while GCB is chosen`() {
        // All: seven rows on four accounts. One line only, MTN's, and it says so.
        val all = report(AccountChoice.All)
        assertEquals(listOf(52_340L, 49_180L), all.balanceLine.map { it.balance })
        assertEquals(AccountChoice.One(Wallet.MTN), all.balanceOf)
        // MTN: the same line.
        assertEquals(all.balanceLine, report(AccountChoice.One(Wallet.MTN)).balanceLine)
        // GCB's first account: its own two printed balances. Before W2-7 this was empty and the
        // screen said "MTN printed no balance".
        val gcb = report(AccountChoice.One(Wallet.GCB, "XXXX0001"))
        assertEquals(listOf(-870L, 8_800L), gcb.balanceLine.map { it.balance })
        assertEquals(AccountChoice.One(Wallet.GCB, "XXXX0001"), gcb.balanceOf)
        // The second account and Telecel likewise, each alone.
        assertEquals(listOf(6_340L), report(AccountChoice.One(Wallet.GCB, "XXXX0002")).balanceLine.map { it.balance })
        assertEquals(listOf(6_410L, 1_910L), report(AccountChoice.One(Wallet.TELECEL)).balanceLine.map { it.balance })
        // Cash has no printed balance at all.
        assertTrue(report(AccountChoice.Cash).balanceLine.isEmpty())
        assertEquals(null, report(AccountChoice.Cash).balanceOf)
    }

    @Test
    fun `without MTN, All draws the account with the most balances, still only one`() {
        val s = summarise(listOf(moveIn, bundle, credit), december, accra, today)
        assertEquals(AccountChoice.One(Wallet.TELECEL), s.balanceOf)
        assertEquals(listOf(6_410L, 1_910L), s.balanceLine.map { it.balance })
    }

    @Test
    fun `a gap names the sender that sent nothing, and no one when there are several`() {
        // GCB's balance fell by 7.13 with no text; MTN's by 4.29.
        val gcbGap = card.copy(reconciled = Reconciled.GAP, gapAmount = -713)
        val mtnGap = shop.copy(reconciled = Reconciled.GAP, gapAmount = -429)
        val one = summarise(listOf(shop, gcbGap), december, accra, today)
        assertEquals(713L, one.unexplainedGapOut)
        assertEquals("GCB", one.unexplainedFrom)
        assertEquals("no message from GCB", noMessage(one.unexplainedFrom))
        val both = summarise(listOf(mtnGap, gcbGap), december, accra, today)
        assertEquals(1_142L, both.unexplainedGapOut)
        assertEquals(null, both.unexplainedFrom)
        assertEquals("no message", noMessage(both.unexplainedFrom))
        // Filed from memory: the category carries whose messages were missing too.
        val filed = summarise(
            listOf(shop, gcbGap.copy(gapCategory = "Food"), mtnGap.copy(id = 9, gapCategory = "Data")),
            december, accra, today,
        )
        assertEquals("GCB", filed.slices.single { it.label == "Food" }.rememberedFrom)
        assertEquals("MTN", filed.slices.single { it.label == "Data" }.rememberedFrom)
        assertEquals(null, filed.rememberedFrom)
    }

    @Test
    fun `fees and tax are every wallet's in view, and only its own on one account`() {
        val withFee = rows.map { if (it.id == 6L) it.copy(fee = 75) else it }
        // MTN 0.40 + 0.20, GCB 0.75.
        assertEquals(135L, summarise(withFee, december, accra, today).feesPaid)
        val gcb = Accounts.view(withFee, CashBook.EMPTY, AccountChoice.One(Wallet.GCB, "XXXX0001")).rows
        assertEquals(75L, summarise(gcb, december, accra, today).feesPaid)
        // And a GCB report has one source, not a second line saying MTN moved nothing.
        assertEquals(listOf(Pocket.GCB), summarise(gcb, december, accra, today).pockets.map { it.pocket })
    }

    // ---- the exports ---------------------------------------------------------------------------

    @Test
    fun `the CSV carries the wallet, whether each row counted, and a line per source`() {
        val s = summarise(rows, december, accra, today)
        val lines = ReportCsv.build(s, accra, today).removePrefix("﻿").split("\r\n")
        assertTrue(lines.contains("Telecel Cash,0.00,45.00,19.10,2,Read from Telecel's messages"))
        assertTrue(lines.contains("All together,42.00,110.60,,7,"))
        assertTrue(lines.contains("$MOVED_LABEL (not in money out or in),28.00"))
        val header = lines.indexOf(ReportCsv.HEADER.joinToString(","))
        val body = lines.drop(header + 1).takeWhile { it.isNotEmpty() }
        assertTrue(body.any { it.endsWith(",GCB Bank,No: balance didn't change") })
        assertTrue(body.any { it.endsWith(",MTN MoMo,Fee only: $MOVED_LABEL") })
        assertTrue(body.any { it.endsWith(",Telecel Cash,No: $MOVED_LABEL") })
        assertTrue(body.any { it.endsWith(",MTN MoMo,Yes") })
    }

    @Test
    fun `the CSV shows only an id the sender wrote, and a debt shows its payment's`() {
        val given = tx(1, 5, 1_000, wallet = Wallet.OTHER).copy(txId = "OTHER:SUSUBOX:AB0011", sender = "SUSUBOX")
        val made = tx(2, 6, 2_000, wallet = Wallet.OTHER).copy(txId = "OTHER:SUSUBOX:1733|OUT|2000", sender = "SUSUBOX")
        val lent = DebtEntity(
            uid = "d1", person = "Esi", kind = DebtKind.LENT, amount = 1_000,
            occurredAt = at(5), txId = given.txId, createdAt = at(5),
        )
        val s = summarise(listOf(given, made), december, accra, today, debts = DebtBook(listOf(lent)))
        val lines = ReportCsv.build(s, accra, today).removePrefix("\uFEFF").split("\r\n").map { it.split(",") }
        val id = ReportCsv.HEADER.indexOf("Transaction ID")
        val header = lines.indexOf(ReportCsv.HEADER)
        assertEquals(listOf("AB0011", ""), lines.subList(header + 1, header + 3).map { it[id] })
        assertEquals("AB0011", lines[lines.indexOf(ReportCsv.DEBT_HEADER) + 1].last())
    }

    @Test
    fun `each source says how it was recorded, in proper English`() {
        assertEquals("Read from MTN's messages", Pocket.MTN_MOMO.how)
        assertEquals("Read from other senders' messages", Pocket.OTHER.how)
        assertEquals("Typed by hand", Pocket.CASH.how)
    }

    @Test
    fun `the PDF names each source and each row's wallet`() {
        val pdf = ReportPdfContent.from(summarise(rows, december, accra, today), accra, today)
        assertEquals(listOf("MTN MoMo", "Telecel Cash", "GCB Bank", "All together"), pdf.pockets.map { it.name })
        assertTrue(pdf.rows.any { it.who.startsWith("GCB · ") && it.category == "Not counted: balance didn't change" })
        assertTrue(pdf.rows.any { it.who.startsWith("Telecel · ") && it.category == MOVED_LABEL })
        assertTrue(pdf.totals.contains(MOVED_LABEL to "GHS 28.00"))
    }

    // ---- the read gate --------------------------------------------------------------------------

    @Test
    fun `the four approved senders are read, exactly, and nothing else`() {
        assertEquals(listOf("MobileMoney", "T-CASH", "GCB Bank", "CalBank"), ApprovedSenders.BUILT_IN)
        listOf("MobileMoney", "T-CASH", "GCB Bank", "CalBank", "t-cash", " GCB Bank ").forEach {
            assertTrue(it, ApprovedSenders.isApproved(it))
        }
        // The networks' advert and notice senders, a lookalike, a person, and nothing at all.
        listOf("T Cash", "Telecel", "MTN", "GCB", "GTBank", "MobileMoneyX", "+233200000000", "", null).forEach {
            assertFalse("$it", ApprovedSenders.isApproved(it))
        }
    }

    @Test
    fun `a sender he ticks later joins the same single list`() {
        assertFalse(ApprovedSenders.isApproved("SampleBank"))
        assertTrue(ApprovedSenders.isApproved("SampleBank", extra = listOf("SampleBank")))
        assertEquals(5, ApprovedSenders.list(extra = listOf("SampleBank", "calbank")).size)
    }

    @Test
    fun `a Telecel text's send time is put right by the whole hours its network is behind`() {
        val sent = 1_766_000_000_000L
        // Telecel's network clock runs two whole hours behind; delivery took 37 seconds.
        val stored = sent + 7_200_000L + 37_000L
        assertEquals(sent + 7_200_000L, SmsInbox.timeFor("T-CASH", dateSent = sent, date = stored))
        // Some of its texts carry the right time: then it is used as it is.
        assertEquals(sent, SmsInbox.timeFor("T-CASH", dateSent = sent, date = sent + 37_000L))
        // Neither (the phone was off for a while): when the phone got it.
        assertEquals(sent + 5_000_000L, SmsInbox.timeFor("T-CASH", dateSent = sent, date = sent + 5_000_000L))
        // No send time at all: the receipt time rather than zero.
        assertEquals(stored, SmsInbox.timeFor("T-CASH", dateSent = 0L, date = stored))
        // The other wallets keep the network's send time, as before (review S12).
        assertEquals(sent, SmsInbox.timeFor("MobileMoney", dateSent = sent, date = stored))
        assertEquals(sent, SmsInbox.timeFor("GCB Bank", dateSent = sent, date = stored))
    }
}
