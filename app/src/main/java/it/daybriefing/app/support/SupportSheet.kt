package it.daybriefing.app.support

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.daybriefing.app.BuildConfig
import it.daybriefing.app.R
import it.daybriefing.app.dashboard.components.AppSheet
import it.daybriefing.app.dashboard.components.sheetPadding
import it.daybriefing.app.news.openArticle

/**
 * Pagine per le donazioni, solo nella versione GitHub (scelta dell'utente del 02/12/2026: GitHub Sponsors, Liberapay e
 * Ko-fi). Le pagine aperte dall'utente nella fase 4 (04/12/2026, `docs/aree/premium.md`); gli stessi indirizzi sono nel
 * README e in FUNDING.yml del progetto pubblico (`pubblico/`). Liberapay senza la lingua nell'indirizzo, così la
 * pagina si apre nella lingua di chi la visita.
 */
object DonationLinks {
    const val GITHUB_SPONSORS = "https://github.com/sponsors/Keyraeth"
    const val LIBERAPAY = "https://liberapay.com/Keyraeth"
    const val KOFI = "https://ko-fi.com/keyraeth"
}

/**
 * «Sostieni Daybriefing», dalle Impostazioni e dall'invito mensile in 'Oggi' (fase 2 dell'app gratis, 02/12/2026).
 * Versione Play: solo la frase scelta dall'utente, senza link né pulsanti (Google Play rifiuta i link alle donazioni dei
 * privati). Versione GitHub: chi fa l'app, le spese vere e i pulsanti per donare. La donazione non dà niente in cambio.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AppSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .sheetPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.support_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            if (!BuildConfig.DONATIONS) {
                Text(stringResource(R.string.support_play_text), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(stringResource(R.string.support_github_who), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.support_github_costs), style = MaterialTheme.typography.bodyLarge)
                listOf(
                    R.string.support_github_sponsors to DonationLinks.GITHUB_SPONSORS,
                    R.string.support_liberapay to DonationLinks.LIBERAPAY,
                    R.string.support_kofi to DonationLinks.KOFI,
                ).forEach { (label, url) ->
                    FilledTonalButton(onClick = { openArticle(context, url) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(label))
                    }
                }
            }
        }
    }
}
