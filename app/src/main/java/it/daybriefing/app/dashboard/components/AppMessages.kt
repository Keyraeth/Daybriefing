package it.daybriefing.app.dashboard.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * La striscia in basso dell'app (Snackbar): un modo solo per gli esiti delle operazioni (consolidamento del codice,
 * capitolo 3; scelta dell'utente del 24/11/2026: «esiti come striscia in basso ovunque»). La crea `MainActivity` e la
 * usano 'Oggi', le schede e i pannelli. [show] gira nello [scope] dell'app aperta, non in quello di chi la chiede:
 * il messaggio resta anche se il pannello che l'ha chiesto si chiude subito dopo.
 */
class AppMessages(val snackbar: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(text: String) {
        // È la striscia sullo schermo a togliere il messaggio dopo 4 secondi. Se nessuna striscia è disegnata (prima
        // configurazione con il pannello che l'ha chiesto già chiuso) il messaggio resterebbe in sospeso e comparirebbe
        // più tardi, fuori posto: dopo [STALE_MS] si lascia cadere (revisore, capitolo 3).
        scope.launch { withTimeoutOrNull(STALE_MS) { snackbar.showSnackbar(text, withDismissAction = true) } }
    }

    private companion object {
        const val STALE_MS = 6_000L
    }
}

val LocalAppMessages = staticCompositionLocalOf<AppMessages> { error("AppMessages non fornito da MainActivity") }

/**
 * Striscia in basso dentro un pannello. Un pannello è una finestra a parte e copre quella di 'Oggi' (revisione, punto
 * 28): ogni pannello da cui parte un esito la mette in fondo, come le Impostazioni e il calendario del ciclo.
 */
@Composable
fun AppMessagesHost(modifier: Modifier = Modifier) = DismissibleSnackbarHost(LocalAppMessages.current.snackbar, modifier)
