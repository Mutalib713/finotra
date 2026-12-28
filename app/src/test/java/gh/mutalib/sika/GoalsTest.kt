package gh.mutalib.sika

import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.data.GoalEntity
import gh.mutalib.sika.data.GoalMoveEntity
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.ledger.Pace
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.ui.goals.GoalsState
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN G1 — savings goals, typed by hand.
 *
 * Every expected figure is worked out by hand in a comment, as in CashTest: a test that works its
 * expectation out the way the code does would agree with a bug.
 */
class GoalsTest {

    /** Tuesday 8 December 2026, the day G1 was built. */
    private val today = LocalDate.of(2026, 12, 8)

    private fun goal(
        id: Long = 1,
        target: Long = 100_000, // GHS 1000.00
        day: LocalDate? = null,
        reached: Long? = null,
        archived: Long? = null,
        name: String = "Laptop",
    ) = GoalEntity(
        id = id, uid = "g$id", name = name, target = target, targetDay = day?.toEpochDay(),
        createdAt = 1_000L * id, reachedAt = reached, archivedAt = archived,
    )

    private fun move(id: Long, amount: Long, out: Boolean = false, goalId: Long = 1, at: Long = 10_000L + id, note: String? = null) =
        GoalMoveEntity(
            id = id, uid = "m$id", goalId = goalId, occurredAt = at,
            direction = if (out) Direction.OUT else Direction.IN, amount = amount, note = note, createdAt = at,
        )

    /** +300.00, +150.50, −50.00 → GHS 400.50 saved. */
    private val moves = listOf(move(1, 30_000), move(2, 15_050), move(3, 5_000, out = true))

    private fun progress(g: GoalEntity = goal(), m: List<GoalMoveEntity> = moves) = Goals.progress(g, m, today)

    // ------------------------------------------------------------------ progress

    @Test
    fun `saved is everything put in minus everything taken out`() {
        // 30000 + 15050 − 5000 = 40050
        assertEquals(40_050L, Goals.saved(moves))
        assertEquals(0L, Goals.saved(emptyList()))
    }

    @Test
    fun `progress shows saved, what is left and the percent rounded down`() {
        val p = progress()
        assertEquals(40_050L, p.saved)
        // 100000 − 40050 = 59950
        assertEquals(59_950L, p.left)
        assertEquals(0L, p.over)
        // 40050 × 100 ÷ 100000 = 40.05 → 40
        assertEquals(40, p.percent)
        assertEquals(0.4005f, p.fraction, 0.0001f)
        assertFalse(p.full)
    }

    @Test
    fun `99_99 percent is never shown as 100`() {
        val p = progress(m = listOf(move(1, 99_999)))
        assertEquals(99, p.percent)
        assertEquals(1L, p.left)
        assertFalse(p.full)
    }

    @Test
    fun `saving past the target shows how far over, and the bar stops full`() {
        val p = progress(m = listOf(move(1, 120_000)))
        assertEquals(0L, p.left)
        assertEquals(20_000L, p.over)
        assertEquals(120, p.percent)
        assertEquals(1f, p.fraction, 0f)
        assertTrue(p.full)
    }

    @Test
    fun `another goal's money never counts in this one`() {
        val p = progress(m = moves + move(9, 70_000, goalId = 2))
        assertEquals(40_050L, p.saved)
        assertEquals(3, p.moves.size)
    }

    @Test
    fun `the history keeps every movement, newest first`() {
        val p = progress()
        assertEquals(listOf(3L, 2L, 1L), p.moves.map { it.id })
    }

    // ------------------------------------------------------------------ pace

    @Test
    fun `no date, no pace`() {
        assertEquals(Pace.NoDate, progress().pace)
        assertNull(Goals.paceLine(Pace.NoDate, today))
    }

    @Test
    fun `a date ahead gives a week and a month figure, rounded up`() {
        // 8 Dec 2026 → 2 Mar 2027: 23 (rest of Dec) + 31 + 28 + 2 = 84 days.
        val p = progress(goal(day = LocalDate.of(2027, 3, 2)))
        val pace = p.pace as Pace.Ahead
        assertEquals(84L, pace.days)
        // 59950 × 7 ÷ 84 = 4995.83 → 4996 (GHS 49.96)
        assertEquals(4_996L, pace.perWeek)
        // 59950 × 30 ÷ 84 = 21410.71 → 21411 (GHS 214.11)
        assertEquals(21_411L, pace.perMonth)
        // Rounded UP so following it gets there: 12 weeks × 4996 = 59952 ≥ 59950.
        assertTrue(12 * pace.perWeek >= p.left)
        assertEquals(
            "84 days left (to 2 Mar 2027). To get there, put in GHS 49.96 a week, or about GHS 214.11 a month.",
            Goals.paceLine(pace, today),
        )
    }

