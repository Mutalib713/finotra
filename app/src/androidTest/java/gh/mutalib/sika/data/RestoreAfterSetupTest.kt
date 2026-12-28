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

/**
 * Moving to a new phone, in the order people do it: setup first, the backup after. By then the phone already
 * holds the same payments, with guessed categories, and what he did by hand must still come back.
 */
@RunWith(AndroidJUnit4::class)
class RestoreAfterSetupTest {

    private lateinit var db: SikaDatabase

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, SikaDatabase::class.java).build()
    }

    @After
    fun close() = db.close()

    private fun row(txId: String, label: String?, source: LabelSource) = TransactionEntity(
        txId = txId, occurredAt = 1_000L, direction = Direction.OUT, shape = Shape.PAYMENT_MADE, amount = 500, fee = 0,
        tax = null, counterparty = "SAMPLE TAXI", reference = null, balanceAfter = 9_000, label = label, labelSource = source,
        rawBody = "test",
    )

    private fun sender(name: String?) = SenderEntity(
        key = "mobilemoney", address = "MobileMoney", status = "READY", possible = 1, total = 1, ticked = true,
        displayName = name, firstSeenAt = 1, lastScanAt = 1,
    )

    private fun file(rows: List<TransactionEntity>, name: String? = null) =
        Backup.read(Backup.write(rows, emptyList(), emptyList(), senders = listOf(sender(name))))

    private suspend fun labels() = db.transactions().allChronological().associate { it.txId to (it.label to it.labelSource) }

    @Test
    fun hisOwnLabelReplacesAGuessButNothingHeChoseHere() = runTest {
        db.transactions().insertAll(
            listOf(
                row("guessed", "Transport", LabelSource.AUTO_KEYWORD), row("ruled", "Transport", LabelSource.AUTO_RULE),
                row("chosen", "Data", LabelSource.MANUAL), row("both", "Transport", LabelSource.AUTO_KEYWORD),
            ),
        )
        val old = file(
            listOf("guessed", "ruled", "chosen").map { row(it, "Food", LabelSource.MANUAL) } +
                row("both", "Bills", LabelSource.AUTO_KEYWORD),
        )
        assertEquals(1, BackupRestore.apply(db, old).labels)
        val after = mapOf(
            "guessed" to ("Food" to LabelSource.MANUAL), "ruled" to ("Transport" to LabelSource.AUTO_RULE),
            "chosen" to ("Data" to LabelSource.MANUAL), "both" to ("Transport" to LabelSource.AUTO_KEYWORD),
        )
        assertEquals(after, labels())
        assertEquals("a second restore has nothing left to do", true, BackupRestore.apply(db, old).changedNothing)
    }

    @Test
    fun hisNameForASenderComesBackUnlessHeNamedItHere() = runTest {
        db.senders().upsertAll(listOf(sender(null)))
        BackupRestore.apply(db, file(emptyList(), "Sample name"))
        assertEquals("Sample name", db.senders().byKey("mobilemoney")?.displayName)
        BackupRestore.apply(db, file(emptyList(), "Older name"))
        assertEquals("Sample name", db.senders().byKey("mobilemoney")?.displayName)
    }
}
