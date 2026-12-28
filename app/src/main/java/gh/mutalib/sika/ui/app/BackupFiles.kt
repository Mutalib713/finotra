/*
 * Choosing where a backup is saved, and which file to restore.
 *
 * ⚠ **The Storage Access Framework, so Sika asks for no storage permission.** Android's own picker
 * returns the one file chosen and nothing else; WRITE_EXTERNAL_STORAGE would mean requesting the whole
 * device to save one CSV.
 */
package gh.mutalib.sika.ui.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import gh.mutalib.sika.data.Backup
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.settings.SettingsViewModel

/**
 * What the file picker will let you choose when restoring.
 *
 * ⚠ **More than `text/csv`, deliberately.** The same file comes back as `text/comma-separated-
 * values` from some providers and `application/octet-stream` from others — Drive and a few
 * file managers among them — and a picker that greys out the user's own backup is indefensible.
 * A full wildcard is not the answer either: the file is still validated when it is read, and
 * offering every file on the phone invites choosing a photo and being told no.
 */
private val BACKUP_TYPES = arrayOf(
    "text/csv",
    "text/comma-separated-values",
    "text/plain",
    "application/octet-stream",
)

/** Opens the picker for a file to restore from. */
@Composable
internal fun rememberRestorePicker(onPicked: (Uri) -> Unit): () -> Unit {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onPicked) }
    return { open.launch(BACKUP_TYPES) }
}

internal class BackupFiles(val export: () -> Unit, val import: () -> Unit)

@Composable
internal fun rememberBackupFiles(settings: SettingsViewModel): BackupFiles {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backup.MIME)) { uri ->
        uri?.let(settings::export)
    }
    val import = rememberRestorePicker(settings::import)
    // ⚠ The date is in the name because a folder of files all called `sika.csv` tells you nothing
    // about which one to restore.
    return BackupFiles(export = { save.launch(Backup.fileName(today(ACCRA))) }, import = import)
}