    @Test
    fun `thirty days or fewer gives a week figure only`() {
        // 8 Dec + 30 days = 7 Jan.
        val thirty = progress(goal(day = LocalDate.of(2027, 1, 7))).pace as Pace.Ahead
        assertEquals(30L, thirty.days)
        assertNull(thirty.perMonth)
        // 59950 × 7 ÷ 30 = 13988.33 → 13989
        assertEquals(13_989L, thirty.perWeek)
        assertFalse(Goals.paceLine(thirty, today)!!.contains("a month"))
        val thirtyOne = progress(goal(day = LocalDate.of(2027, 1, 8))).pace as Pace.Ahead
        // 59950 × 30 ÷ 31 = 58016.13 → 58017
        assertEquals(58_017L, thirtyOne.perMonth)
    }

    @Test
    fun `a week or less away says the whole amount, not a per-week figure`() {
        val seven = progress(goal(day = LocalDate.of(2026, 12, 15))).pace
        assertEquals(Pace.Soon(LocalDate.of(2026, 12, 15), 7, 59_950), seven)
        assertEquals(
            "7 days left (to 15 Dec), with GHS 599.50 still to go.",
            Goals.paceLine(seven, today),
        )
        val one = progress(goal(day = LocalDate.of(2026, 12, 9))).pace
        assertEquals("1 day left (to 9 Dec), with GHS 599.50 still to go.", Goals.paceLine(one, today))
        assertTrue(progress(goal(day = LocalDate.of(2026, 12, 16))).pace is Pace.Ahead)
    }

    @Test
    fun `a date of today says so, with what is still to go`() {
        val pace = progress(goal(day = today)).pace
        assertEquals(Pace.Today(today, 59_950), pace)
        assertEquals("Today is the date you set, with GHS 599.50 still to go.", Goals.paceLine(pace, today))
    }

    @Test
    fun `a date that has passed is said honestly, with no per-week figure`() {
        val pace = progress(goal(day = LocalDate.of(2026, 12, 3))).pace
        assertEquals(Pace.Passed(LocalDate.of(2026, 12, 3), 59_950), pace)
        assertEquals(
            "The date you set, 3 Dec, has passed, with GHS 599.50 still to go. Change the date or keep going.",
            Goals.paceLine(pace, today),
        )
    }

    @Test
    fun `a goal saved in full has nothing left to pace, whatever the date`() {
        assertEquals(Pace.Saved, progress(goal(day = LocalDate.of(2026, 12, 3)), listOf(move(1, 100_000))).pace)
        assertEquals(Pace.Saved, progress(goal(day = LocalDate.of(2027, 6, 1)), listOf(move(1, 100_000))).pace)
        assertEquals("The whole target is saved.", Goals.paceLine(Pace.Saved, today))
    }

    @Test
    fun `a date in another year names the year`() {
        assertEquals("2 Mar 2027", Goals.dateText(LocalDate.of(2027, 3, 2), today))
        assertEquals("20 Dec", Goals.dateText(LocalDate.of(2026, 12, 20), today))
    }

    // ------------------------------------------------------------------ taking out

    @Test
    fun `taking out more than is saved is refused`() {
        val now = 50_000L
        assertEquals("Only GHS 400.50 is in this goal", Goals.moveProblem("400.51", true, 40_050, 1, now))
        assertNull("exactly what is saved can come out", Goals.moveProblem("400.50", true, 40_050, 1, now))
        assertEquals("There's nothing in this goal to take out", Goals.moveProblem("1", true, 0, 1, now))
        assertFalse(Goals.canTakeOut(40_051, 40_050))
        assertTrue(Goals.canTakeOut(40_050, 40_050))
        assertFalse(Goals.canTakeOut(0, 40_050))
    }

    @Test
    fun `putting in has no ceiling, and the form refuses what it cannot read`() {
        val now = 50_000L
        assertNull(Goals.moveProblem("5000", false, 0, 1, now))
        assertEquals("Type an amount", Goals.moveProblem("", false, 0, 1, now))
        assertEquals("That isn't an amount Finotra can read", Goals.moveProblem("12.505", false, 0, 1, now))
        assertEquals("That isn't an amount Finotra can read", Goals.moveProblem("0", false, 0, 1, now))
        assertEquals("That day hasn't come yet", Goals.moveProblem("10", false, 0, now + 1, now))
    }

    @Test
    fun `a goal needs a name and a target, and nothing else`() {
        assertEquals("Give it a name", Goals.goalProblem("  ", "100"))
        assertEquals("Type a target", Goals.goalProblem("Laptop", ""))
        assertEquals("That isn't an amount Finotra can read", Goals.goalProblem("Laptop", "1.2.3"))
        assertNull(Goals.goalProblem("Laptop", "4,500.00"))
    }

