package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.AskDialog
import gh.mutalib.sika.ui.accounts.TickBox
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Notifications on the last setup screen. Mutalib, 2026-12-27: "make it such a way that if you don't
// turn it on, you can't proceed to your dashboard", with "a small pop-up window" that says so, and a
// checkbox to turn them on.

/**
 * Whether the last screen holds him until notifications are on. Not someone who set Finotra up
 * without his texts: there would be no payments to ask about.
 *
 * ⚠ It can't hold anyone for good, and mustn't. Every answer is saved before this screen, so closing
 * Finotra and opening it again goes to Home, which then says that notifications are off.
 */
internal fun notificationsNeeded(smsOff: Boolean, on: Boolean): Boolean = !smsOff && !on

/**
 * The checkbox. Filled with the accent colour while it still has to be ticked, and an ordinary card
 * after that. Only Android can turn them on or off: a tap opens its question, or its settings.
 */
@Composable
internal fun NotificationCheck(on: Boolean, smsOff: Boolean, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val clock = LocalSetupClock.current
    val needed = notificationsNeeded(smsOff, on)
    val ground by animateColorAsState(if (needed) Accent else Surface, tween(250), label = "ground")
    val ink by animateColorAsState(if (needed) AccentContrast else TextPrimary, tween(250), label = "ink")
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ground)
            .border(1.dp, if (needed) Accent else Border, shape)
            .toggleable(value = on, role = Role.Checkbox) { onChange() }
            .padding(start = 16.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_bell), contentDescription = null,
            tint = if (needed) AccentContrast else Accent,
            modifier = Modifier.size(25.dp).rings(clock, 1300),
        )
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(if (on) "Notifications are on" else "Turn on notifications", style = SetupType.strong.copy(fontSize = 17.sp), color = ink)
            Text(
                when {
                    smsOff -> "Your month’s summary, and when a semester ends"
                    on -> "Finotra will ask what each payment was for"
                    else -> "Finotra needs them to ask what a payment was for"
                },
                style = SetupType.detail,
                color = if (needed) AccentContrast else TextMuted,
            )
        }
        if (needed) EmptyBox(ink) else TickBox(on)
    }
}

/** [TickBox]'s own outline is grey, which can hardly be seen on the accent colour. */
@Composable
private fun EmptyBox(ink: Color) = Box(Modifier.padding(8.dp).size(24.dp).border(2.dp, ink, RoundedCornerShape(8.dp)))

/** What he gets for trying to leave the last screen without them. */
@Composable
internal fun NotificationsFirst(onTurnOn: () -> Unit, onDismiss: () -> Unit) = AskDialog(
    title = "Turn on notifications first",
    text = "Finotra needs them to ask what a payment was for, and to warn you near a limit.",
    confirm = "Turn on",
    onConfirm = { onDismiss(); onTurnOn() },
    onDismiss = onDismiss,
)

/** The bell swings from its top, twice. */
private fun Modifier.rings(clock: SetupClock, at: Int) = graphicsLayer {
    transformOrigin = TransformOrigin(0.5f, 0.1f)
    rotationZ = through(clock.part(at, 1800), 0f, 18f, -15f, 12f, -9f, 5f, 0f, 18f, -15f, 12f, -9f, 5f, 0f)
}
