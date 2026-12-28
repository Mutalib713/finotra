package gh.mutalib.sika.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet

// The tables for what the user set up (senders, wordings, semesters), and how Kotlin types are stored.

/**
 * One SMS sender found by "Find my accounts" (PLAN W2-7, schema 15), and what he chose for it.
 *
 * ⚠ **Sacred Rule 2: only names and counts, never a message.** A scan reads every sender's texts
 * in memory to count them, and keeps nothing of a text it reads. Rows are written only when he
 * saves his choices, so a scan he walks away from leaves no trace and still shows its senders as
 * new next time.
 *
 * [key] is the address trimmed and lower-cased, so `GCB Bank` and `gcb bank ` are one sender.
 */
@Entity(tableName = "senders")
data class SenderEntity(
    @PrimaryKey val key: String,
    /** The address as Android gave it, for display and for the read gate. */
    val address: String,
    /** READY, AUTO_READ or IDENTIFY at the last scan — see `accounts/FindAccounts.Status`. */
    val status: String,
    /** How many of its texts looked like money at the last scan. */
    val possible: Int,
    /** How many texts it had in the inbox at the last scan. */
    val total: Int,
    /** He ticked it: its money texts are read from now on (Sacred Rule 2). */
    val ticked: Boolean,
    /** What he said it is, for an Identify sender: MOBILE_MONEY, BANK, PAYMENT_APP or OTHER. */
    val kind: String? = null,
    /** The name he gave it ("My savings bank"), or null to show the address. */
    val displayName: String? = null,
    val firstSeenAt: Long,
    val lastScanAt: Long,
)

/**
 * One learned wording, from "Fix this reading" (PLAN W2-8, schema 15). See
 * `parser/TemplateLearner` for what the fields mean.
 *
 * ⚠ **Belongs to ONE sender ([senderKey]) and is never applied to another.** A hand-written
 * reader (MTN, Telecel, GCB, CalBank) always beats a template; a template beats the automatic
 * reader. Switching one off ([enabled]) or deleting it re-reads that sender's history.
 */
@Entity(
    tableName = "templates",
    indices = [Index(value = ["uid"], unique = true), Index(value = ["senderKey"])],
)
data class TemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Random, made when learned. What a backup matches on. */
    val uid: String,
    val senderKey: String,
    val pattern: String,
    val direction: Direction,
    val fixedWho: String? = null,
    val fixedFee: Long? = null,
    val fixedTax: Long? = null,
    @ColumnInfo(defaultValue = "1")
    val enabled: Boolean = true,
    val createdAt: Long,
) {
    fun spec() = gh.mutalib.sika.parser.TemplateSpec(pattern, direction, fixedWho, fixedFee, fixedTax)
}

/**
 * Room stores enums as their names. Written out rather than stored as ordinals on purpose:
 * an ordinal silently changes meaning the moment someone reorders an enum, which would
 * turn every stored `IN` into `OUT` with no error anywhere.
 */
class Converters {
    @TypeConverter fun directionToString(v: Direction): String = v.name
    @TypeConverter fun stringToDirection(v: String): Direction = Direction.valueOf(v)

    @TypeConverter fun shapeToString(v: Shape): String = v.name
    @TypeConverter fun stringToShape(v: String): Shape = Shape.valueOf(v)

    @TypeConverter fun labelSourceToString(v: LabelSource): String = v.name
    @TypeConverter fun stringToLabelSource(v: String): LabelSource = LabelSource.valueOf(v)

    @TypeConverter fun reconciledToString(v: Reconciled): String = v.name
    @TypeConverter fun stringToReconciled(v: String): Reconciled = Reconciled.valueOf(v)

    @TypeConverter fun walletToString(v: Wallet): String = v.name
    @TypeConverter fun stringToWallet(v: String): Wallet = Wallet.valueOf(v)

    @TypeConverter fun debtKindToString(v: DebtKind): String = v.name
    @TypeConverter fun stringToDebtKind(v: String): DebtKind = DebtKind.valueOf(v)

    @TypeConverter fun readCheckToString(v: ReadCheck?): String? = v?.name
    @TypeConverter fun stringToReadCheck(v: String?): ReadCheck? =
        v?.let { s -> ReadCheck.entries.firstOrNull { it.name == s } }

    @TypeConverter fun lineByToString(v: LineBy?): String? = v?.name
    @TypeConverter fun stringToLineBy(v: String?): LineBy? = v?.let { s -> LineBy.entries.firstOrNull { it.name == s } }

    @TypeConverter fun lineStateToString(v: LineState): String = v.name
    @TypeConverter fun stringToLineState(v: String): LineState = LineState.valueOf(v)

    @TypeConverter fun simsToString(v: Set<Int>): String = v.sorted().joinToString(",")
    @TypeConverter fun stringToSims(v: String): Set<Int> = v.split(',').mapNotNull { it.toIntOrNull() }.toSet()
}

/**
 * One named stretch of a student's year — "First semester, Year 1".
 *
 * ⚠ **A table rather than the two SharedPreferences keys it replaces, and the reason is
 * Mutalib's own instruction (2026-09-02):** *"the semester we can label them lets say first
 * sem year 1 or something"*. Labelling implies more than one, and more than one implies a
 * list you can step through — which turns semester mode from a setting configured once into
 * the way the year is actually divided. He graduates in 2029, so that is about eight of them.
 *
 * ⚠ **Dates are stored as epoch days, not millis and not text.** A semester is a range of
 * DAYS; storing an instant would invite a timezone question that has no answer here, and
 * storing text would make ordering a string comparison. Epoch day is one integer, sorts
 * correctly, and converts to `LocalDate` without a zone.
 *
 * ⚠ **[endExclusiveDay] is exclusive**, matching `Period` everywhere else in this app. The
 * last millisecond of a range is where bugs hide; "before the first day of the next term" has
 * no such edge.
 */
@Entity(tableName = "terms")
data class TermEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** What Mutalib calls it. Free text — his year numbering is his business, not Sika's. */
    val name: String,
    val startDay: Long,
    val endExclusiveDay: Long,
) {
    val start: java.time.LocalDate get() = java.time.LocalDate.ofEpochDay(startDay)
    val endExclusive: java.time.LocalDate get() = java.time.LocalDate.ofEpochDay(endExclusiveDay)

    /** True while today falls inside it. Half-open, so the last day still counts. */
    fun contains(day: java.time.LocalDate): Boolean =
        !day.isBefore(start) && day.isBefore(endExclusive)
}
