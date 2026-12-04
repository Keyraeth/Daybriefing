package it.daybriefing.app.widget

import android.content.Context
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.data.settings.WeatherSnapshot
import it.daybriefing.app.model.Deadline
import it.daybriefing.app.model.Dose
import it.daybriefing.app.ordering.Urgency
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate
import java.time.LocalTime

/** Tutto ciò che il widget mostra. */
data class WidgetData(
    /** Null se non c'è meteo, o se è di un altro giorno (pioggia e allerte non sarebbero più valide). */
    val weather: WeatherSnapshot?,
    val deadlines: List<Deadline>,
    val nextDose: Dose?,
    val lateDose: Boolean,
    val hasMedicines: Boolean,
    val allDosesTaken: Boolean,
    val tasksDone: Int,
    val tasksTotal: Int,
    val newArticles: Int,
    val followsNews: Boolean,
    val today: LocalDate,
    val fahrenheit: Boolean = false,
) {
    companion object {
        /**
         * Dati sempre aggiornati: il widget osserva direttamente database e impostazioni,
         * così una modifica (anche da una notifica) compare subito senza dover riaprire l'app.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun flow(context: Context): Flow<WidgetData> =
            // Il giorno da `WidgetUpdates.day`, non letto una volta sola: con la sessione di Glance ancora aperta un
            // cambio di data lasciava il widget sul giorno prima (revisione, punto 64).
            WidgetUpdates.day.flatMapLatest { today -> flowOn(context, today) }

        /** Prima lettura di un widget che si apre: con la data riletta dall'orologio. */
        suspend fun load(context: Context): WidgetData {
            WidgetUpdates.refreshDay()
            return flow(context).first()
        }

        private fun flowOn(context: Context, today: LocalDate): Flow<WidgetData> {
            val c = (context.applicationContext as DaybriefingApp).container
            // Abitudini e cose da fare di oggi insieme, come il riepilogo di 'Oggi': prima si contavano solo le
            // abitudini e il widget diceva «Tutto fatto» con cose da fare ancora aperte (collaudo 22.1).
            val checks = combine(c.tasks.tasksOn(today), c.todos.on(today)) { tasks, todos ->
                val dated = todos.filterNot { it.undated }
                (tasks.count { it.done } + dated.count { it.done }) to (tasks.size + dated.size)
            }
            val day = combine(
                c.medicines.dosesOn(today),
                checks,
                c.deadlines.active,
            ) { doses, tasks, deadlines -> Triple(doses, tasks, deadlines) }
            val extra = combine(
                c.settings.weatherSnapshotFlow,
                c.news.unreadCountFlow,
                c.news.sources,
            ) { weather, unread, sources -> Triple(weather, unread, sources.isNotEmpty()) }
            return combine(day, extra, c.settings.appearance) { (doses, tasks, deadlines), (weather, unread, follows), look ->
                build(today, doses, tasks, deadlines, weather, unread, follows).copy(fahrenheit = look.tempUnit.isFahrenheit())
            }
        }

        private fun build(
            today: LocalDate,
            doses: List<Dose>,
            tasks: Pair<Int, Int>,
            deadlines: List<Deadline>,
            weather: WeatherSnapshot?,
            unread: Int,
            follows: Boolean,
        ): WidgetData {
            val pending = doses.filterNot { it.taken }
            val now = LocalTime.now()
            return WidgetData(
                weather = weather?.takeIf { it.epochDay == today.toEpochDay() },
                deadlines = Urgency.visibleDeadlines(deadlines, today),
                nextDose = pending.firstOrNull(),
                lateDose = pending.any { it.isLate(now) },
                hasMedicines = doses.isNotEmpty(),
                allDosesTaken = doses.isNotEmpty() && pending.isEmpty(),
                tasksDone = tasks.first,
                tasksTotal = tasks.second,
                newArticles = unread,
                followsNews = follows,
                today = today,
            )
        }
    }
}
