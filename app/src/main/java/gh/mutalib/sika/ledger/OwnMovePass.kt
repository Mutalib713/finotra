package gh.mutalib.sika.ledger

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.ui.onboarding.OnboardingPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs [OwnMoves] over the stored ledger and saves the pairs it finds (PLAN W2-5).
 *
 * The thin database half, like [ReconcilePass]: the rules live in [OwnMoves], tested on the JVM.
 * Runs after the balance check on every sweep and every new text, because a greyed bank debit
 * (decided by that check) is never half of a move.
 *
 * @return how many new pairs were saved.
 */
object OwnMovePass {

    suspend fun run(context: Context): Int = withContext(Dispatchers.IO) {
        val db = SikaDatabase.get(context)
        val dao = db.transactions()
        val rows = dao.allChronological()
        val me = OwnMoves.identity(rows, OnboardingPrefs.name(context))
        val pairs = OwnMoves.match(rows, me)
        val saved = db.withTransaction {
            dao.dropBrokenMoves()
            pairs.count { (from, into) -> dao.linkMove(from.id, into.id) }
        }
        // An out that arrived a minute before its in may already have asked "what was this for?".
        // Moving money to himself needs no category, so that question is taken back.
        pairs.forEach { (from, _) -> CategoryPrompt.cancel(context, from.id) }
        if (saved > 0) Log.i(TAG, "own moves: $saved new pair(s)")
        saved
    }
}
