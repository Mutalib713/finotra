package gh.mutalib.sika.widget

import android.content.Context
import androidx.core.content.edit
import gh.mutalib.sika.ledger.OneTap

/**
 * The last payment filed from the one-tap card, so the card can offer Undo (PLAN W3).
 *
 * Kept in a small preferences file, not in the ledger: it is about the card, and losing it costs
 * nothing but the Undo button.
 */
object OneTapMemory {
    private const val FILE = "sika_one_tap"
    private const val ROW = "row"
    private const val LABEL = "label"
    private const val AT = "at"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun last(context: Context): OneTap.Filed? = with(prefs(context)) {
        val label = getString(LABEL, null) ?: return null
        OneTap.Filed(getLong(ROW, -1L), label, getLong(AT, 0L))
    }

    // commit, not apply: the receiver that calls these redraws the card from them at once.
    fun remember(context: Context, filed: OneTap.Filed) = prefs(context).edit(commit = true) {
        putLong(ROW, filed.rowId)
        putString(LABEL, filed.label)
        putLong(AT, filed.at)
    }

    fun forget(context: Context) = prefs(context).edit(commit = true) { clear() }
}
