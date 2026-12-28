package gh.mutalib.sika.ui.accounts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.onboarding.IF_GREYED_OUT
import gh.mutalib.sika.ui.onboarding.PrimaryButton
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.onboarding.SMS_PERMISSIONS
import gh.mutalib.sika.ui.settings.openAppSettings
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// The first page of "Find my accounts", and what it shows instead when SMS access is off.

/** What the scan looks at, said before it looks. */
@Composable
private fun WhatItLooksAt() {
    PointRow(R.drawable.ic_shield, "It stays on this phone", "Finotra has no internet access, so nothing it sees can leave.")
    PointRow(R.drawable.ic_people, "Texts from people are never opened", "Anything sent from a phone number is skipped.")
    PointRow(
        R.drawable.ic_search,
        "Other senders are counted",
        "Finotra looks for amounts of money in their texts, then keeps only the count.",
    )
    PointRow(R.drawable.ic_lock, "Nothing is saved until you say so", "You see the list first.")
}

@Composable
private fun PointRow(icon: Int, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Icon(painterResource(icon), contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(13.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

internal fun LazyListScope.intro(onScan: () -> Unit, onByHand: () -> Unit) {
    item {
        Text(
            "Finotra looks through this phone's texts for banks, wallets and payment apps, and you choose " +
                "which ones it reads.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        WhatItLooksAt()
        Spacer(Modifier.height(22.dp))
        PrimaryButton("Scan my texts", onClick = onScan)
        Spacer(Modifier.height(4.dp))
        QuietButton("Add one by hand", onByHand)
    }
}

/** SMS access is off. Android shows its question only so many times, so its own page is offered too. */
@Composable
internal fun NoAccess(onAllowed: () -> Unit) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        // Empty when Android's question was swept away unanswered, which is not a yes.
        if (r.isNotEmpty() && r.values.all { it }) onAllowed()
    }
    Spacer(Modifier.height(46.dp))
    Text("Finotra can't see your texts", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
    Spacer(Modifier.height(8.dp))
    Text(
        "The scan needs SMS access. If nothing appears when you tap the button, turn it on in Android's settings.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    Spacer(Modifier.height(8.dp))
    Text(IF_GREYED_OUT, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    Spacer(Modifier.height(26.dp))
    PrimaryButton("Allow SMS access") { ask.launch(SMS_PERMISSIONS) }
    Spacer(Modifier.height(4.dp))
    QuietButton("Open Android settings") { openAppSettings(context) }
}
