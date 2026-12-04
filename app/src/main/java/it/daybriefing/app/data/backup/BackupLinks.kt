package it.daybriefing.app.data.backup

import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.data.db.SubscriptionEntity
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.model.DeadlineCategory

/**
 * Ogni abbonamento (parte Spese) ha la sua scadenza (parte Scadenze), che si chiama "Nome · importo".
 * Ripristinando solo una delle due parti, o le due da backup diversi, il numero della scadenza collegata può
 * non esistere più o indicare un'altra scadenza: qui si ritrova quella giusta dal titolo (nome e importo, poi
 * solo nome), altrimenti il
 * collegamento si toglie (alla prossima modifica dell'abbonamento ne nasce una nuova).
 * Restituisce solo gli abbonamenti da aggiornare. Quelli eliminati non si toccano: la loro scadenza è stata tolta con
 * loro, e prima si prendevano quella dell'abbonamento attivo con lo stesso nome (revisione, punto 53, 18/11/2026).
 */
fun relinkSubscriptions(
    allSubs: List<SubscriptionEntity>,
    deadlines: List<DeadlineEntity>,
    /** Spese e Scadenze ripristinate insieme dallo stesso file. */
    sameBackup: Boolean = false,
): List<SubscriptionEntity> {
    val subs = allSubs.filter { it.deletedAt == null }
    // Solo scadenze ancora da fare (23/11/2026): una spesa ricorrente finita lascia la sua scadenza completata con lo
    // stesso titolo; ricollegata a una spesa ricorrente attiva, il promemoria non sarebbe più tornato.
    val open = deadlines.filter { it.completedAt == null }
    val candidates = open.filter { it.category == DeadlineCategory.SUBSCRIPTION.name }
    fun DeadlineEntity.belongsTo(s: SubscriptionEntity) = title.startsWith(s.name.trim() + " · ")
    /*
     * Collegata bene: con abbonamenti e scadenze dallo stesso backup ([sameBackup]) basta che la scadenza col numero
     * salvato esista, perché i numeri vengono dallo stesso telefono nello stesso momento; prima una scadenza rinominata
     * in Scadenze («Netflix famiglia») o cambiata di tipo si scollegava a ogni ripristino (revisione, punto 59).
     * Da backup diversi (o una parte sola sopra i dati del telefono) i numeri possono confondersi tra telefoni: vale il
     * nome, anche se la scadenza è stata cambiata di tipo. Accettare anche lì una scadenza di abbonamento senza nome
     * avrebbe potuto collegare una scadenza fatta a mano (es. «Abbonamento»), che poi l'abbonamento riscrive o cancella.
     */
    fun DeadlineEntity.linkedTo(s: SubscriptionEntity) = sameBackup || belongsTo(s)
    val byId = open.associateBy { it.id }
    val taken = mutableSetOf<Long>()
    // Prima quelli ancora collegati bene, così le loro scadenze non vengono date ad altri.
    val (ok, broken) = subs.partition { s -> s.deadlineId?.let { byId[it] }?.linkedTo(s) == true }
    ok.forEach { s -> taken += s.deadlineId!! }
    /*
     * Prima la scadenza con il titolo identico («Nome · importo», come lo scrive `MoneyViewModel.saveSubscription`),
     * per tutti; poi dal solo nome. Due abbonamenti con lo stesso nome e importi diversi, tutti e due scollegati, si
     * prendevano a volte la scadenza l'uno dell'altro e «fatta» registrava l'importo sbagliato (revisione, punto 60).
     */
    val found = mutableMapOf<Long, Long>()
    fun pick(match: (DeadlineEntity, SubscriptionEntity) -> Boolean) = broken.filter { it.id !in found }.forEach { s ->
        candidates.firstOrNull { d -> d.id !in taken && match(d, s) }?.let { d -> found[s.id] = d.id; taken += d.id }
    }
    pick { d, s -> d.title == s.name.trim() + " · " + Currencies.format(s.cents, s.currency) }
    pick { d, s -> d.belongsTo(s) }
    return broken.mapNotNull { s ->
        val id = found[s.id]
        if (id == s.deadlineId) null else s.copy(deadlineId = id)
    }
}
