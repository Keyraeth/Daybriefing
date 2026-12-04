package it.daybriefing.app.data.sharing

import android.content.Context
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.DaybriefingApp
import it.daybriefing.app.model.Dose
import it.daybriefing.app.notifications.MedicineWatchNotifications
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime

/**
 * "Veglia" sulle medicine (per tutti dal 02/12/2026, prima Premium): se una persona del gruppo che condivide le medicine non segna una dose entro
 * [WatchPrefs.minutes] dall'orario, chi la segue riceve un avviso (uno solo per dose). Gira nel controllo ogni 15 minuti.
 */
object MedicineWatch {

    /** Dosi di oggi non segnate da almeno [grace] minuti. Quelle a cavallo della mezzanotte non contano (sarebbe domani). */
    fun missed(doses: List<Dose>, now: LocalTime, grace: Int): List<Dose> = doses.filter { d ->
        val limit = d.time.plusMinutes(grace.toLong())
        !d.taken && limit.isAfter(d.time) && !now.isBefore(limit)
    }

    /** Chiave di una dose avvisata (per non ripetere l'avviso). */
    fun key(uid: String, day: LocalDate, d: Dose) = "$uid|${day.toEpochDay()}|${d.medicine.id}|${d.time.hour * 60 + d.time.minute}"

    suspend fun check(context: Context) {
        val c = (context.applicationContext as DaybriefingApp).container
        val prefs = c.sharing.watch.first()
        if (prefs.uids.isEmpty()) return
        val groups = c.sharing.loadedGroups() ?: return
        val today = LocalDate.now()
        val now = LocalTime.now()
        val done = c.sharing.watchNotified(today)
        // La stessa persona può essere in due gruppi: basta controllarla una volta.
        val followed = groups.flatMap { g -> g.others.filter { it.uid in prefs.uids && SharedArea.MEDICINES in it.areas }.map { g.id to it } }
            .distinctBy { it.second.uid }
        followed.forEach { (gid, m) ->
            runLogged("Veglia medicine non riuscita") {
                val payload = c.sharing.fetchArea(gid, m.uid, SharedArea.MEDICINES) ?: return@runLogged
                val doses = PeerTodayMath.compute(mapOf(SharedArea.MEDICINES to payload), today, now).doses
                missed(doses, now, prefs.minutes).filter { key(m.uid, today, it) !in done }.forEach { d ->
                    MedicineWatchNotifications.show(context, m.name ?: "?", d)
                    c.sharing.markWatchNotified(key(m.uid, today, d))
                }
            }
        }
    }
}
