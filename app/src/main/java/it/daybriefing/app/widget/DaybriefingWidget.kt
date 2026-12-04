package it.daybriefing.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import it.daybriefing.app.MainActivity
import it.daybriefing.app.R
import it.daybriefing.app.model.hhmm
import it.daybriefing.app.model.onTheHour
import it.daybriefing.app.data.settings.WeatherSnapshot
import it.daybriefing.app.model.formatTemp
import java.time.temporal.ChronoUnit

/**
 * Widget "Il mio giorno": meteo della prima città e una riga per sezione
 * (scadenze, medicine, attività, notizie). Toccandolo si apre l'app.
 * Due formati: piccolo (meteo + 2 righe) e grande (tutto).
 */
class DaybriefingWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = WidgetData.load(context)
        provideContent {
            // Finché il widget è "vivo", ogni cambiamento nel database lo ridisegna con i dati nuovi.
            val flow = remember { WidgetData.flow(context) }
            val data by flow.collectAsState(initial)
            GlanceTheme { Content(data) }
        }
    }

    companion object {
        val SMALL = DpSize(140.dp, 110.dp)
        val LARGE = DpSize(250.dp, 180.dp)
    }
}

class DaybriefingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DaybriefingWidget()
}

private val Yellow = Color(0xFFE0B000)
private val NewsOrange = Color(0xFFD9480F)
private val RainBlue = Color(0xFF3B82F6)

private data class Line(val icon: Int, val tint: Color, val text: String, val strong: Boolean = false)

@Composable
private fun Content(d: WidgetData) {
    val ctx = LocalContext.current
    val large = LocalSize.current.height >= DaybriefingWidget.LARGE.height
    val lines = lines(ctx, d)

    Column(widgetFrameModifier().clickable(actionStartActivity<MainActivity>())) {
        WeatherHeader(ctx, d.weather, d.fahrenheit)
        Spacer(GlanceModifier.height(10.dp))
        val shown = if (large) lines.take(5) else lines.take(2)
        if (shown.isEmpty()) {
            LineRow(Line(R.drawable.ic_w_check, Green, ctx.getString(R.string.widget_all_good)))
        } else {
            shown.forEach { line ->
                LineRow(line)
                Spacer(GlanceModifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun WeatherHeader(ctx: Context, w: WeatherSnapshot?, fahrenheit: Boolean) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (w == null) {
            TintedIcon(R.drawable.ic_w_cloud, GlanceTheme.colors.onSurfaceVariant, 26.dp)
            Spacer(GlanceModifier.width(8.dp))
            Text(
                ctx.getString(R.string.widget_no_weather),
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                maxLines = 2,
            )
            return@Row
        }
        val (icon, tint) = when {
            w.kind == "SUNNY" && w.isNight -> R.drawable.ic_w_moon to Color(0xFF7986CB)
            w.kind == "SUNNY" -> R.drawable.ic_w_sun to Color(0xFFFFB300)
            w.kind == "RAIN" || w.kind == "STORM" -> R.drawable.ic_w_drop to RainBlue
            else -> R.drawable.ic_w_cloud to Color(0xFF90A4AE)
        }
        TintedIcon(icon, ColorProvider(tint), 30.dp)
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(
                formatTemp(w.temp, fahrenheit) + " " + w.city.ifBlank { ctx.getString(R.string.weather_current_location) },
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            Text(
                when {
                    w.rainingNow -> ctx.getString(R.string.summary_raining_now)
                    w.rainHour != null -> ctx.getString(R.string.summary_rain_at, onTheHour(w.rainHour))
                    else -> ctx.getString(R.string.summary_no_rain)
                },
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                maxLines = 1,
            )
        }
        val alert = when (w.alert) {
            "RED" -> R.string.alert_level_red to Red
            "ORANGE" -> R.string.alert_level_orange to Orange
            "YELLOW" -> R.string.alert_level_yellow to Yellow
            else -> null
        }
        if (alert != null) {
            TintedIcon(R.drawable.ic_w_warning, ColorProvider(alert.second), 22.dp, ctx.getString(alert.first))
        }
    }
}

@Composable
private fun LineRow(line: Line) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TintedIcon(line.icon, ColorProvider(line.tint), 16.dp)
        Spacer(GlanceModifier.width(8.dp))
        Text(
            line.text,
            style = TextStyle(
                color = if (line.strong) ColorProvider(line.tint) else GlanceTheme.colors.onSurface,
                fontSize = 13.sp,
                fontWeight = if (line.strong) FontWeight.Bold else FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

/** Le righe, già in ordine di importanza: scadenze urgenti e dosi in ritardo prima di tutto. */
private fun lines(ctx: Context, d: WidgetData): List<Line> {
    val out = mutableListOf<Line>()

    d.deadlines.firstOrNull()?.let { first ->
        val days = ChronoUnit.DAYS.between(d.today, first.dueDate).toInt()
        val whenText = when {
            days < -1 -> ctx.resources.getQuantityString(R.plurals.due_overdue_days, -days, -days)
            days == -1 -> ctx.getString(R.string.due_overdue_yesterday)
            days == 0 -> ctx.getString(R.string.due_today)
            days == 1 -> ctx.getString(R.string.due_tomorrow)
            else -> ctx.resources.getQuantityString(R.plurals.due_in_days, days, days)
        }
        val more = if (d.deadlines.size > 1) " " + ctx.getString(R.string.widget_more, d.deadlines.size - 1) else ""
        out += Line(R.drawable.ic_notification, if (days <= 0) Red else Color(0xFF8A4FB8), "${first.title} · $whenText$more", strong = days <= 0)
    }

    if (d.hasMedicines) {
        out += if (d.allDosesTaken) {
            Line(R.drawable.ic_w_check, Green, ctx.getString(R.string.widget_meds_taken))
        } else {
            val dose = d.nextDose!!
            Line(
                R.drawable.ic_notification_medicine,
                if (d.lateDose) Orange else Teal,
                ctx.getString(R.string.widget_next_dose, dose.medicine.name, hhmm(dose.time)),
                strong = d.lateDose,
            )
        }
    }

    if (d.tasksTotal > 0) {
        val done = d.tasksDone == d.tasksTotal
        out += Line(
            R.drawable.ic_w_check,
            if (done) Green else Color(0xFF5B6478),
            if (done) ctx.getString(R.string.tasks_all_done) else ctx.getString(R.string.widget_tasks, d.tasksDone, d.tasksTotal),
        )
    }

    if (d.followsNews && d.newArticles > 0) {
        out += Line(R.drawable.ic_w_news, NewsOrange, ctx.resources.getQuantityString(R.plurals.summary_news, d.newArticles, d.newArticles))
    }

    // Le cose che richiedono attenzione salgono in cima.
    return out.sortedByDescending { it.strong }
}
