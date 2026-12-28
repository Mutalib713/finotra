package gh.mutalib.sika.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.core.net.toUri

// Opens Android's own settings pages for Sika.

/**
 * ⚠ **Opens Sika's own app info, not the top of Android's settings.** Dropping someone at the
 * root of Settings and telling them to find "Apps → Sika → Permissions" is an instruction, not
 * a fix. `ACTION_APPLICATION_DETAILS_SETTINGS` with the package attached lands on the right
 * screen, which is what makes it a button rather than a suggestion.
 */
internal fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData("package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Android's own notification switches for Sika. */
internal fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
