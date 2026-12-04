package it.daybriefing.app.ordering

import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.enumOrNull

/**
 * Come l'utente vuole ordinare le sezioni (impostazione):
 * - [DYNAMIC]: predefinito, per gravità/urgenza (pesata con [OrderSettings.weights]).
 * - [FIXED_DEFAULT]: mai riordinare, così l'utente trova sempre le cose nello stesso punto.
 * - [MANUAL]: ordine fisso scelto dall'utente.
 */
enum class OrderMode { DYNAMIC, FIXED_DEFAULT, MANUAL }

data class OrderSettings(
    val mode: OrderMode = OrderMode.DYNAMIC,
    val manualOrder: List<SectionType> = SectionOrdering.DEFAULT_ORDER,
    /**
     * Priorità personalizzata per sezione (1.0 = normale). Ad esempio 2.0 sulle medicine
     * le fa salire prima, pur restando dinamiche.
     */
    val weights: Map<SectionType, Float> = emptyMap(),
    /**
     * In modalità dinamica il meteo resta sempre il primo e le altre sezioni seguono l'urgenza (scelta dell'utente del
     * 30/11/2026: «così l'utente può abituarsi ad avere almeno il meteo sempre nello stesso posto»). Acceso all'inizio.
     */
    val weatherOnTop: Boolean = true,
)

/** Priorità scelta dall'utente per una sezione, in modalità dinamica. */
enum class SectionPriority(val weight: Float) { LOW(0.6f), NORMAL(1f), HIGH(1.6f) }

fun OrderSettings.priorityOf(type: SectionType): SectionPriority =
    SectionPriority.entries.firstOrNull { it.weight == (weights[type] ?: 1f) } ?: SectionPriority.NORMAL

/** Dà una priorità a una sezione. Sul meteo spegne anche [OrderSettings.weatherOnTop]: torna a seguire l'urgenza. */
fun OrderSettings.withPriority(type: SectionType, p: SectionPriority): OrderSettings = copy(
    weights = weights + (type to p.weight),
    weatherOnTop = weatherOnTop && type != SectionType.WEATHER,
)

/** Sposta una sezione di una posizione nell'ordine manuale (-1 = su, +1 = giù). */
fun OrderSettings.move(type: SectionType, delta: Int): OrderSettings {
    val list = (manualOrder + SectionOrdering.DEFAULT_ORDER).distinct().toMutableList()
    val from = list.indexOf(type)
    val to = (from + delta).coerceIn(0, list.lastIndex)
    if (from == to) return this
    list.removeAt(from)
    list.add(to, type)
    return copy(manualOrder = list)
}

/** Conversione in testo per salvarle nelle impostazioni (DataStore). */
object OrderSettingsCodec {
    fun encodeOrder(list: List<SectionType>): String = list.joinToString(",") { it.name }

    fun decodeOrder(s: String?): List<SectionType> {
        val parsed = s.orEmpty().split(',').mapNotNull { n -> enumOrNull<SectionType>(n.trim()) }
        // Le sezioni nuove (aggiunte in versioni future) finiscono in fondo, nell'ordine predefinito.
        return (parsed + SectionOrdering.DEFAULT_ORDER).distinct()
    }

    fun encodeWeights(w: Map<SectionType, Float>): String = w.entries.joinToString(",") { "${it.key.name}:${it.value}" }

    fun decodeWeights(s: String?): Map<SectionType, Float> =
        s.orEmpty().split(',').mapNotNull { pair ->
            val (name, value) = pair.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val type = enumOrNull<SectionType>(name.trim()) ?: return@mapNotNull null
            val weight = value.trim().toFloatOrNull()?.coerceIn(0.1f, 5f) ?: return@mapNotNull null
            type to weight
        }.toMap()
}

/** Stato di una sezione visibile: urgenza 0..100 e se è "completata" per oggi. */
data class SectionStatus(val type: SectionType, val urgency: Int, val completed: Boolean)

object SectionOrdering {

    /**
     * Ordine predefinito delle sezioni («Ordine fisso», punto di partenza dell'ordine manuale, spareggio dell'ordine
     * per urgenza). Elenco scritto, non l'ordine dell'enum (i cui valori nuovi vanno in fondo perché i nomi sono
     * salvati): una sezione nuova va qui nel posto scelto dall'utente. `DefaultOrderTest` controlla che ci siano tutte.
     * Dal 30/11/2026 (approvato dall'utente) prima le cose della giornata, poi il resto.
     */
    val DEFAULT_ORDER: List<SectionType> = listOf(
        SectionType.WEATHER, SectionType.MEDICINES, SectionType.TASKS, SectionType.DEADLINES, SectionType.PARCELS,
        SectionType.SHOPPING, SectionType.DIET, SectionType.CYCLE, SectionType.MOOD, SectionType.NEWS,
        SectionType.PRICES,
    )

    fun order(statuses: List<SectionStatus>, settings: OrderSettings): List<SectionType> {
        val visible = statuses.map { it.type }.toSet()
        return when (settings.mode) {
            OrderMode.FIXED_DEFAULT -> DEFAULT_ORDER.filter { it in visible }
            // Le sezioni non presenti nell'ordine manuale (es. nuove) finiscono in fondo.
            OrderMode.MANUAL -> (settings.manualOrder + DEFAULT_ORDER).distinct().filter { it in visible }
            OrderMode.DYNAMIC -> statuses
                .sortedWith(
                    // «Meteo sempre in cima» prima di tutto, anche delle sezioni completate.
                    compareByDescending<SectionStatus> { settings.weatherOnTop && it.type == SectionType.WEATHER }
                        .thenBy { it.completed }
                        .thenByDescending { it.urgency * (settings.weights[it.type] ?: 1f) }
                        .thenBy { DEFAULT_ORDER.indexOf(it.type) },
                )
                .map { it.type }
        }
    }
}