    // ------------------------------------------------------------------ reached and archived

    @Test
    fun `reached is his mark, never set by the money reaching the target`() {
        val full = progress(m = listOf(move(1, 100_000)))
        assertTrue(full.full)
        assertFalse("Finotra never marks it reached on its own", full.reached)
        val marked = progress(goal(reached = 5L), listOf(move(1, 80_000)))
        assertTrue("he can mark it reached short of the target", marked.reached)
        assertFalse(marked.full)
    }

    @Test
    fun `archived goals leave the list in progress and stay in their own`() {
        val book = Goals.book(
            listOf(goal(1), goal(2, archived = 9L, name = "Phone"), goal(3, reached = 7L, name = "Fees")),
            moves + move(10, 2_000, goalId = 2),
            today,
        )
        val state = GoalsState(book)
        assertEquals(listOf("Laptop", "Fees"), state.active.map { it.goal.name })
        assertEquals(listOf("Phone"), state.archived.map { it.goal.name })
        // Archiving keeps the money and the history.
        assertEquals(2_000L, state.archived.single().saved)
    }

    // ------------------------------------------------------------------ never spending

    /**
     * ⚠ A goal is not spending and does not move money. Nothing that builds a total, a category,
     * a limit, an insight, the balance check, the report or the exports may read a goal; this
     * fails if one ever starts to. (Same guard CashTest keeps for MoMo-only code.)
     */
    @Test
    fun `nothing that adds up money ever reads a goal`() {
        val spending = listOf(
            "ledger/PeriodSummary.kt", "ledger/Summarise.kt", "ledger/PeriodParts.kt", "ledger/Payees.kt",
            "ledger/PastReports.kt", "ledger/Budget.kt", "ledger/Insights.kt", "ledger/Cash.kt",
            "ledger/Reconciler.kt", "ledger/ReconcilePass.kt", "ledger/ReportCsv.kt",
            "ledger/ReportPdfContent.kt", "ledger/Split.kt", "ledger/TransactionSearch.kt",
            "notify/BudgetAlert.kt", "notify/MonthlyReport.kt", "notify/DailyNudge.kt",
            "ui/home/HomeViewModel.kt", "ui/home/HomeFold.kt", "ui/home/HomeState.kt", "ui/report/ReportViewModel.kt",
            "ui/cash/CashViewModel.kt",
            "sms/Sweeper.kt", "sms/SmsIngest.kt",
        )
        spending.forEach { path ->
            val file = File("src/main/java/gh/mutalib/sika/$path")
            assertTrue("missing ${file.absolutePath}: the guard would pass without looking", file.exists())
            val text = file.readText()
            listOf("Goal", "goal").forEach { word -> assertFalse("$path mentions $word", text.contains(word)) }
        }
    }

    /** And the other way: goal code writes only goal tables. */
    @Test
    fun `goal code touches no money table`() {
        val daos = File("src/main/java/gh/mutalib/sika/data/GoalDao.kt").readText()
        val goalDao = daos.substringAfter("interface GoalDao").substringBefore("\n}")
        assertTrue(goalDao.contains("goal_moves"))
        listOf("transactions", "cash_", "items", "categories", "budget_alerts").forEach { table ->
            assertFalse("GoalDao mentions $table", goalDao.contains(table))
        }
        val vm = File("src/main/java/gh/mutalib/sika/ui/goals/GoalsViewModel.kt").readText()
        listOf(".transactions()", ".cash()", ".items()", ".categories()", "BudgetAlert").forEach { call ->
            assertFalse("GoalsViewModel calls $call", vm.contains(call))
        }
    }

    // ------------------------------------------------------------------ backup

    private val goals = listOf(
        goal(1, day = LocalDate.of(2027, 3, 2)),
        goal(2, archived = 99L, reached = 98L, name = "Phone, \"new\""),
    )
    private val allMoves = moves + move(4, 2_500, goalId = 2, note = "=SUM(A1)")

    @Test
    fun `goals and their history survive a backup round trip`() {
        val back = Backup.read(Backup.write(emptyList(), emptyList(), emptyList(), goals = goals, goalMoves = allMoves))
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertEquals(goals.map { it.copy(id = 0) }, back.goals)
        // Movements come back tied to their goal's uid, not to a row id.
        assertEquals(4, back.goalMoves.size)
        val phone = back.goalMoves.single { it.uid == "m4" }
        assertEquals("g2", phone.goalUid)
        assertEquals(2_500L, phone.amount)
        assertEquals(Direction.IN, phone.direction)
        assertEquals("=SUM(A1)", phone.note)
        assertEquals(Direction.OUT, back.goalMoves.single { it.uid == "m3" }.direction)
        // Saved, worked out from the file alone, matches: 30000 + 15050 − 5000.
        assertEquals(40_050L, back.goalMoves.filter { it.goalUid == "g1" }.sumOf { if (it.direction == Direction.IN) it.amount else -it.amount })
    }

