/*
 * Several accounts from one sender (PLAN A2, schema 16): what Finotra knows and he chose about each.
 */
package gh.mutalib.sika.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import gh.mutalib.sika.parser.Wallet
import kotlinx.coroutines.flow.Flow

/** How Finotra knows which of a sender's accounts a payment is on. Null while the sender has only one. */
enum class LineBy {
    /** The SIM the text came in on. */
    SIM,

    /** Its balance carries on from that account's last one, and from no other's. */
    BALANCE,

    /** Neither said. Counted all the same, shown as guessed, and he can change it (Sacred Rule 7). */
    GUESS,

    /** He said so. Never changed by the sorter. */
    HIM,
}

enum class LineState {
    /** Split, and Home has not been answered yet. */
    NEW,

    /** It may be a second account. Nothing is split until he answers. */
    MAYBE,

    /** Settled: he named it, or it was on the list at setup. */
    KEPT,

    /** He said it is one account with line 0. Never split again on the same evidence. */
    JOINED,
}

/**
 * One of several accounts that text from the same sender. A sender with one account has no rows here.
 *
 * [chain] is the sender's balance chain without a line (`MTN`, `OTHER:payapp:`), [line] counts from 0, and
 * line 0 is the one every row was on before the split, so nothing already stored had to change.
 */
@Entity(tableName = "lines", primaryKeys = ["chain", "line"])
data class LineEntity(
    val chain: String,
    val line: Int,
    /** His name for it ("Shop line"), or null for "MTN MoMo 2". */
    val name: String? = null,
    /** Its texts are read. Only a line with a SIM of its own can be switched off before a text is opened. */
    val ticked: Boolean = true,
    val state: LineState = LineState.KEPT,
    /**
     * The SIMs its texts come in on, as Android numbers them on THIS phone. ⚠ Another phone gives the
     * same SIM another number, so this never goes into a backup.
     */
    val sims: Set<Int> = emptySet(),
) {
    /** The sender these accounts text from, as `FindAccounts.keyOf` writes it. */
    val senderKey: String get() = senderKeyOf(chain)

    /** Both text on the same SIM, or on none that is known: only an opened text tells them apart. */
    fun sharesSimWith(other: LineEntity): Boolean =
        sims.any { it in other.sims } || (sims.isEmpty() && other.sims.isEmpty())

    companion object {
        fun senderKeyOf(chain: String): String =
            if (chain.startsWith("OTHER:")) chain.removePrefix("OTHER:").substringBeforeLast(':')
            else Wallet.valueOf(chain.substringBefore(':')).sender.orEmpty().lowercase()
    }
}

/**
 * The balance this text shows for the account it is on, or null when that account is only a guess: a figure that
 * may belong to his other account must not become this one's balance (Sacred Rule 7).
 */
val TransactionEntity.accountBalance: Long? get() = balanceAfter.takeUnless { lineBy == LineBy.GUESS }

/** A stored row as the second-half check needs it (`sms/SecondHalf`). */
data class StoredText(
    val txId: String,
    val direction: gh.mutalib.sika.parser.Direction,
    val directionFlipped: Boolean,
    val balanceAfter: Long?,
    val rawBody: String,
)

@Dao
interface LineDao {

    @Query("SELECT * FROM lines ORDER BY chain, line")
    suspend fun all(): List<LineEntity>

    @Query("SELECT * FROM lines ORDER BY chain, line")
    fun observe(): Flow<List<LineEntity>>

    @Upsert
    suspend fun upsertAll(lines: List<LineEntity>)

    @Query("DELETE FROM lines WHERE chain = :chain AND line = :line")
    suspend fun delete(chain: String, line: Int)

    /** Rows no SIM is recorded for: every row from before schema 16, and texts that came without one. */
    @Query("SELECT txId FROM transactions WHERE simId IS NULL")
    suspend fun keysWithoutSim(): List<String>

    /** Fill-only: a SIM already recorded is never replaced. */
    @Query("UPDATE transactions SET simId = :simId WHERE txId = :txId AND simId IS NULL")
    suspend fun fillSim(txId: String, simId: Int)

    @Query("UPDATE transactions SET line = :line, lineBy = :by WHERE id = :id")
    suspend fun setLine(id: Long, line: Int, by: LineBy?)

    @Query("SELECT txId, direction, directionFlipped, balanceAfter, rawBody FROM transactions WHERE parsedOk = 1")
    suspend fun storedTexts(): List<StoredText>
}
