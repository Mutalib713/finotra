package gh.mutalib.sika.sms

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * When Sika last looked at the inbox, and the newest MoMo text it has seen (PLAN T2).
 *
 * ⚠ **The newest text is the useful half, not the check time.** The sweep runs every time the
 * app opens, so "last checked" on a screen inside the app always reads "just now" — true and
 * useless. What catches a real failure is the NEWEST MoMo text Sika saw: if a MoMo payment
 * just arrived on the phone and the newest shown is older, Sika is not seeing MTN's texts —
 * for example because MTN changed its sender name, which the exact `MobileMoney` filter
 * would otherwise turn into silence.
 *
 * Every MoMo text counts as "seen", adverts included — the question is whether texts are
 * arriving, not whether they were money.
 */
object LastRead {
    private const val FILE = "sika_prefs"
    private const val CHECKED = "inbox_checked_at"
    private const val NEWEST = "inbox_newest_at"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Called after every sweep and every live text. [newest] only ever moves forward. */
    fun mark(context: Context, newest: Long?, checkedAt: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        val keep = maxOf(newest ?: 0L, p.getLong(NEWEST, 0L))
        p.edit {
            putLong(CHECKED, checkedAt)
            if (keep > 0L) putLong(NEWEST, keep)
        }
    }

    data class Snapshot(val checkedAt: Long?, val newestAt: Long?)

    private fun read(p: SharedPreferences) = Snapshot(
        checkedAt = p.getLong(CHECKED, 0L).takeIf { it > 0L },
        newestAt = p.getLong(NEWEST, 0L).takeIf { it > 0L },
    )

    /** Emits now, then again whenever either value changes — including from the receiver. */
    fun observe(context: Context): Flow<Snapshot> = callbackFlow {
        val p = prefs(context)
        // Held here on purpose: SharedPreferences keeps its listeners in a WeakHashMap, so a
        // listener nothing else references can be collected and silently stop firing.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == CHECKED || key == NEWEST) trySend(read(prefs))
        }
        trySend(read(p))
        p.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mma")
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

    /** "just now", "today, 9:15AM", "yesterday, 9:15PM", "3 Dec, 9:15AM". Pure, for tests. */
    fun describe(at: Long, now: ZonedDateTime, zone: ZoneId): String {
        val t = Instant.ofEpochMilli(at).atZone(zone)
        val minutes = java.time.Duration.between(t, now).toMinutes()
        if (minutes in 0..1) return "just now"
        val days = java.time.temporal.ChronoUnit.DAYS.between(t.toLocalDate(), now.toLocalDate())
        val day = when (days) {
            0L -> "today"
            1L -> "yesterday"
            else -> DAY.format(t)
        }
        return "$day, ${TIME.format(t)}"
    }
}