    @Test
    fun `a format 8 backup, from before goals, still restores`() {
        val v9 = Backup.write(emptyList(), emptyList(), emptyList(), goals = goals, goalMoves = allMoves)
        val v8 = v9.replaceFirst("SIKA BACKUP,${Backup.VERSION}", "SIKA BACKUP,8").substringBefore("[goals]")
        val back = Backup.read(v8)
        assertNull(back.fatal)
        assertEquals(emptyList<String>(), back.problems)
        assertTrue(back.goals.isEmpty())
        assertTrue(back.goalMoves.isEmpty())
    }

    @Test
    fun `an amount for a goal that isn't in the file is reported, never attached elsewhere`() {
        // ⚠ The orphan goes INSIDE [goal-moves]. Since format 10 (PLAN D1) [goal-moves] is no
        // longer the last section, so a row tacked onto the end would land under [debts] and be
        // reported as a bad debt: the test would still pass, for the wrong reason.
        val text = Backup.write(emptyList(), emptyList(), emptyList(), goals = goals.take(1), goalMoves = moves)
            .replaceFirst("[debts]\n", "m9,g404,5,IN,700,,5\n[debts]\n")
        assertTrue("the row must go in before [debts]", text.contains("m9,g404,5,IN,700,,5\n[debts]"))
        val back = Backup.read(text)
        assertEquals(3, back.goalMoves.size)
        assertEquals(1, back.problems.size)
    }

    @Test
    fun `an unreadable goal or amount is reported, not guessed`() {
        val text = Backup.write(emptyList(), emptyList(), emptyList(), goals = goals.take(1), goalMoves = moves)
            .replace("g1,Laptop,100000", "g1,Laptop,lots")
            .replace("m2,g1,10002,IN,15050", "m2,g1,10002,IN,-5")
        val back = Backup.read(text)
        assertTrue(back.goals.isEmpty())
        // The goal is gone, so its three movements have nowhere to go: one line for the bad
        // goal, one for the bad amount, one for the two left with no goal.
        assertTrue(back.goalMoves.isEmpty())
        assertEquals(3, back.problems.size)
    }

    /** The mechanical guard BackupTest keeps on transactions, for both goal tables. */
    @Test
    fun `every goal field is in the backup`() {
        val lines = Backup.write(emptyList(), emptyList(), emptyList(), goals = goals, goalMoves = allMoves).lines()
        fun header(section: String) = lines[lines.indexOf(section) + 1].split(",").toSet()
        fun fields(c: Class<*>, skip: Set<String>) =
            c.declaredFields.map { it.name }.filterNot { it.contains("$") || it in skip }.toSet()
        val missingGoal = fields(GoalEntity::class.java, setOf("id")) - header("[goals]")
        // goalId is this phone's own number; the file carries goalUid instead.
        val missingMove = fields(GoalMoveEntity::class.java, setOf("id", "goalId")) - header("[goal-moves]")
        assertTrue("GoalEntity field(s) not in the backup: $missingGoal", missingGoal.isEmpty())
        assertTrue("GoalMoveEntity field(s) not in the backup: $missingMove", missingMove.isEmpty())
        assertTrue(header("[goal-moves]").contains("goalUid"))
    }

    @Test
    fun `goals sit after the cash sections, at the end of the file`() {
        val text = Backup.write(emptyList(), emptyList(), emptyList(), goals = goals, goalMoves = allMoves)
        assertTrue(text.indexOf("[cash-start]") < text.indexOf("[goals]"))
        assertTrue(text.indexOf("[goals]") < text.indexOf("[goal-moves]"))
    }

    @Test
    fun `progress works the same on a goal read back from a file`() {
        val back = Backup.read(Backup.write(emptyList(), emptyList(), emptyList(), goals = goals, goalMoves = allMoves))
        val g = back.goals.first().copy(id = 1)
        val m = back.goalMoves.filter { it.goalUid == "g1" }.mapIndexed { i, b ->
            GoalMoveEntity(i + 1L, b.uid, 1, b.occurredAt, b.direction, b.amount, b.note, b.createdAt)
        }
        val p: GoalProgress = Goals.progress(g, m, today)
        assertEquals(40_050L, p.saved)
        assertEquals(4_996L, (p.pace as Pace.Ahead).perWeek)
    }
}
