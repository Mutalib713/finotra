package gh.mutalib.sika.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The Settings switch for labelling money in (PLAN I1, 2026-12-06).
 *
 * ⚠ **Off by default — Mutalib's call.** Off, money arriving is just "money in", as it has
 * been since 2026-09-02. On, the sheet offers the money-in list and the report gains "Where
 * it came from".
 *
 * ⚠ **Turning it off erases nothing.** Labels already put on money in stay in the ledger and
 * in backups; they are only not shown, so turning it back on finds them where they were.
 */
object MoneyInPrefs {
    private const val FILE = "sika_prefs"
    private const val KEY = "label_money_in"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) = prefs(context).edit { putBoolean(KEY, on) }

    fun observe(context: Context): Flow<Boolean> = callbackFlow {
        val p = prefs(context)
        // Held here on purpose: SharedPreferences keeps its listeners in a WeakHashMap, so a
        // listener nothing else references can be collected and silently stop firing.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == KEY) trySend(prefs.getBoolean(KEY, false))
        }
        trySend(p.getBoolean(KEY, false))
        p.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

/**
 * Whether money-in labels are showing, for the rows drawn deep inside lists (Home, View all,
 * the report) that would otherwise each need the flag passed down by hand. Provided once, at
 * the top of `MainScreens`.
 */
val LocalLabelMoneyIn = staticCompositionLocalOf { false }

/**
 * PLAN S1: the extra items of every split payment, by transaction id, for rows drawn deep in
 * Home, View all and the report — the same way [LocalLabelMoneyIn] reaches them. Empty means
 * nothing is split, and every row reads exactly as before.
 */
val LocalItems = androidx.compose.runtime.compositionLocalOf<Map<Long, List<ItemEntity>>> { emptyMap() }

/**
 * PLAN B1: every spending category's monthly limit in pesewas, by name, for the report's
 * Breakdown. Empty means no limit is set, and the Breakdown reads exactly as before.
 */
val LocalLimits = androidx.compose.runtime.compositionLocalOf<Map<String, Long>> { emptyMap() }

/**
 * PLAN D1: who owes whom, for rows drawn deep in Home, View all and the report, so a payment
 * marked as lent reads "Lent to Ama + Kofi". Empty means nothing is marked, and every row reads
 * exactly as before.
 */
val LocalDebts = androidx.compose.runtime.compositionLocalOf { gh.mutalib.sika.ledger.DebtBook.EMPTY }
