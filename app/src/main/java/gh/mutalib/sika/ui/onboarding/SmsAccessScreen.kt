package gh.mutalib.sika.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.Aura

// Sika is set up, but Android no longer lets it see the texts. Asked for on opening the app.

/**
 * READ_SMS reads the history and powers the sweep; RECEIVE_SMS wakes the app when a message
 * arrives. Separate runtime permissions despite sharing a group, and Sika needs both.
 */
val SMS_PERMISSIONS = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

/**
 * ⚠ An app installed from a file, not a shop, can find its SMS switch greyed out (Android 13 and up).
 * Android adds this menu item only after it has refused once, so it is said only where access is off.
 */
internal const val IF_GREYED_OUT =
    "Is SMS greyed out there? Go back to Finotra’s App info page, tap the three dots at the top, then “Allow restricted settings”."

fun hasSmsAccess(context: Context): Boolean = SMS_PERMISSIONS.all {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/**
 * @param refused he just said no, so [onAllow] now leads to Android's settings page instead of its
 * question, which it stops showing after a second no.
 * @param onNotNow opens Sika on what it already has. New payments are missed until access is back,
 * which is why the screen says so and comes back the next time Sika opens.
 */
@Composable
fun SmsAccessScreen(
    animated: Boolean,
    refused: Boolean,
    onAllow: () -> Unit,
    onNotNow: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Aura(animated = animated)
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 26.dp, vertical = 12.dp)) {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IconTile(R.drawable.ic_message, size = 84.dp, glyph = 36.dp)
                Spacer(Modifier.height(18.dp))
                Headline("Finotra can’t see your texts")
                Sub("SMS access is off, so new payments are not being written down. What is already here is safe.")
                if (refused) {
                    Sub("If Android doesn’t ask again, turn it on in its settings, under Permissions.")
                    Fine(IF_GREYED_OUT, centred = true)
                }
            }
            PrimaryButton(if (refused) "Open Android settings" else "Allow SMS access", onClick = onAllow)
            QuietButton("Not now", onNotNow)
        }
    }
}
