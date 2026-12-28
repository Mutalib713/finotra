package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.sms.SetAsideSms
import gh.mutalib.sika.sms.SmsIngest
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import java.time.Instant
import java.time.format.DateTimeFormatter

private val WHEN: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, h:mma")

/**
 * Screen 4 — the messages Sika could not read.
 *
 * ⚠ **This screen exists because Settings already had a row pointing at it.** "Needs a look"
 * shipped on 2026-09-01 with a chevron and no destination, an hour after a comment was written
 * in this same codebase saying a control that goes nowhere is worse than no control. Built
 * rather than the chevron removed, because the queue is Sacred Rule 7 made visible: a message
 * the parser refuses is *held*, never guessed at and never dropped.
 *
 * ⚠ **These rows are in no total anywhere**, and the screen says so first. Every money field
 * on them is zero and `parsedOk` is false, so they are excluded from the reports, the charts
 * and the reconciliation walk. Someone who did not know that would reasonably assume their
 * figures already include this money.
 *
 * ⚠ **Nothing here can be edited into a transaction, and that is deliberate.** Typing an
 * amount from a message Sika misread would put a number in the ledger that no MoMo balance
 * backs — the one thing reconciliation cannot check. The repair route is the parser: the raw
 * body is kept verbatim (Sacred Rule 6), so teaching the reader this shape brings the message
 * in on the next sweep, with nothing retyped.
 */
@Composable
fun ReviewQueueScreen(
    queue: List<TransactionEntity>,
    /** PLAN T1: MoMo texts judged not to be money. Null until [onShowSetAside] loads them. */
    setAside: List<SetAsideSms>?,
    onShowSetAside: () -> Unit,
    animated: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader("Messages Finotra couldn't read", onBack)
                Spacer(Modifier.height(12.dp))
            }

            if (queue.isEmpty()) {
                item { NothingToReview() }
            } else {
                item {
                    Text(
                        "Finotra could not read " + count(queue.size) + ", so " +
                            (if (queue.size == 1) "it is" else "they are") + " in no total " +
                            "anywhere. Every figure in the app is the sum of what it could read.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Spacer(Modifier.height(14.dp))
                }

                items(queue, key = { it.id }) { row ->
                    MessageCard(
                        body = row.rawBody,
                        at = row.occurredAt,
                        tag = "NOT COUNTED",
                        tagColor = Warn,
                        // Worked out now by re-parsing, never recalled from when it failed. Fix
                        // the parser and a stale row starts reporting that it is readable.
                        reason = SmsIngest.reasonFor(row),
                    )
                }

                item {
                    Footnote(
                        "They are kept exactly as they arrived. If the reader is ever taught to " +
                            "understand them, these come in on their own — nothing has to be " +
                            "typed back.",
                    )
                }
            }

            // ---- PLAN T1: what Sika judged not to be money, so nothing vanishes unseen.
            item {
                Spacer(Modifier.height(26.dp))
                Text(
                    "Not money",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Texts from your accounts that Finotra decided were not payments: codes, adverts and failed " +
                        "payments. If a payment is missing from your figures, look here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Spacer(Modifier.height(12.dp))
            }

            when {
                setAside == null -> item {
                    Text(
                        "Show them",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.W600),
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Border, RoundedCornerShape(10.dp))
                            .clickable(onClick = onShowSetAside)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
                setAside.isEmpty() -> item {
                    Text(
                        "None. Every text from your accounts was either read or is in the list above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
                else -> {
                    // No key: the same advert can arrive twice in one second, and two rows with one
                    // key would crash the list. Nothing here moves, so a key would buy nothing.
                    items(setAside) { sms ->
                        MessageCard(
                            body = sms.body,
                            at = sms.receivedAt,
                            tag = "NOT MONEY",
                            tagColor = TextMuted,
                            reason = sms.reason,
                        )
                    }
                    item {
                        Footnote(
                            "Read from your messages each time, not saved by Finotra, so a text " +
                                "you delete from your messages leaves this list too.",
                        )
                    }
                }
            }
        }
    }
}

private fun count(n: Int): String = if (n == 1) "this message" else "these $n messages"

@Composable
private fun MessageCard(body: String, at: Long, tag: String, tagColor: Color, reason: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, Border, RoundedCornerShape(16.dp))
            .padding(13.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .border(1.dp, tagColor.copy(alpha = 0.42f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    tag,
                    style = MaterialTheme.typography.labelSmall,
                    color = tagColor,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                WHEN.format(Instant.ofEpochMilli(at).atZone(ACCRA)),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            // The message itself, whole. A truncated one cannot be compared against the
            // parser, which is the only thing this screen is really for.
            body,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(9.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Border))
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_warning),
                contentDescription = null,
                tint = tagColor,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                reason,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }
}

/** The good state, and the one that should be normal. */
@Composable
private fun NothingToReview() {
    Column(
        Modifier.fillMaxWidth().padding(top = 50.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).border(1.dp, Border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Nothing needs reviewing",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.W600),
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Finotra read every money message from your accounts. Every figure in the app is the sum " +
                "of all of them, with nothing left out.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }
}
