package it.daybriefing.app.data.backup

import it.daybriefing.app.model.enumOrNull

/**
 * Parti del backup che l'utente può scegliere di esportare. I nomi finiscono nel file (campo `parts`):
 * non rinominarli. [health] = dati di salute (medicine, umore, ciclo): esclusi se l'utente non li sceglie.
 */
enum class BackupPart(val health: Boolean = false) {
    WEATHER, DEADLINES, BIRTHDAYS, TASKS,
    MEDICINES(health = true), MOOD(health = true), CYCLE(health = true),
    MONEY, NOTES, NEWS, THEMES, SETTINGS,
    /** Storico delle notizie aperte: voce a parte, l'utente sceglie se metterlo nel file. */
    NEWS_HISTORY,
    /** Liste della spesa con lo storico e le foto degli articoli. */
    SHOPPING,
    /** Diete, alimenti salvati e ricette. */
    DIETS,
    /** Carte fedeltà con le loro foto. */
    LOYALTY;

    companion object {
        /** Backup completo (automatico, su Drive, dal promemoria): tutto, la salute solo se richiesta. */
        fun full(includeHealth: Boolean): Set<BackupPart> = entries.filter { !it.health || includeHealth }.toSet()

        /**
         * Tabelle del database di ogni parte: al ripristino si svuotano solo quelle delle parti presenti nel file,
         * il resto dei dati sul telefono non si tocca.
         */
        fun tables(p: BackupPart): List<String> = when (p) {
            WEATHER, THEMES, SETTINGS -> emptyList()
            DEADLINES -> listOf("deadlines", "deadline_done")
            BIRTHDAYS -> listOf("birthdays")
            TASKS -> listOf("tasks", "task_completions", "todos")
            MEDICINES -> listOf("medicines", "medicine_intakes")
            MOOD -> listOf("moods")
            CYCLE -> listOf("periods")
            MONEY -> listOf("expenses", "expense_categories", "money_budgets", "money_subscriptions", "price_items", "price_points", "parcels")
            NOTES -> listOf("notes", "note_folders", "note_categories")
            NEWS -> listOf("news_sources", "news_items", "saved_articles")
            NEWS_HISTORY -> listOf("news_history")
            SHOPPING -> listOf("shopping_lists", "shopping_items")
            // Le ricette (01/12/2026) stanno con le diete: i pasti le usano.
            DIETS -> listOf("diets", "diet_items", "foods", "recipes", "recipe_ingredients", "diet_recipes")
            LOYALTY -> listOf("loyalty_cards")
        }

        /** Le parti come testo ("WEATHER,NOTES"): descrizione dei file su Drive. */
        fun encode(parts: Set<BackupPart>): String = entries.filter { it in parts }.joinToString(",") { it.name }

        /** Il contrario di [encode]; nomi sconosciuti (parti future) ignorati. */
        fun decode(text: String?): Set<BackupPart> =
            text.orEmpty().split(',').mapNotNull { enumOrNull<BackupPart>(it.trim()) }.toSet()
    }
}

/**
 * Le parti contenute nel file (nomi sconosciuti, di parti future, ignorati). Un file senza `parts` non contiene niente:
 * erano i backup delle versioni di prova, fatti prima che si scegliessero le parti, e la lettura li rifiuta
 * ([BackupWithoutPartsException], scelta dell'utente del 24/11/2026).
 */
fun BackupFile.includedParts(): Set<BackupPart> =
    parts.orEmpty().mapNotNull { name -> enumOrNull<BackupPart>(name) }.toSet()
