package gh.mutalib.sika.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import gh.mutalib.sika.ledger.AutoLabel
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.sms.SmsIngest
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the Pixel against real SQLite — `./gradlew connectedDebugAndroidTest`.
 *
 * Deliberately not a JVM test with a fake. The claim being made here is that the *database
 * engine* refuses a duplicate, and a claim about SQLite verified without SQLite is not a
 * claim about anything.
 */
@RunWith(AndroidJUnit4::class)
class LedgerDaoTest {

    private lateinit var db: SikaDatabase
    private lateinit var transactions: TransactionDao
    private lateinit var rules: RuleDao
    private lateinit var categories: CategoryDao

    @Before
    fun open() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        // In-memory: real SQLite, thrown away after each test, so tests cannot leak into
        // one another or touch the real ledger on the phone.
        db = Room.inMemoryDatabaseBuilder(ctx, SikaDatabase::class.java).build()
        transactions = db.transactions()
        rules = db.rules()
        categories = db.categories()
    }

    @After
    fun close() = db.close()

    // ------------------------------------------- PLAN D1: who owes whom (2026-12-15)

    private fun payment(txId: String, amount: Long, dir: Direction = Direction.OUT) = TransactionEntity(
        txId = txId, occurredAt = 1_000L, direction = dir,
        shape = if (dir == Direction.OUT) Shape.PAYMENT_MADE else Shape.PAYMENT_RECEIVED,
        amount = amount, fee = 75L, tax = 0L, counterparty = "KWAME CHOP BAR", reference = null,
        balanceAfter = null, label = "Food", rawBody = "test",
    )

    private fun debt(uid: String, person: String, kind: DebtKind, amount: Long, txId: String? = null) =
        DebtEntity(uid = uid, person = person, kind = kind, amount = amount, occurredAt = 1_000L, txId = txId, createdAt = 1_000L)

    @Test
    fun aSharedBillIsSavedAndRepaymentsPastWhatIsOwedAreRefused() = runTest {
        val debts = db.debts()
        transactions.insert(payment("96001", 12_000L))
        transactions.insert(payment("96002", 5_000L, Direction.IN))
        assertTrue(
            debts.saveForPayment(
                "96001", DebtKind.LENT,
                listOf(debt("a", "Ama", DebtKind.LENT, 4_000L, "96001"), debt("k", "Kofi", DebtKind.LENT, 4_000L, "96001")),
            ),
        )
        assertEquals("more than the payment", false, debts.saveForPayment("96001", DebtKind.LENT, listOf(debt("x", "Esi", DebtKind.LENT, 12_001L, "96001"))))
        assertEquals("the refused save left the two lines alone", 2, debts.all().size)
        assertEquals("Ama owes only 4000", false, debts.saveForPayment("96002", DebtKind.REPAID_TO_ME, listOf(debt("r", "Ama", DebtKind.REPAID_TO_ME, 4_001L, "96002"))))
        assertTrue(debts.saveForPayment("96002", DebtKind.REPAID_TO_ME, listOf(debt("r", "ama", DebtKind.REPAID_TO_ME, 4_000L, "96002"))))
        // The loan can't go now: Ama's repayment would pay back nothing.
        assertEquals(false, debts.saveForPayment("96001", DebtKind.LENT, emptyList()))
        assertEquals(false, debts.delete(debts.byUid("a")!!.id))
        assertTrue(debts.delete(debts.byUid("r")!!.id))
        assertTrue(debts.delete(debts.byUid("a")!!.id))
        // MTN's row is untouched by all of it.
        assertEquals(12_000L, transactions.byTxId("96001")!!.amount)
        assertEquals("Food", transactions.byTxId("96001")!!.label)
    }

    @Test
    fun aLoanAndASplitNeverShareAPayment() = runTest {
        transactions.insert(payment("96003", 6_000L))
        val id = transactions.byTxId("96003")!!.id
        assertTrue(db.debts().saveForPayment("96003", DebtKind.LENT, listOf(debt("a", "Ama", DebtKind.LENT, 2_000L, "96003"))))
        assertEquals(
            false,
            db.items().saveSplit(id, "Food", null, listOf(ItemEntity(transactionId = id, position = 2, label = "Transport", amount = 1_000L))),
        )
        assertTrue(db.items().forTransaction(id).isEmpty())
    }

    @Test
    fun restoringTheSameDebtTwiceAddsItOnce() = runTest {
        val debts = db.debts()
        transactions.insert(payment("96004", 6_000L))
        val line = debt("a", "Ama", DebtKind.LENT, 2_000L, "96004")
        assertTrue(debts.restore(line))
        assertEquals(false, debts.restore(line))
        assertEquals(1, debts.all().size)
        assertEquals("no payment on this phone", false, debts.restore(debt("b", "Ama", DebtKind.LENT, 100L, "96999")))
        assertEquals("a typed line restores", true, debts.restore(debt("c", "Yaw", DebtKind.BORROWED, 1_500L)))
        assertEquals("past what is owed", false, debts.restore(debt("d", "Yaw", DebtKind.REPAID_BY_ME, 1_501L)))
        assertEquals(-1L, debts.addTyped(debt("e", "Yaw", DebtKind.REPAID_BY_ME, 1_501L)))
        assertTrue(debts.addTyped(debt("f", "Yaw", DebtKind.REPAID_BY_ME, 1_500L)) > 0)
    }

    // ------------------------------------------- PLAN G1: savings goals (2026-12-08)

    private fun goal(uid: String = "g1") = GoalEntity(uid = uid, name = "Laptop", target = 100_000L, createdAt = 1L)

    private fun goalMove(goalId: Long, uid: String, amount: Long, out: Boolean = false) = GoalMoveEntity(
        uid = uid, goalId = goalId, occurredAt = 2_000L,
        direction = if (out) Direction.OUT else Direction.IN, amount = amount, createdAt = 2_000L,
    )

    @Test
    fun takingOutMoreThanIsSavedIsRefusedByTheDatabase() = runTest {
        val goals = db.goals()
        val id = goals.insertGoal(goal())
        assertTrue(goals.addMove(goalMove(id, "m1", 30_000L)) > 0)
        assertEquals("one pesewa too many", -1L, goals.addMove(goalMove(id, "m2", 30_001L, out = true)))
        assertTrue("exactly what is saved", goals.addMove(goalMove(id, "m3", 30_000L, out = true)) > 0)
        assertEquals(0L, goals.savedIn(id))
        assertEquals("zero is refused", -1L, goals.addMove(goalMove(id, "m4", 0L)))
        // Every movement is kept, not just the total.
        assertEquals(2, goals.movesFor(id).size)
        assertEquals("a goal never lands in MTN's table", 0, transactions.count())
        assertTrue("nor in the cash book", db.cash().all().isEmpty())
    }

    @Test
    fun anArchivedGoalTakesNoMoneyUntilBroughtBack() = runTest {
        val goals = db.goals()
        val id = goals.insertGoal(goal())
        goals.setArchived(id, 5L)
        assertEquals(-1L, goals.addMove(goalMove(id, "m1", 1_000L)))
        goals.setArchived(id, null)
        assertTrue(goals.addMove(goalMove(id, "m1", 1_000L)) > 0)
    }

    @Test
    fun deletingAnAmountThatWouldLeaveAGoalBelowZeroIsRefused() = runTest {
        val goals = db.goals()
        val id = goals.insertGoal(goal())
        goals.addMove(goalMove(id, "in", 5_000L))
        goals.addMove(goalMove(id, "out", 3_000L, out = true))
        val putIn = goals.movesFor(id).single { it.uid == "in" }.id
        assertEquals(false, goals.deleteMove(putIn))
        val takenOut = goals.movesFor(id).single { it.uid == "out" }.id
        assertEquals(true, goals.deleteMove(takenOut))
        assertEquals(true, goals.deleteMove(putIn))
        assertEquals(0L, goals.savedIn(id))
    }

    @Test
    fun deletingAGoalTakesItsHistoryAndRestoringTwiceAddsOnce() = runTest {
        val goals = db.goals()
        val id = goals.insertGoal(goal())
        assertEquals("same uid again", -1L, goals.insertGoal(goal()))
        goals.addMove(goalMove(id, "m1", 1_000L))
        val ids = goals.insertMoves(listOf(goalMove(id, "m1", 1_000L), goalMove(id, "m2", 500L)))
        assertEquals(-1L, ids[0])
        assertTrue(ids[1] > 0)
        assertEquals(1_500L, goals.savedIn(id))
        assertEquals(1, goals.deleteGoal(id))
        assertTrue(goals.goals().isEmpty())
        assertTrue("its movements went with it", goals.moves().isEmpty())
    }

    // ------------------------------------------- PLAN C1: typed cash (2026-12-08)

    private fun cashEntry(uid: String, amount: Long = 500L) = CashEntryEntity(
        uid = uid, occurredAt = 2_000L, direction = Direction.OUT, amount = amount,
        label = "Food", note = "Kenkey", createdAt = 2_000L,
    )

    @Test
    fun aCashEntryCanBeChangedAndDeletedAndNeverTouchesTransactions() = runTest {
        val cash = db.cash()
        val id = cash.insert(cashEntry("u1"))
        assertTrue(id > 0)
        assertEquals(1, cash.update(id, 3_000L, Direction.IN, 900L, null, "Change"))
        val changed = cash.byId(id)!!
        assertEquals(900L, changed.amount)
        assertEquals(Direction.IN, changed.direction)
        assertEquals("u1", changed.uid)
        // An amount of zero is refused by the database itself, not just the form.
        assertEquals(0, cash.update(id, 3_000L, Direction.IN, 0L, null, null))
        assertEquals(900L, cash.byId(id)!!.amount)
        assertEquals(1, cash.delete(id))
        assertNull(cash.byId(id))
        assertEquals("cash never lands in MTN's table", 0, transactions.count())
    }

    @Test
    fun restoringTheSameCashTwiceAddsItOnce() = runTest {
        val cash = db.cash()
        assertTrue(cash.insert(cashEntry("u1")) > 0)
        assertEquals(-1L, cash.insert(cashEntry("u1", amount = 999L)))
        val ids = cash.insertAll(listOf(cashEntry("u1"), cashEntry("u2")))
        assertEquals("u1 was already there", -1L, ids[0])
        assertTrue("u2 is new", ids[1] > 0)
        assertEquals(2, cash.all().size)
        assertEquals(500L, cash.all().single { it.uid == "u1" }.amount)
    }

    @Test
    fun theStartingCashIsOneRowAndARestoreOnlyFillsABlank() = runTest {
        val cash = db.cash()
        assertTrue(cash.restoreStart(CashStartEntity(amount = 1_000L, setAt = 1L)) != -1L)
        assertEquals("a restore does not replace what is set", -1L,
            cash.restoreStart(CashStartEntity(amount = 7_000L, setAt = 2L)))
        assertEquals(1_000L, cash.start()!!.amount)
        cash.setStart(CashStartEntity(amount = 4_000L, setAt = 3L))
        assertEquals(4_000L, cash.start()!!.amount)
        assertEquals(1, cash.clearStart())
        assertNull(cash.start())
    }

    // ------------------------------------------- PLAN B1: budgets (2026-12-07)

    @Test
    fun theSameCrossingCanOnlyBeRecordedOnce() = runTest {
        val alerts = db.budgetAlerts()
        assertTrue(alerts.record(BudgetAlertEntity("2026-12", "Food", 80)) != -1L)
        assertEquals("a second record of the same crossing is refused", -1L,
            alerts.record(BudgetAlertEntity("2026-12", "Food", 80)))
        assertTrue(alerts.record(BudgetAlertEntity("2026-12", "Food", 100)) != -1L)
        assertTrue(alerts.record(BudgetAlertEntity("2027-01", "Food", 80)) != -1L)
        assertEquals(2, alerts.forMonth("2026-12").size)
        // Changing the limit forgets this month's record for that category only.
        assertEquals(2, alerts.forget("2026-12", "food"))
        assertEquals(0, alerts.forMonth("2026-12").size)
        assertEquals(1, alerts.forMonth("2027-01").size)
    }

    @Test
    fun aLimitIsSpendingOnlyAndRestoresOnlyIntoABlank() = runTest {
        val food = categories.insert(CategoryEntity(name = "Food", sortOrder = 0))
        val allowance = categories.insert(CategoryEntity(name = "Allowance", sortOrder = 0, forMoneyIn = true))
        categories.setLimit(food, 30_000L)
        assertEquals("money in never carries a limit", 0, categories.setLimit(allowance, 30_000L))
        // Fill-only: the phone's own limit wins over a backup's.
        assertEquals(0, categories.restoreLimit("food", 50_000L))
        assertEquals(30_000L, categories.all().first { it.name == "Food" }.monthlyLimit)
        // Zero or less is no limit.
        categories.setLimit(food, 0L)
        assertNull(categories.all().first { it.name == "Food" }.monthlyLimit)
        assertEquals(1, categories.restoreLimit("FOOD", 50_000L))
        assertEquals(50_000L, categories.all().first { it.name == "Food" }.monthlyLimit)
        assertNull(categories.all().first { it.name == "Allowance" }.monthlyLimit)
    }

    // ------------------------------------------- PLAN S1: splitting a payment (2026-12-07)

    private fun payment(amount: Long = 3_000L) = TransactionEntity(
        txId = "tx-split", occurredAt = 1_000L, direction = Direction.OUT, shape = Shape.PAYMENT_MADE,
        amount = amount, fee = 30L, tax = 15L, counterparty = "SHOPRITE", reference = null,
        balanceAfter = null, label = "Food", labelSource = LabelSource.AUTO_RULE, rawBody = "raw",
    )

    private fun extra(amount: Long, label: String = "Transport") =
        ItemEntity(transactionId = 0, position = 0, name = "Trotro", label = label, amount = amount)

    @Test
    fun aSplitIsSavedWholeAndMarkedAsHisOwn() = runTest {
        val id = transactions.insert(payment())
        assertTrue(db.items().saveSplit(id, "Food", "Rice", listOf(extra(1_000))))

        val row = transactions.byId(id)!!
        assertEquals("Food", row.label)
        assertEquals(LabelSource.MANUAL, row.labelSource)
        assertEquals("Rice", row.note)
        val saved = db.items().forTransaction(id)
        assertEquals(1, saved.size)
        assertEquals(1, saved[0].position)
        assertEquals(1_000L, saved[0].amount)
    }

    @Test
    fun aSplitThatDoesNotFitWritesNothingAtAll() = runTest {
        val id = transactions.insert(payment())
        db.items().saveSplit(id, "Food", "Rice", listOf(extra(1_000)))

        // More than the payment: refused, and the earlier split and label are untouched.
        assertEquals(false, db.items().saveSplit(id, "Data", null, listOf(extra(2_000), extra(1_500))))
        assertEquals("Food", transactions.byId(id)!!.label)
        assertEquals(listOf(1_000L), db.items().forTransaction(id).map { it.amount })
    }

    @Test
    fun savingNoExtrasTurnsASplitBackIntoAnOrdinaryPayment() = runTest {
        val id = transactions.insert(payment())
        db.items().saveSplit(id, "Food", "Rice", listOf(extra(1_000)))
        assertTrue(db.items().saveSplit(id, "Food", "Rice", emptyList()))
        assertTrue(db.items().forTransaction(id).isEmpty())
    }

    @Test
    fun moneyInCannotBeSplit() = runTest {
        val id = transactions.insert(payment().copy(direction = Direction.IN, shape = Shape.PAYMENT_RECEIVED))
        assertEquals(false, db.items().saveSplit(id, "Food", null, listOf(extra(1_000))))
        assertTrue(db.items().forTransaction(id).isEmpty())
    }

    @Test
    fun deletingAPaymentTakesItsItemsWithIt() = runTest {
        val id = transactions.insert(payment())
        db.items().saveSplit(id, "Food", null, listOf(extra(1_000)))
        assertEquals(1, db.items().deleteTransactionByTxId("tx-split"))
        assertTrue(db.items().all().isEmpty())
    }

    @Test
    fun aCategoryUsedOnlyByAnItemCannotBeDeleted() = runTest {
        categories.insert(CategoryEntity(name = "Transport", sortOrder = 1))
        val transport = categories.all().first { it.name == "Transport" }
        val id = transactions.insert(payment())
        db.items().saveSplit(id, "Food", null, listOf(extra(1_000)))
        assertEquals(false, categories.deleteIfUnused(transport.id, "Transport"))
    }

    @Test
    fun restoringItemsFillsOnlyAnUnsplitPaymentAndChecksTheFit() = runTest {
        val id = transactions.insert(payment())
        assertEquals(false, db.items().restoreItems(id, listOf(extra(3_000))))
        assertTrue(db.items().restoreItems(id, listOf(extra(1_000))))
        // Already split on the phone: the phone wins.
        assertEquals(false, db.items().restoreItems(id, listOf(extra(500))))
        assertEquals(listOf(1_000L), db.items().forTransaction(id).map { it.amount })
    }

    // ------------------------------------------- review S7, S9, C7 (2026-12-06)

    @Test
    fun aQueuedMessageTheParserNowReadsLeavesTheQueueAndExistsOnce() = runTest {
        // A placeholder exactly as the sweep stores an unreadable message, but holding text
        // today's parser CAN read: the state after a parser fix.
        val body = "Payment made for GHS 5.00 to bbb Current Balance: GHS 202.45 . " +
            "Available Balance: GHS 202.45. Reference: 1. Transaction ID: 90000000104. " +
            "Fee charged: GHS0.50 Tax charged: 0."
        transactions.insert(SmsIngest.unparsedRow(body, 1_000L, "unknown shape"))
        assertEquals(1, transactions.reviewQueue().size)

        val ids = gh.mutalib.sika.sms.Sweeper.reprocessQueue(db)

        assertEquals(1, ids.size)
        assertEquals(0, transactions.reviewQueue().size)
        assertEquals(1, transactions.count())
        // Running it again changes nothing: the queue is empty and the row is not duplicated.
        gh.mutalib.sika.sms.Sweeper.reprocessQueue(db)
        assertEquals(1, transactions.count())
    }

    @Test
    fun aDeletedStarterIsNotBroughtBackByTheTopUp() = runTest {
        SikaDatabase.ensureCategories(categories)
        val printing = categories.all().single { it.name == "Printing" }
        assertTrue(categories.deleteIfUnused(printing.id, "Printing"))

        SikaDatabase.ensureCategories(categories, deleted = setOf("printing"))

        assertTrue(categories.all().none { it.name == "Printing" })
        assertTrue(categories.all().any { it.name == "Groceries" })
    }

    @Test
    fun aCategoryARuleStillUsesIsNotDeleted() = runTest {
        categories.insert(CategoryEntity(name = "Snacks", sortOrder = 50))
        rules.put(RuleEntity(counterparty = "KIOSK", label = "Snacks", createdAt = 0L))
        val snacks = categories.all().single { it.name == "Snacks" }

        assertEquals(false, categories.deleteIfUnused(snacks.id, "Snacks"))
    }

    // ------------------------------------------------------------------ the dedupe claim

    @Test
    fun sameTxIdInsertedThreeTimesLeavesOneRow() = runTest {
        // PLAN task 4's stated verification. The inbox sweep re-reads every message on
        // every launch, so this has to hold however many times it runs.
        repeat(3) { transactions.insert(airtimeRow()) }

        assertEquals(1, transactions.count())
    }

    @Test
    fun insertReportsWhichWereGenuinelyNew() = runTest {
        // -1 means "already had it". The sweep uses this to say "209 found, 4 new" rather
        // than claiming it imported everything again.
        val first = transactions.insert(airtimeRow())
        val second = transactions.insert(airtimeRow())

        assertTrue("first insert should return a rowId, got $first", first > 0)
        assertEquals(-1L, second)
    }

    @Test
    fun reInsertingASeenTransactionDoesNotDestroyItsLabel() = runTest {
        // ⚠ **The test that matters most in this file.**
        //
        // OnConflictStrategy.REPLACE is the obvious choice and it would delete the row and
        // insert a fresh one — wiping the label, the cash-out answer and the reconciliation
        // result on every single launch, silently. IGNORE keeps what is already there.
        val id = transactions.insert(airtimeRow())
        transactions.setLabel(id, "Airtime", LabelSource.MANUAL)

        repeat(3) { transactions.insert(airtimeRow()) }

        val row = transactions.byTxId("90000000101")
        assertNotNull(row)
        assertEquals("Airtime", row!!.label)
        assertEquals(LabelSource.MANUAL, row.labelSource)
        assertEquals(1, transactions.count())
    }

    @Test
    fun differentTransactionsBothSurvive() = runTest {
        // The guard must be about the id, not about refusing similar-looking rows.
        transactions.insert(airtimeRow())
        transactions.insert(cashOutRow())

        assertEquals(2, transactions.count())
    }

    // -------------------------------------------------------------- values survive intact

    @Test
    fun everyFieldSurvivesTheRoundTrip() = runTest {
        transactions.insert(airtimeRow())
        val row = transactions.byTxId("90000000101")!!

        assertEquals(1000L, row.amount)          // pesewas, not 10.0
        assertEquals(0L, row.fee)
        assertEquals(6045L, row.balanceAfter)
        assertEquals("MTN AIRTIME", row.counterparty)
        assertEquals(Direction.OUT, row.direction)
        assertEquals(Shape.BILL_AIRTIME, row.shape)
        assertEquals(Reconciled.UNCHECKED, row.reconciled)
        // A dash in the SMS stays null all the way to storage. Not zero.
        assertNull(row.tax)
        assertNull(row.reference)
        // Sacred Rule 6: the original message is kept so a parser fix can reprocess it.
        assertTrue(row.rawBody.startsWith("Your payment of GHS 10.00"))
    }

    @Test
    fun enumsAreStoredByNameSoReorderingCannotCorruptThem() = runTest {
        // Stored as ordinals, adding a value to the middle of Direction would silently
        // turn every IN into OUT with no error anywhere. Names cannot do that.
        transactions.insert(receivedRow())
        val raw = db.openHelper.readableDatabase
            .query("SELECT direction, shape FROM transactions LIMIT 1")
        raw.moveToFirst()
        assertEquals("IN", raw.getString(0))
        assertEquals("PAYMENT_RECEIVED", raw.getString(1))
        raw.close()
    }

    // ------------------------------------------------------------------- rules and labels

    @Test
    fun aRuleLabelsMatchingRowsButNeverOverwritesAHumanDecision() = runTest {
        val autoId = transactions.insert(airtimeRow())
        val manualId = transactions.insert(airtimeRow(txId = "999000111"))
        transactions.setLabel(manualId, "Something else", LabelSource.MANUAL)

        rules.put(RuleEntity("MTN AIRTIME", "Airtime", createdAt = 0L))
        val touched = transactions.applyRule("MTN AIRTIME", "Airtime", Direction.OUT)

        assertEquals("only the unlabelled row should change", 1, touched)
        assertEquals("Airtime", transactions.byTxId("90000000101")!!.label)
        // The hand-set label is untouched — a guess never outranks a decision.
        assertEquals("Something else", transactions.byTxId("999000111")!!.label)
        assertEquals(LabelSource.MANUAL, transactions.byTxId("999000111")!!.labelSource)
        assertTrue(autoId > 0 && manualId > 0)
    }

    // ---------------------------------------------------------------------- review queue

    @Test
    fun anUnreadableMessageIsHeldForReviewAndNeverBecomesAWrongRow() = runTest {
        // Sacred Rule 7, end to end. This message carries a real amount and a real
        // transaction id, so it is plainly money — but no known shape matches it. The only
        // safe outcome is to hold it for a human, never to guess a figure from it.
        val mangled =
            "Reversal of GHS 30.00 has been processed. Transaction Id: 99900011122. " +
                "Current Balance: GHS 60.00."
        assertTrue(MomoParser.parse(mangled) is ParseResult.Unrecognised)

        transactions.insert(airtimeRow())
        transactions.insert(
            SmsIngest.unparsedRow(mangled, receivedAt = 1_756_200_000_000L, reason = "test"),
        )

        val queue = transactions.reviewQueue()
        assertEquals(1, queue.size)
        // Sacred Rule 6: the original message is kept, which is what makes the reason
        // derivable now rather than frozen at the moment it failed.
        assertEquals(mangled, queue[0].rawBody)
        assertEquals(0L, queue[0].amount)
        // The counterparty is empty, NOT the failure reason — a rule must never be keyed
        // on a sentence of English.
        assertEquals("", queue[0].counterparty)
    }

    @Test
    fun aQueuedMessageCannotCorruptTheReconciliationChain() = runTest {
        // The property that makes holding unreadable messages safe. A queued row carries
        // zeroes for every money field; if reconciliation counted it, those zeroes would
        // manufacture a gap out of nothing and the warning would stop meaning anything.
        transactions.insert(airtimeRow())
        transactions.insert(
            SmsIngest.unparsedRow("gibberish that is not money", 1_749_589_300_000L, "test"),
        )
        transactions.insert(cashOutRow())

        val rows = transactions.allChronological()
        assertEquals("allChronological must exclude queued rows", 2, rows.size)
        assertTrue(rows.none { !it.parsedOk })
    }

    // ------------------------------------------------------------------------ categories

    @Test
    fun theNineStartersSeedAndOtherIsProtected() = runTest {
        categories.insertAll(SikaDatabase.SEED_CATEGORIES)
        assertEquals(9, categories.count())

        val other = categories.all().first { it.name == "Other" }
        assertEquals("Other must be undeletable", 0, categories.delete(other.id))
        assertEquals(9, categories.count())

        val food = categories.all().first { it.name == "Food" }
        assertEquals(1, categories.delete(food.id))
        assertEquals(8, categories.count())
    }

    @Test
    fun aCategoryAPaymentUsesIsNotDeletedWhateverItsCapitals() = runTest {
        categories.insertAll(SikaDatabase.SEED_CATEGORIES)
        val id = transactions.insert(airtimeRow())
        transactions.setLabel(id, "food", LabelSource.MANUAL)

        val food = categories.all().first { it.name == "Food" }
        assertEquals(false, categories.deleteIfUnused(food.id, "Food"))
    }

    @Test
    fun aMoveLinkedFromOneSideOnlyIsUnlinked() = runTest {
        // A and B point at each other. C points at A, which is not its partner.
        transactions.insert(airtimeRow("A").copy(moveWith = "B"))
        transactions.insert(airtimeRow("B").copy(moveWith = "A"))
        transactions.insert(airtimeRow("C").copy(moveWith = "A"))

        assertEquals(1, transactions.dropBrokenMoves())
        assertEquals("B", transactions.byTxId("A")!!.moveWith)
        assertEquals("A", transactions.byTxId("B")!!.moveWith)
        assertEquals(null, transactions.byTxId("C")!!.moveWith)
    }

    // ----------------------------------------------------------------- auto-labelling

    /**
     * ⚠ **The bug Mutalib reported on 2026-09-06, proved against real SQLite.**
     *
     * Learned rules were applied once, to rows that already existed, at the moment the rule
     * was written — and never again. Nothing read the `rules` table when a message arrived,
     * so a shop taught to the app in August still arrived unlabelled in September. "Tell me
     * once" was really "tell me every time", and the only visible symptom was a ledger that
     * would not stay named.
     */
    @Test
    fun aLearnedRuleLandsOnATransactionThatArrivesAfterIt() = runTest {
        rules.put(RuleEntity("MTN AIRTIME", "Airtime", createdAt = 1L))

        val id = transactions.insert(airtimeRow())
        val named = AutoLabel.run(transactions, rules, listOf(id))

        assertEquals(1, named)
        val row = transactions.byId(id)!!
        assertEquals("Airtime", row.label)
        assertEquals(LabelSource.AUTO_RULE, row.labelSource)
    }

    /**
     * A hand-set label outranks everything. `setLabelIfUnset` is guarded on `label IS NULL`,
     * and this is the guard being real rather than intended — the failure it prevents is the
     * app quietly overwriting a decision, which nobody would notice until a total moved.
     */
    @Test
    fun autoLabellingNeverOverwritesAHandSetLabel() = runTest {
        rules.put(RuleEntity("MTN AIRTIME", "Airtime", createdAt = 1L))

        val id = transactions.insert(airtimeRow())
        transactions.setLabel(id, "Data", LabelSource.MANUAL)
        val named = AutoLabel.run(transactions, rules, listOf(id))

        assertEquals("nothing should have been written", 0, named)
        val row = transactions.byId(id)!!
        assertEquals("Data", row.label)
        assertEquals(LabelSource.MANUAL, row.labelSource)
    }

    /**
     * With no rule, the words in the message still get a guess — and this is the half that
     * never ran on the inbox sweep at all, so a first-run backfill of months of history
     * arrived with nothing named.
     */
    @Test
    fun aKeywordGuessFillsARowNoRuleClaims() = runTest {
        val id = transactions.insert(airtimeRow())
        val named = AutoLabel.run(transactions, rules, listOf(id))

        assertEquals(1, named)
        val row = transactions.byId(id)!!
        assertEquals("Airtime", row.label)
        assertEquals(LabelSource.AUTO_KEYWORD, row.labelSource)
    }

    /**
     * ⚠ Room returns -1 for a row the dedupe ignored, and the sweep hands its whole
     * `insertAll` result over untouched. Treating -1 as an id would query for row minus one
     * on every launch — harmless here, but only by luck.
     */
    @Test
    fun idsFromIgnoredInsertsAreSkipped() = runTest {
        assertEquals(0, AutoLabel.run(transactions, rules, listOf(-1L, -1L)))
    }

    /**
     * ⚠ **The rows the fix would otherwise have abandoned.**
     *
     * Naming new arrivals does nothing for a transaction that landed during the months when
     * nothing consulted the rules at all. Three rows of Mutalib's real ledger were in that
     * state on 2026-09-06 — payments to a shop he had already taught — and no event in the
     * app would ever have come back for them.
     */
    @Test
    fun theCatchUpNamesRowsThatArrivedBeforeItRan() = runTest {
        val id = transactions.insert(airtimeRow())
        rules.put(RuleEntity("MTN AIRTIME", "Airtime", createdAt = 1L))

        assertEquals(1, AutoLabel.catchUp(transactions))

        val row = transactions.byId(id)!!
        assertEquals("Airtime", row.label)
        assertEquals(LabelSource.AUTO_RULE, row.labelSource)
    }

    /**
     * ⚠ **It fills blanks and nothing else — a stricter guard than `applyRule`'s.**
     *
     * `applyRule` may rewrite an older `AUTO_RULE` label, because it runs at the moment
     * Mutalib asks for a rule and that is him changing his mind. This one runs unattended on
     * every single launch, where quietly rewriting an existing label would be the app
     * changing his mind for him.
     */
    @Test
    fun theCatchUpNeverTouchesARowThatAlreadyHasALabel() = runTest {
        val manual = transactions.insert(airtimeRow())
        transactions.setLabel(manual, "Data", LabelSource.MANUAL)
        val guessed = transactions.insert(airtimeRow(txId = "999000222"))
        transactions.setLabel(guessed, "Other", LabelSource.AUTO_KEYWORD)

        rules.put(RuleEntity("MTN AIRTIME", "Airtime", createdAt = 1L))

        assertEquals("nothing was blank, so nothing should change", 0, AutoLabel.catchUp(transactions))
        assertEquals("Data", transactions.byId(manual)!!.label)
        assertEquals("Other", transactions.byId(guessed)!!.label)
    }

    /**
     * ⚠ A rule keyed on the empty string must not claim the review queue, every row of which
     * has a blank counterparty — that is what an unreadable message looks like.
     */
    @Test
    fun theCatchUpLeavesTheReviewQueueAlone() = runTest {
        transactions.insert(
            SmsIngest.unparsedRow("total gibberish", receivedAt = 1_756_300_000_000L, reason = "t"),
        )
        rules.put(RuleEntity("", "Food", createdAt = 1L))

        assertEquals(0, AutoLabel.catchUp(transactions))
        assertNull(transactions.reviewQueue().first().label)
    }

    // ------------------------------------------------------------- rows from real messages

    private fun airtimeRow(txId: String? = null): TransactionEntity {
        val body =
            "Your payment of GHS 10.00 to MTN AIRTIME has been completed at 2026-06-01 10:00:02. " +
                "Your new balance: GHS 60.45. Fee was GHS 0.00 Tax was GHS -. Reference: -. " +
                "Financial Transaction Id: 90000000101. External Transaction Id: 90000000101."
        val row = parse(body).toEntity(occurredAt = 1_749_589_202_000L, rawBody = body)
        return if (txId == null) row else row.copy(txId = txId)
    }

    private fun cashOutRow(): TransactionEntity {
        val body =
            "Cash Out made for GHS20.00 to 000. Current Balance: GHS19.75 " +
                "Financial Transaction Id: 90000000102. Fee charged: GHS0.50."
        return parse(body).toEntity(occurredAt = 1_756_000_000_000L, rawBody = body)
    }

    private fun receivedRow(): TransactionEntity {
        val body =
            "Payment received for GHS 100.00 from Aaa  Current Balance: GHS 281.35 . " +
                "Available Balance: GHS 281.35. Reference: 1. Transaction ID: 90000000103. " +
                "TRANSACTION FEE: 0.00"
        return parse(body).toEntity(occurredAt = 1_756_100_000_000L, rawBody = body)
    }

    private fun parse(body: String) =
        (MomoParser.parse(body) as ParseResult.Parsed).transaction
}
