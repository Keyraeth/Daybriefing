package it.daybriefing.app.data.tasks

import android.content.Context
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.notifications.NudgeNotifications
import it.daybriefing.app.notifications.TodoAlarms
import it.daybriefing.app.widget.WidgetUpdates
import java.time.LocalDate

/**
 * Le azioni su una cosa da fare che arrivano da più ingressi, in un posto solo (consolidamento del codice, capitolo 6,
 * 24/11/2026). Prima erano scritte tre volte e in modo diverso: in 'Oggi' (`DashboardViewModel.toggleTodo`), nel
 * «Fatta» del promemoria (`TodoAlarmReceiver`, che toglieva la notifica ma lasciava la sveglia) e nel «Fatta» di
 * «Ricordaglielo» (`NudgeNotifications.handleDone`).
 */
object TodoActions {

    /**
     * Segna fatta (o di nuovo da fare) una cosa da fare. [day] è il giorno in cui risulta fatta: nell'app quello della
     * lista che si vede (`container.today`), dalle notifiche l'orologio del momento.
     */
    suspend fun setDone(context: Context, id: Long, done: Boolean, day: LocalDate) {
        val c = (context.applicationContext as DaybriefingApp).container
        c.todos.setDone(id, done, day)
        if (done) {
            // Fatta: il promemoria non suona più (sveglia e notifica già arrivata), e il «Ricordaglielo» arrivato si toglie.
            TodoAlarms.cancel(context, id)
            NudgeNotifications.dismissTodo(context, id)
        } else {
            // Di nuovo da fare: il promemoria torna all'orario scelto (riletta, con lo stato appena salvato).
            c.todos.get(id)?.let { TodoAlarms.schedule(context, it) }
        }
        WidgetUpdates.request(context)
    }
}
