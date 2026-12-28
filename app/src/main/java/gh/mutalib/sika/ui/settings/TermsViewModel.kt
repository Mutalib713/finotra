package gh.mutalib.sika.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.data.Terms
import gh.mutalib.sika.notify.NotificationPrefs
import gh.mutalib.sika.ui.count
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// The list of semesters, and adding, changing or deleting one.

/**
 * The named semesters, and the three things you can do to one.
 *
 * ⚠ **Its own ViewModel rather than more fields on [SettingsViewModel].** Terms are read by
 * the report as well as by Settings, and the report has no business constructing a Settings
 * ViewModel to get at them. Small and separate beats large and shared.
 */
class TermsViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = SikaDatabase.get(app).terms()

    val terms: StateFlow<List<TermEntity>> =
        dao.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // Carries a pre-2026-09-03 single term into the list. Idempotent — see Terms.ensureSeeded.
        viewModelScope.launch { Terms.ensureSeeded(getApplication(), dao) }
    }

    /**
     * Writes one, whether it is new or an edit.
     *
     * ⚠ **id == 0 means "not saved yet"**, which is Room's own convention for an
     * autoGenerate primary key. Adding no longer inserts a row on the spot — see
     * SemestersScreen — so this is the single place a semester reaches the table, new or not.
     */
    fun save(term: TermEntity) {
        viewModelScope.launch {
            if (term.id == 0L) {
                dao.insert(term)
            } else {
                dao.update(term)
                // ⚠ **Editing a semester re-arms both of its alerts.** The "already told"
                // key is built from the row id, which does not change when the dates do — so
                // without this, moving an end date forward would pass in silence, because
                // Sika still believes it has announced that semester's ending.
                NotificationPrefs.forgetTermTold(getApplication(), term.id)
            }
        }
    }

    /** How many are recorded, so the editor can suggest a name for the next one. */
    suspend fun count(): Int = dao.count()

    /** ⚠ Removes the grouping, never a transaction. See SemestersScreen for why. */
    fun delete(term: TermEntity) {
        viewModelScope.launch {
            dao.delete(term.id)
            // Nothing points at a deleted term, so its record is dead weight — and an id
            // Room later reuses would arrive pre-silenced.
            NotificationPrefs.forgetTermTold(getApplication(), term.id)
        }
    }
}
