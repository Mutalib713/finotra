package gh.mutalib.sika.data

import android.content.Context
import androidx.core.content.edit

/**
 * Which starter categories were deleted on purpose (review S9, 2026-12-06).
 *
 * ⚠ **Without this, deleting a starter lasted until the next launch.** Every sweep runs
 * [SikaDatabase.topUpDefaults], which re-adds any starter a phone is missing, and it had no
 * way to tell "never had it" from "deleted it". Kept in the same small settings file as the
 * notification switches, as lower-case names.
 */
object StarterPrefs {
    private const val FILE = "sika_prefs"
    private const val DELETED = "deleted_starters"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun deleted(context: Context): Set<String> =
        // A defensive copy: the set SharedPreferences hands back must never be edited in place.
        prefs(context).getStringSet(DELETED, emptySet())?.toSet() ?: emptySet()

    fun rememberDeleted(context: Context, name: String) =
        prefs(context).edit { putStringSet(DELETED, deleted(context) + name.trim().lowercase()) }

    /** Adding a category by that name again is the clearest way to say you want it back. */
    fun forgetDeleted(context: Context, name: String) =
        prefs(context).edit { putStringSet(DELETED, deleted(context) - name.trim().lowercase()) }
}
