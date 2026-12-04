package it.daybriefing.app.data

/**
 * Quando un dato salvato in memoria è ancora fresco. Una copia con l'ora di salvataggio nel futuro (l'orologio del
 * telefono è tornato indietro) è vecchia: prima «adesso meno salvataggio» era negativo, quindi sotto la durata, e il
 * meteo restava quello di prima finché l'orologio non tornava all'ora del salvataggio (revisione, punto 65).
 */
object CacheAge {
    fun fresh(savedAt: Long, now: Long, maxAgeMs: Long): Boolean = now >= savedAt && now - savedAt < maxAgeMs
}
