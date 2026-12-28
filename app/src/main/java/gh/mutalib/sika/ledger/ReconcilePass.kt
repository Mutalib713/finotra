package gh.mutalib.sika.ledger

import android.content.Context
import android.util.Log
import gh.mutalib.sika.TAG
import gh.mutalib.sika.warnPrivate
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.parser.asCedis
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Runs [Reconciler] over the stored ledger and writes each verdict back.
 *
 * The thin database half, kept apart from the arithmetic so the arithmetic stays testable on
 * the JVM. Runs after every sweep: the check is cheap and Sacred Rule 3 wants it current, not
 * something you remember to trigger.
 */
object ReconcilePass {

    suspend fun run(context: Context): ReconcileReport = withContext(Dispatchers.IO) {
        val dao = SikaDatabase.get(context).transactions()
        // PLAN W2-8 first: an automatic reading the chain shows was the wrong way round is turned
        // round BEFORE the verdicts are worked out, so the verdict is about the corrected row.
        val auto = AutoCheck.check(dao.allChronological())
        if (auto.changes.isNotEmpty()) {
            SikaDatabase.get(context).withTransaction {
                for (c in auto.changes) dao.setAutoCheck(c.id, c.direction, c.directionFlipped, c.readCheck)
            }
            Log.i(TAG, "auto-check: ${auto.changes.size} automatic readings updated")
        }
        val rows = auto.rows
        val byId = rows.associateBy { it.id }

        val checks = Reconciler.reconcile(rows)
        // ⚠ The difference used to be computed here and thrown away. Storing it is what lets
        // an explained gap reach a category total at all — nothing downstream of this runs the
        // reconciler, so an amount that only exists in memory is an amount the report cannot
        // see.
        //
        // ⚠ **Signed since 2026-12-06 (review S4).** It used to be stored as abs(), so money
        // that ARRIVED without a message was reported, and could be filed, as money that left.
        // Rows written before then hold the size only; this pass rewrites them on the next
        // sweep, so no migration is needed.
        //
        // ⚠ **Only rows whose verdict CHANGED are written, in one transaction** (review S11).
        // It used to save every row on every launch and every SMS, one save at a time, and
        // each save woke Home, Report and Settings to re-total the whole ledger.
        val changed = checks.filter { c ->
            val row = byId.getValue(c.id)
            row.reconciled != c.state || row.gapAmount != c.difference
        }
        if (changed.isNotEmpty()) {
            val db = SikaDatabase.get(context)
            db.withTransaction {
                for (c in changed) dao.setReconciled(c.id, c.state, c.difference)
            }
        }

        val anchorBefore = Reconciler.windowStarts(rows)

        val gaps = checks.filter { it.state == Reconciled.GAP }.map { c ->
            val row = byId.getValue(c.id)
            Gap(
                rowId = row.id,
                whenMillis = row.occurredAt,
                // ⚠ **When the hole OPENED, not when it was caught.** The check fires on the
                // message after the missing one, so this row's own date is the far end of the
                // window. Reporting it as the date of the loss sends someone looking on the
                // wrong day - Mutalib's question, 2026-09-01.
                sinceMillis = anchorBefore[row.id],
                counterparty = row.counterparty,
                shape = row.shape.name,
                amount = row.amount,
                expected = c.expected ?: 0L,
                actual = c.actual ?: 0L,
                difference = c.difference ?: 0L,
                explained = row.gapNote,
                sender = Accounts.sentTo(row),
            )
        }

        ReconcileReport(
            checked = checks.size,
            ok = checks.count { it.state == Reconciled.OK },
            unmoved = checks.count { it.state == Reconciled.UNMOVED },
            gaps = gaps,
            unchecked = checks.count { it.state == Reconciled.UNCHECKED },
        ).also { r ->
            Log.i(TAG, "reconcile: ${r.ok} ok, ${r.gaps.size} gaps, ${r.unmoved} unmoved, ${r.unchecked} unchecked, of ${r.checked}")
            // Newest first — a gap from last week matters more than one from June.
            // ⚠ Debug only, and this line was MISSED by the task 17 sweep. It printed a real
            // counterparty — a person's full name — plus their balance, straight into logcat.
            // Caught on the device on 2026-09-01 by reading the app's own output while
            // verifying the migration, which is exactly why a grep is not an audit.
            r.gaps.sortedByDescending { it.whenMillis }.take(12).forEach { g ->
                warnPrivate {
                    "gap ${g.date()} ${g.shape} '${g.counterparty}' amount ${g.amount.asCedis()} " +
                        "expected ${g.expected.asCedis()} actual ${g.actual.asCedis()} " +
                        "diff ${g.difference.asCedis()}"
                }
            }
        }
    }
}

data class Gap(
    /** The transaction that revealed it — the one *after* the hole. */
    val rowId: Long,
    val whenMillis: Long,
    /** The transaction before it, which opens the window. Null when this is the first one. */
    val sinceMillis: Long?,
    val counterparty: String,
    val shape: String,
    val amount: Long,
    val expected: Long,
    val actual: Long,
    /** actual − expected. Positive means the balance is higher than the maths predicted. */
    val difference: Long,
    /** What Mutalib said the missing money was, if he has said. */
    val explained: String? = null,
    /** PLAN W2-4: whose balance chain the gap is in ("MTN", "Telecel", "GCB"…). */
    val sender: String = "MTN",
) {
    fun date(): String = FORMAT.format(Instant.ofEpochMilli(whenMillis).atZone(ACCRA))
}

data class ReconcileReport(
    val checked: Int,
    val ok: Int,
    val gaps: List<Gap>,
    val unchecked: Int,
    /** PLAN W2-4: bank debits whose printed balance did not move — listed greyed, not counted. */
    val unmoved: Int = 0,
)

private val ACCRA: ZoneId = ZoneId.of("Africa/Accra")
private val FORMAT = DateTimeFormatter.ofPattern("d MMM HH:mm")
