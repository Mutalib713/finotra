package gh.mutalib.sika.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** PLAN A2: where a text came in, which account it is on, and what he chose, against real SQLite. */
@RunWith(AndroidJUnit4::class)
class LineDaoTest {

    private lateinit var db: SikaDatabase

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, SikaDatabase::class.java).build()
    }

    @After
    fun close() = db.close()

    private fun row(txId: String, simId: Int? = null) = TransactionEntity(
        txId = txId, occurredAt = 1_000L, direction = Direction.OUT, shape = Shape.PAYMENT_MADE, amount = 500, fee = 0,
        tax = null, counterparty = "SAMPLE SHOP", reference = null, balanceAfter = 9_000, label = "Food", rawBody = "test", simId = simId,
    )

    @Test
    fun aSimIsFilledInOnceAndNeverReplaced() = runTest {
        db.transactions().insertAll(listOf(row("t1"), row("t2", simId = 1)))
        assertEquals(listOf("t1"), db.lines().keysWithoutSim())
        db.lines().fillSim("t1", 2)
        db.lines().fillSim("t2", 2)
        assertEquals(listOf(2, 1), db.transactions().allChronological().sortedBy { it.txId }.map { it.simId })
    }

    @Test
    fun puttingAPaymentOnAnotherAccountChangesNothingElseAboutIt() = runTest {
        db.transactions().insertAll(listOf(row("t1", simId = 1)))
        val before = db.transactions().allChronological().single()
        db.lines().setLine(before.id, 1, LineBy.HIM)
        assertEquals(before.copy(line = 1, lineBy = LineBy.HIM), db.transactions().allChronological().single())
        db.lines().setLine(before.id, 0, null)
        assertEquals(before, db.transactions().allChronological().single())
    }

    @Test
    fun whatHeChoseAboutAnAccountIsReadBackAsItWasSaved() = runTest {
        val both = listOf(
            LineEntity("MTN", 0, name = "Sample line", sims = setOf(1, 7)),
            LineEntity("MTN", 1, ticked = false, state = LineState.NEW, sims = emptySet()),
        )
        db.lines().upsertAll(both)
        assertEquals(both, db.lines().all())
        db.lines().upsertAll(listOf(both[1].copy(state = LineState.JOINED)))
        db.lines().delete("MTN", 0)
        assertEquals(listOf(both[1].copy(state = LineState.JOINED)), db.lines().all())
    }

    /** PLAN A2-6: the file half is in BackupLinesTest; this is the same file landing in a real database, twice. */
    @Test
    fun aBackupBringsBackBothAccountsOnceAndKeepsThePhonesOwnAnswers() = runTest {
        val rows = listOf(row("t1").copy(line = 0, lineBy = LineBy.SIM), row("t2").copy(line = 1, lineBy = LineBy.SIM))
        val lines = listOf(LineEntity("MTN", 0, name = "Sample line"), LineEntity("MTN", 1, name = "Shop line", ticked = false))
        val file = Backup.read(Backup.write(rows, emptyList(), emptyList(), lines = lines))
        db.transactions().insertAll(listOf(row("t2", simId = 4)))

        assertEquals(2, BackupRestore.apply(db, file).accounts)
        assertEquals(listOf(lines[0], lines[1].copy(sims = setOf(4))), db.lines().all())
        assertEquals(2, db.transactions().allChronological().size)

        db.lines().upsertAll(listOf(lines[1].copy(name = "Renamed here", sims = setOf(4))))
        assertEquals(true, BackupRestore.apply(db, file).changedNothing)
        assertEquals("Renamed here", db.lines().all().last().name)
    }
}
