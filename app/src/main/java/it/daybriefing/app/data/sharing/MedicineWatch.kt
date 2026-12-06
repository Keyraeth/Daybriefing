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
 * "Veglia" sulle medicine: se una persona del gruppo che condivide le medicine non segna una dose entro
 * [WatchPrefs.minutes] dall'orario, chi la segue riceve un avviso (uno solo per dose). Gira nel controllo ogni 15 minuti,
 * ma legge il server solo quando serve ([needsRead]).
 */
object MedicineWatch {

    /** Ogni quanto si rilegge comunque il server, per vedere medicine e orari cambiati dall'altra persona. */
    const val REFRESH_MINUTES = 120

    private const val MINUTES_PER_DAY = 24 * 60

    /**
     * Dalle 23:45 si rilegge una volta prima della mezzanotte: una medicina aggiunta dall'altra persona dopo l'ultima
     * lettura, con la dose in serata, altrimenti si scoprirebbe solo il giorno dopo, quando non conta più.
     */
    private const val LAST_CALL = MINUTES_PER_DAY - 15

    /** Dosi di oggi non segnate da almeno [grace] minuti. Quelle a cavallo della mezzanotte non contano (sarebbe domani). */
    fun missed(doses: List<Dose>, now: LocalTime, grace: Int): List<Dose> = doses.filter { d ->
        val limit = d.time.plusMinutes(grace.toLong())
        !d.taken && limit.isAfter(d.time) && !now.isBefore(limit)
    }

    /** Chiave di una dose avvisata (per non ripetere l'avviso). */
    fun key(uid: String, day: LocalDate, d: Dose) = "$uid|${day.toEpochDay()}|${d.medicine.id}|${d.time.hour * 60 + d.time.minute}"

    /**
     * Cosa si sa di una persona seguita dall'ultima lettura dal server: il giorno ([day], in giorni dal 1970), il minuto
     * del giorno della lettura ([readAt]), l'attesa scelta allora ([grace]) e gli orari (minuti del giorno) delle sue dosi
     * di oggi non ancora segnate ([open]). Sul telefono restano solo questi numeri, non i nomi delle medicine.
     */
    data class Plan(val uid: String, val day: Long, val readAt: Int, val grace: Int, val open: List<Int>) {
        fun encode(): String = "$uid|$day|$readAt|$grace|${open.joinToString(",")}"

        companion object {
            fun decode(s: String): Plan? {
                val p = s.split("|")
                if (p.size != 5) return null
                val open = if (p[4].isEmpty()) emptyList() else p[4].split(",").map { it.toIntOrNull() ?: return null }
                return Plan(p[0], p[1].toLongOrNull() ?: return null, p[2].toIntOrNull() ?: return null, p[3].toIntOrNull() ?: return null, open)
            }
        }
    }

    /**
     * Se serve leggere dal server le medicine di una persona: quando di lei non si sa ancora niente di oggi (o con
     * un'attesa diversa), quando una sua dose non segnata arriva all'attesa dopo l'ultima lettura, ogni
     * [REFRESH_MINUTES] e una volta dopo [LAST_CALL]. Prima si leggevano gruppi, profili e medicine a ogni controllo
     * (ogni 15 minuti), e il piano gratuito di Firebase ha un tetto di letture al giorno per tutta l'app.
     */
    fun needsRead(plan: Plan?, today: LocalDate, now: LocalTime, grace: Int): Boolean {
        if (plan == null || plan.day != today.toEpochDay() || plan.grace != grace) return true
        val nowMin = minuteOf(now)
        if (nowMin < plan.readAt || nowMin - plan.readAt >= REFRESH_MINUTES) return true
        if (nowMin >= LAST_CALL && plan.readAt < LAST_CALL) return true
        return plan.open.any { t ->
            val limit = t + grace
            limit < MINUTES_PER_DAY && limit > plan.readAt && limit <= nowMin
        }
    }

    private fun minuteOf(t: LocalTime) = t.hour * 60 + t.minute

    /**
     * Fra le persone da leggere, quelle che di sicuro non mi condividono le medicine: non sono in nessun gruppo, o ci
     * sono con il profilo già arrivato e senza le medicine. Chi ha il profilo non ancora arrivato (nome null: appena
     * aperto l'ascolto, il gruppo arriva prima dei profili) non si può giudicare e si riprova al controllo dopo.
     */
    fun notSharing(due: Set<String>, groups: List<ShareGroup>): Set<String> {
        val others = groups.flatMap { it.others }
        return due.filter { uid ->
            val seen = others.filter { it.uid == uid }
            seen.none { it.name == null } && seen.none { SharedArea.MEDICINES in it.areas }
        }.toSet()
    }

    suspend fun check(context: Context) {
        val c = (context.applicationContext as DaybriefingApp).container
        val prefs = c.sharing.watch.first()
        val today = LocalDate.now()
        val now = LocalTime.now()
        // Sul telefono restano solo i piani di oggi delle persone seguite.
        val stored = c.sharing.watchPlans()
        val plans = stored.mapNotNull(Plan::decode).filter { it.day == today.toEpochDay() && it.uid in prefs.uids }.associateBy { it.uid }
        if (plans.size != stored.size) c.sharing.saveWatchPlans(plans.values.map { it.encode() }.toSet())
        if (prefs.uids.isEmpty()) return
        val due = prefs.uids.filter { needsRead(plans[it], today, now, prefs.minutes) }.toSet()
        if (due.isEmpty()) return
        val groups = c.sharing.loadedGroups() ?: return
        val done = c.sharing.watchNotified(today)
        // La stessa persona può essere in due gruppi: basta controllarla una volta.
        val followed = groups.flatMap { g -> g.others.filter { it.uid in due && SharedArea.MEDICINES in it.areas }.map { g.id to it } }
            .distinctBy { it.second.uid }
        val fresh = mutableMapOf<String, Plan>()
        followed.forEach { (gid, m) ->
            runLogged("Veglia medicine non riuscita") {
                val payload = c.sharing.fetchArea(gid, m.uid, SharedArea.MEDICINES)
                val doses = payload?.let { PeerTodayMath.compute(mapOf(SharedArea.MEDICINES to it), today, now).doses }.orEmpty()
                missed(doses, now, prefs.minutes).filter { key(m.uid, today, it) !in done }.forEach { d ->
                    MedicineWatchNotifications.show(context, m.name ?: "?", d)
                    c.sharing.markWatchNotified(key(m.uid, today, d))
                }
                fresh[m.uid] = Plan(m.uid, today.toEpochDay(), minuteOf(now), prefs.minutes, doses.filterNot { it.taken }.map { minuteOf(it.time) })
            }
        }
        // Chi non condivide più le medicine (o non è più in un gruppo) aspetta la lettura successiva come gli altri;
        // una lettura non riuscita o un profilo non ancora arrivato invece si riprovano al controllo dopo.
        notSharing(due, groups).forEach { uid ->
            fresh[uid] = Plan(uid, today.toEpochDay(), minuteOf(now), prefs.minutes, emptyList())
        }
        val keep = plans.filterKeys { it in prefs.uids && it !in fresh } + fresh
        c.sharing.saveWatchPlans(keep.values.map { it.encode() }.toSet())
    }
}
