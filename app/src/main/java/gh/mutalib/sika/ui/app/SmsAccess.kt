/*
 * The two things only Android can allow: reading texts, and showing notifications. Each knows whether
 * it is on now, and how to ask for it.
 */
package gh.mutalib.sika.ui.app

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.ui.onboarding.SMS_PERMISSIONS
import gh.mutalib.sika.ui.onboarding.hasSmsAccess
import gh.mutalib.sika.ui.settings.openAppSettings
import gh.mutalib.sika.ui.settings.openNotificationSettings

/**
 * @param ask shows Android's question. Android stops showing it after a second no.
 * @param askOrOpenSettings the same, or Sika's page in Android's settings once it has been refused.
 */
internal class SmsAccess(
    val granted: Boolean,
    val refused: Boolean,
    val ask: () -> Unit,
    val askOrOpenSettings: () -> Unit,
)

@Composable
internal fun rememberSmsAccess(onGranted: () -> Unit): SmsAccess {
    val context = LocalContext.current
    val arrived by rememberUpdatedState(onGranted)
    var granted by remember { mutableStateOf(hasSmsAccess(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }

    fun update(now: Boolean) {
        if (now && !granted) arrived()
        granted = now
    }

    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        // Both or neither. READ_SMS alone gives a ledger that only updates when the app is
        // opened; RECEIVE_SMS alone gives no history at all.
        val ok = results.isNotEmpty() && results.values.all { it }
        refused = !ok
        update(ok)
    }
    // It can be changed in Android's own settings while Sika is in the background.
    LifecycleResumeEffect(Unit) {
        update(hasSmsAccess(context))
        onPauseOrDispose {}
    }

    val ask = { question.launch(SMS_PERMISSIONS) }
    return SmsAccess(granted, refused, ask, askOrOpenSettings = { if (refused) openAppSettings(context) else ask() })
}

/** Whether notifications are on, and the way to change that. */
internal class NotificationAccess(val on: Boolean, val change: () -> Unit)

/**
 * ⚠ **Asked from the last setup screen and from the card on Home, and never by itself.** Two dialogs
 * at once is how you get both refused.
 *
 * Android stops showing its question after a second no, and then answers for him without a word: a
 * tap would seem to do nothing. The sign is that it isn't willing to explain itself either before
 * or after, and then its own settings page is opened instead.
 */
@Composable
internal fun rememberNotificationAccess(): NotificationAccess {
    val context = LocalContext.current
    var on by remember { mutableStateOf(CategoryPrompt.canPost(context)) }
    val activity = LocalActivity.current
    var refusedBefore by rememberSaveable { mutableStateOf(false) }

    val question = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        on = CategoryPrompt.canPost(context)
        if (!ok && !refusedBefore && !refusedOnce(activity)) openNotificationSettings(context)
    }
    LifecycleResumeEffect(Unit) {
        on = CategoryPrompt.canPost(context)
        onPauseOrDispose {}
    }

    return NotificationAccess(on) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !on) {
            refusedBefore = refusedOnce(activity)
            question.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings(context)
        }
    }
}

/** He said no exactly once, so Android would still show its question again. */
private fun refusedOnce(activity: Activity?): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
