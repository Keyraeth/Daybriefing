package it.daybriefing.app.dashboard.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R

/** Testo arrivato da un'altra app ("Condividi" oppure il menu del testo selezionato). */
data class SharedText(val subject: String?, val text: String) {
    /** Titolo proposto: l'oggetto, oppure la prima riga del testo (accorciata). */
    val title: String get() = sharedTitle(subject, text)
}

fun sharedTitle(subject: String?, text: String): String {
    val raw = subject?.trim()?.takeIf { it.isNotEmpty() } ?: text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    return if (raw.length <= 80) raw else raw.take(79).trimEnd() + "…"
}

enum class ShareTarget { NOTE, DEADLINE, TODO, EXPENSE, PRICE, PARCEL }

/** Condivide un testo con le altre app (scelta dell'app di Android). */
internal fun shareText(context: Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

/**
 * Cosa diventa il testo condiviso: nota, scadenza, cosa da fare oggi o spesa; se contiene un link ([hasLink]) anche
 * "Segui il prezzo" (in cima: dall'app di un negozio è la scelta più probabile), e se contiene un numero di
 * spedizione o il link di un corriere ([hasParcel]) "Segui la spedizione", prima di tutto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(shared: SharedText, amountLabel: String?, hasLink: Boolean, hasParcel: Boolean, onChoose: (ShareTarget) -> Unit, onDismiss: () -> Unit) {
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                Text(
                    shared.text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
            }
            if (hasParcel) {
                ShareChoice(Icons.Rounded.LocalShipping, stringResource(R.string.share_parcel), stringResource(R.string.share_parcel_desc)) { onChoose(ShareTarget.PARCEL) }
            }
            if (hasLink) {
                ShareChoice(Icons.Rounded.Sell, stringResource(R.string.share_price), stringResource(R.string.share_price_desc)) { onChoose(ShareTarget.PRICE) }
            }
            ShareChoice(Icons.AutoMirrored.Rounded.StickyNote2, stringResource(R.string.share_note), stringResource(R.string.share_note_desc)) { onChoose(ShareTarget.NOTE) }
            ShareChoice(Icons.Rounded.Event, stringResource(R.string.share_deadline), stringResource(R.string.share_deadline_desc)) { onChoose(ShareTarget.DEADLINE) }
            ShareChoice(Icons.Rounded.TaskAlt, stringResource(R.string.share_todo), stringResource(R.string.share_todo_desc)) { onChoose(ShareTarget.TODO) }
            ShareChoice(
                Icons.Rounded.Payments,
                stringResource(R.string.share_expense),
                amountLabel?.let { stringResource(R.string.share_expense_found, it) } ?: stringResource(R.string.share_expense_desc),
            ) { onChoose(ShareTarget.EXPENSE) }
        }
    }
}

@Composable
private fun ShareChoice(icon: ImageVector, title: String, desc: String, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
