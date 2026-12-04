package it.daybriefing.app.support

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.writeToContact
import it.daybriefing.app.data.support.TodayInvite
import it.daybriefing.app.news.openArticle

/**
 * Invito sotto il saluto di 'Oggi' (fase 2 dell'app gratis, scelte dell'utente del 02/12/2026), tolto anche con uno
 * swipe. Versione Play: invito alla recensione con «Recensisci adesso», «Segnala un problema» e «Non ora»; dopo uno
 * qualunque dei tre (o lo swipe, che vale «Non ora») non compare più. Senza domande sull'opinione prima del pulsante e
 * senza filtri tra contenti e scontenti: le regole di Google sulle recensioni lo vietano. Versione GitHub: invito a
 * donare con «Sostieni» e la X; torna fra un mese. [onClose] salva la risposta.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun InviteCard(invite: TodayInvite, onClose: () -> Unit, onSupport: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val close by rememberUpdatedState(onClose)
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) close()
    }
    SwipeToDismissBox(swipe, backgroundContent = {}, modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        ) {
            when (invite) {
                TodayInvite.REVIEW -> Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.invite_review_text), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        FilledTonalButton(onClick = { openStorePage(context); close() }) {
                            Text(stringResource(R.string.invite_review_now))
                        }
                        TextButton(onClick = { writeToContact(context); close() }) {
                            Text(stringResource(R.string.invite_review_report))
                        }
                        TextButton(onClick = { close() }) {
                            Text(stringResource(R.string.invite_review_later))
                        }
                    }
                }
                TodayInvite.DONATE -> Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            stringResource(R.string.invite_donate_text),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).padding(top = 8.dp),
                        )
                        IconButton(onClick = { close() }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.fab_close))
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp), horizontalArrangement = Arrangement.End) {
                        FilledTonalButton(onClick = { onSupport(); close() }) {
                            Text(stringResource(R.string.invite_donate_action))
                        }
                    }
                }
                // Senza invito il riquadro non c'è (TodayPage lo mostra solo con un invito).
                TodayInvite.NONE -> Unit
            }
        }
    }
}

/** La pagina dell'app sul Play Store: nell'app del Play Store se c'è, altrimenti nel browser. Nessuna libreria. */
private fun openStorePage(context: Context) {
    val id = context.packageName
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$id".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { openArticle(context, "https://play.google.com/store/apps/details?id=$id") }
}
