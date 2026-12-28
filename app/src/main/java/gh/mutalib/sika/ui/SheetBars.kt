/*
 * The clock and icons at the top of the phone while a panel is open. Every ModalBottomSheet in Sika
 * passes this.
 */
package gh.mutalib.sika.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import gh.mutalib.sika.ui.theme.LocalSikaColors
import gh.mutalib.sika.ui.theme.SurfaceRaised

/**
 * A panel is its own window, so it doesn't take the bar colours MainActivity sets. Left to choose
 * for itself it drew black icons over the dark page (seen on the emulator, 2026-12-22).
 *
 * "Light" names the background, so true means dark icons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun sheetBars(): ModalBottomSheetProperties {
    val lightPage = !LocalSikaColors.current.isDark
    return ModalBottomSheetProperties(
        isAppearanceLightStatusBars = lightPage,
        isAppearanceLightNavigationBars = lightPage,
    )
}

/**
 * The panel every form in Sika opens in.
 *
 * ⚠ Fully open, never half. Seen on the emulator 2026-12-08: half open, Save and the date sat below
 * the fold, and the taller letter keyboard hid the note box while he typed into it. The payment sheet
 * is the exception ([full] false): it is read more often than it is filled in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SikaSheet(onDismiss: () -> Unit, full: Boolean = true, content: @Composable () -> Unit) {
    ModalBottomSheet(
        properties = sheetBars(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = full),
        containerColor = SurfaceRaised,
        dragHandle = null,
    ) { content() }
}
