package it.daybriefing.app.dashboard.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import it.daybriefing.app.R
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// Date scritte per esteso, comuni a più schede.

/**
 * Il giorno di oggi per le schermate: la data unica dell'app (`Today` in `AppContainer`), data da `MainActivity`.
 * Si usa al posto di `LocalDate.now()` in ogni schermata che mostra qualcosa rispetto a oggi («oggi», «ieri», in
 * ritardo, il giorno segnato nel calendario): cambia per tutte insieme a mezzanotte e chi la legge si ridisegna. Il
 * valore di riserva serve solo fuori dall'app (anteprime, test): dentro c'è sempre quello di `MainActivity`.
 */
val LocalToday = compositionLocalOf { LocalDate.now() }

/**
 * Per le schermate con un giorno o un mese scelto (Calendario, storici, calendario del ciclo): quando [today] cambia
 * (mezzanotte con la schermata aperta, ritorno il giorno dopo) chiama [onNewDay] con il giorno di prima e quello nuovo,
 * così chi guardava oggi passa al giorno nuovo (scelta dell'utente del 24/11/2026: «passano da soli», come 'Oggi').
 * L'ultimo giorno visto resta anche se la schermata esce di scena e torna (`rememberSaveable`).
 */
@Composable
fun OnNewDay(today: LocalDate, onNewDay: (before: LocalDate, after: LocalDate) -> Unit) {
    var shown by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val current by rememberUpdatedState(onNewDay)
    LaunchedEffect(today) {
        val before = LocalDate.ofEpochDay(shown)
        if (before != today) current(before, today)
        shown = today.toEpochDay()
    }
}

/** "Lunedì 3 marzo": giorno della settimana, giorno e mese, con l'iniziale maiuscola. */
internal fun longDayLabel(d: LocalDate): String =
    d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())).replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** "Oggi", "Ieri", altrimenti come [longDayLabel]: titoli dei giorni negli elenchi (spese, storico delle notizie). */
@Composable
internal fun relativeDayLabel(d: LocalDate): String {
    val today = LocalToday.current
    return when (d) {
        today -> stringResource(R.string.todo_today)
        today.minusDays(1) -> stringResource(R.string.money_yesterday)
        else -> longDayLabel(d)
    }
}

/** "mar 10 nov", con l'anno solo se diverso da quello corrente ("mer 10 nov 2027"). */
fun shortDate(d: LocalDate, today: LocalDate = LocalDate.now()): String =
    d.format(
        DateTimeFormatter.ofPattern(if (d.year == today.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.getDefault()),
    )

/** "Novembre 2026": nome del mese con l'iniziale maiuscola e anno. */
internal fun monthLabel(m: YearMonth): String =
    m.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) } + " " + m.year
