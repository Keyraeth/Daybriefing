package it.daybriefing.app.dashboard.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.daybriefing.app.R
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/**
 * Scelta dei giorni della settimana. [days] contiene i numeri 1..7 (lunedì..domenica). Chi la usa (medicine e
 * abitudini) ha già scelto "Alcuni giorni": si segnano solo i giorni voluti, e vuoto = nessun giorno ancora scelto.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeekdayChips(days: List<Int>, onChange: (List<Int>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.medicine_days), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach { d ->
                FilterChip(
                    selected = d.value in days,
                    onClick = { onChange((if (d.value in days) days - d.value else days + d.value).sorted()) },
                    label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                )
            }
        }
    }
}
