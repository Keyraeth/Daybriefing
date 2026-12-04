package it.daybriefing.app.widget

import android.content.Context
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.MainActivity
import it.daybriefing.app.R
import it.daybriefing.app.model.Clock
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.minuteOfDayToTime
import it.daybriefing.app.model.toMinuteOfDay
import it.daybriefing.app.model.Dose
import it.daybriefing.app.data.medicines.MedicineActions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime

/**
 * Widget "Medicine di oggi": le dosi del giorno con il pulsante "Presa" direttamente sulla home.
 * Le medicine al bisogno non compaiono (si segnano dall'app).
 */
class MedicineWidget : GlanceAppWidget() {

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = (context.applicationContext as DaybriefingApp).container.medicines
        val today = WidgetUpdates.refreshDay()
        val initial = today to repo.dosesOn(today).first()
        provideContent {
            // Il giorno arriva da `WidgetUpdates.day`: letto una volta sola qui sopra, con la sessione ancora aperta un
            // cambio di data ridisegnava le dosi del giorno prima (revisione, punto 64).
            val flow = remember { WidgetUpdates.day.flatMapLatest { day -> repo.dosesOn(day).map { day to it } } }
            val (day, doses) = flow.collectAsState(initial).value
            GlanceTheme { Content(doses, day) }
        }
    }
}

class MedicineWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MedicineWidget()
}

/** "Presa" dal widget: come dalla notifica (scala la scorta, chiude la notifica, controlla le scorte). */
class TakeDoseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[MedicineIdKey] ?: return
        val minute = parameters[MinuteKey] ?: return
        val time = minuteOfDayToTime(minute)
        // Il giorno delle dosi mostrate nel widget: con `LocalDate.now()`, dopo mezzanotte la dose di ieri ancora
        // nel widget si segnava su oggi. Senza il parametro (non dovrebbe succedere: lo mette sempre il widget): oggi.
        val day = parameters[DayKey]?.let(LocalDate::ofEpochDay) ?: LocalDate.now()
        // Come da 'Oggi' e dalla notifica; il widget si aggiorna subito: chi ha toccato «Presa» lo sta guardando.
        MedicineActions.markTaken(context, id, day, time, widgetNow = true)
        // L'azione finisce qui e poi Android può fermare l'app: l'aggiornamento chiesto si aspetta.
        WidgetUpdates.settle()
    }

    companion object {
        val MedicineIdKey = ActionParameters.Key<Long>("medicineId")
        val MinuteKey = ActionParameters.Key<Int>("minute")
        val DayKey = ActionParameters.Key<Long>("epochDay")
    }
}

@Composable
private fun Content(doses: List<Dose>, day: LocalDate) {
    val ctx = LocalContext.current
    val now = LocalTime.now()
    Column(widgetFrameModifier()) {
        Row(
            GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TintedIcon(R.drawable.ic_notification_medicine, ColorProvider(Teal), 18.dp)
            Spacer(GlanceModifier.width(8.dp))
            Text(
                ctx.getString(R.string.medicine_widget_title),
                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GlanceTheme.colors.onSurface),
                modifier = GlanceModifier.defaultWeight(),
            )
            if (doses.isNotEmpty()) {
                Text(
                    ctx.getString(R.string.tasks_progress, doses.count { it.taken }, doses.size),
                    style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant),
                )
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        when {
            doses.isEmpty() -> Text(
                ctx.getString(R.string.medicines_none_today),
                style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant),
            )
            doses.all { it.taken } -> Row(verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(R.drawable.ic_w_check, ColorProvider(Green), 18.dp)
                Spacer(GlanceModifier.width(6.dp))
                Text(
                    ctx.getString(R.string.medicines_all_taken),
                    style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface),
                )
            }
            else -> LazyColumn {
                items(doses, itemId = { it.medicine.id * 1440 + it.time.toMinuteOfDay() }) { d ->
                    DoseLine(d, d.isLate(now), day)
                }
            }
        }
    }
}

@Composable
private fun DoseLine(d: Dose, late: Boolean, day: LocalDate) {
    val ctx = LocalContext.current
    // Con il carattere del telefono grande l'ora cresce: la colonna si allarga con lei, così l'ora resta intera
    // anche al massimo, a 12 e a 24 ore, e il nome si taglia prima (prima a 1.3 si leggeva «12:30 …» e a 2.0
    // «12:3…»; scelta dell'utente del 26/11/2026, revisione 108). `applyDimension` segue anche la crescita non
    // lineare di Android 14 e successivi.
    val metrics = ctx.resources.displayMetrics
    val grow = (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, metrics) / metrics.density / 13f)
        .coerceAtLeast(1f)
    Row(GlanceModifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            hhmm(d.time),
            style = TextStyle(
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = if (late) ColorProvider(Orange) else GlanceTheme.colors.onSurface,
            ),
            // A 12 ore «12:30 PM» non ci sta in 46 dp (orologio a 12 ore, 25/11/2026).
            modifier = GlanceModifier.width((if (Clock.twelveHour) 68.dp else 46.dp) * grow),
            maxLines = 1,
        )
        Text(
            d.medicine.name,
            style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        if (d.taken) {
            TintedIcon(R.drawable.ic_w_check, ColorProvider(Green), 20.dp, ctx.getString(R.string.medicine_taken))
        } else {
            Text(
                ctx.getString(R.string.notif_medicine_taken),
                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ColorProvider(Color.White)),
                modifier = GlanceModifier
                    .background(if (late) Orange else Teal)
                    .cornerRadius(14.dp)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
                    .clickable(
                        actionRunCallback<TakeDoseAction>(
                            actionParametersOf(
                                TakeDoseAction.MedicineIdKey to d.medicine.id,
                                TakeDoseAction.MinuteKey to d.time.toMinuteOfDay(),
                                TakeDoseAction.DayKey to day.toEpochDay(),
                            ),
                        ),
                    ),
            )
        }
    }
}
