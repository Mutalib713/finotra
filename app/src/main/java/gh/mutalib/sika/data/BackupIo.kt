package gh.mutalib.sika.data

import android.content.Context
import android.net.Uri
import android.util.Log
import gh.mutalib.sika.TAG
import gh.mutalib.sika.notify.BudgetAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import gh.mutalib.sika.widget.SikaWidget

/**
 * Reading and writing the backup file on the phone.
 *
 * ⚠ **Through the Storage Access Framework, so Sika asks for no storage permission at all.**
 * The system file picker hands back a `Uri` for exactly the one file the user chose, and that
 * grant lasts for that file and nothing else. `WRITE_EXTERNAL_STORAGE` would ask for the whole
 * device to save one CSV, on an app whose pitch is that it reads nothing but MoMo messages.
 *
 * Everything here runs on `Dispatchers.IO`. The file is small — a few hundred rows — but a
 * `Uri` can point at a cloud provider that takes seconds to answer, and the main thread must
 * never be the one waiting.
 */
object BackupIo {

    /** How the export went. [rows] is what was written, so the screen can say a real number. */
    data class Export(val rows: Int, val error: String? = null)

    /**
     * What an import actually changed.
     *
     * Four separate numbers on purpose. "Imported 148" says nothing about whether it worked;
     * "0 added, 91 labels restored" says the rows were already there and the labels were the
     * thing that came back — which is the case this feature exists for.
     */
    data class Import(
        val added: Int = 0,
        val labels: Int = 0,
        val notes: Int = 0,
        val categories: Int = 0,
        val rules: Int = 0,
        val terms: Int = 0,
        /** PLAN S1: payments whose split came back from the file. */
        val splits: Int = 0,
        val problems: List<String> = emptyList(),
        val error: String? = null,
        /** PLAN B1: monthly limits that came back from the file. */
        val limits: Int = 0,
        /** PLAN C1: typed cash entries that were not on the phone yet. */
        val cash: Int = 0,
        /** PLAN C1: true when the starting cash came back (only onto a phone that had none). */
        val cashStart: Boolean = false,
        /** PLAN G1: savings goals that were not on the phone yet. */
        val goals: Int = 0,
        /** PLAN G1: amounts put into or taken out of a goal that were not on the phone yet. */
        val goalMoves: Int = 0,
        /** PLAN D1: lines of who owes whom that were not on the phone yet. */
        val debts: Int = 0,
        /** PLAN W2-7: senders (and his ticks) that were not on the phone yet. */
        val senders: Int = 0,
        /** PLAN W2-8: learned wordings that were not on the phone yet. */
        val templates: Int = 0,
        /** PLAN A2-6: accounts of a sender with several, or his names for them, that came back. */
        val accounts: Int = 0,
    ) {
        val changedNothing: Boolean
            get() = added == 0 && labels == 0 && notes == 0 && categories == 0 &&
                rules == 0 && terms == 0 && splits == 0 && limits == 0 && cash == 0 && !cashStart &&
                goals == 0 && goalMoves == 0 && debts == 0 && senders == 0 && templates == 0 && accounts == 0
    }

    suspend fun export(context: Context, uri: Uri): Export = withContext(Dispatchers.IO) {
        runCatching {
            val db = SikaDatabase.get(context)
            val transactions = db.transactions().allChronological()
            val text = Backup.write(
                transactions, db.categories().all(), db.rules().all(), db.terms().all(),
                db.items().all(),
                // PLAN C1: typed cash cannot be re-read from any inbox, so it must be in the file.
                db.cash().all(), db.cash().start(),
                // PLAN G1: goals are typed too, so nothing else could bring them back.
                db.goals().goals(), db.goals().moves(),
                // PLAN D1: who owes whom is typed or marked by hand: no inbox holds it.
                db.debts().all(),
                // PLAN W2-7/W2-8: his ticks and taught wordings are decisions, not in any inbox.
                db.senders().all(), db.templates().all(),
                // PLAN A2-6: which payment is on which of a sender's accounts, and what he calls them.
                db.lines().all(),
            )
            context.contentResolver.openOutputStream(uri, "wt")
                ?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: return@runCatching Export(0, "Finotra could not open that file to write.")
            Log.i(TAG, "exported " + transactions.size + " transactions")
            Export(transactions.size)
        }.getOrElse {
            Log.e(TAG, "export failed", it)
            Export(0, "Finotra could not write that file. Nothing was changed.")
        }
    }

    suspend fun import(context: Context, uri: Uri): Import = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return@runCatching Import(error = "Finotra could not open that file.")

            val parsed = Backup.read(text)
            parsed.fatal?.let { return@runCatching Import(error = it) }
            BackupRestore.apply(SikaDatabase.get(context), parsed).also {
                // PLAN B1: labels and limits that came back can put a category over 80% at
                // once. That is history arriving, not spending happening, so it is recorded
                // as handled and nothing is posted.
                BudgetAlert.check(context, notify = false)
                // PLAN W1: a restore can change every figure the widget shows.
                SikaWidget.refresh(context)
            }
        }.getOrElse {
            Log.e(TAG, "import failed", it)
            Import(error = "Finotra could not read that file. Nothing was changed.")
        }
    }
}
