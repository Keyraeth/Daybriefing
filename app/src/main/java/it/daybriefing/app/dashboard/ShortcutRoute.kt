package it.daybriefing.app.dashboard

import it.daybriefing.app.MainActivity

/**
 * Cosa apre 'Oggi' per un'azione `it.daybriefing.app.shortcut.<x>` (scorciatoie dell'icona, widget sulla Home,
 * pulsanti rapidi della tendina, notifiche). Logica pura, provata da `ShortcutActionsTest`: fino al capitolo 8 del
 * consolidamento lo smistamento era scritto dentro `DashboardScreen` e il test poteva solo leggerne il sorgente. Le
 * azioni sono nomi salvati fuori dall'app (scorciatoie già sulla Home, notifiche già mostrate): mai rinominarle.
 */
internal sealed interface ShortcutTarget {
    /** «medicine», «deadline», «task»: pannello della cosa nuova. */
    data object NewMedicine : ShortcutTarget
    data object NewDeadline : ShortcutTarget
    data object NewTask : ShortcutTarget
    /** «mood»: pannello dell'umore. */
    data object Mood : ShortcutTarget
    /** «history»: Storico dosi. */
    data object MedicineHistory : ShortcutTarget
    /** «money»: scheda Spese sui movimenti (avvisi del budget, pulsanti rapidi). */
    data object Money : ShortcutTarget
    /** «deadlines», «notes»: la scheda. */
    data object Deadlines : ShortcutTarget
    data object Notes : ShortcutTarget
    /** «expense»: scheda Spese con la spesa nuova aperta (pulsante rapido «Nuova spesa»). */
    data object NewExpense : ShortcutTarget
    /** «newnote»: nota nuova aperta nella scheda Note (pulsante rapido «Nuova nota»). */
    data object NewNote : ShortcutTarget
    /** «backup»: dal promemoria del backup si sceglie subito dove salvare il file. */
    data object Backup : ShortcutTarget
    /** «note:<id>»: dal promemoria di una nota o dal widget, quella nota. */
    data class Note(val id: Long) : ShortcutTarget
    /** «parcel:<id>»: dall'avviso di una spedizione, la spedizione nella scheda Spese. */
    data class Parcel(val id: Long) : ShortcutTarget
    /** «today»: dal lettore nella tendina mentre legge il riepilogo, la scheda 'Oggi'. */
    data object Today : ShortcutTarget
    /**
     * «article:<link>»: dal lettore nella tendina mentre legge una notizia, quella notizia aperta. Non chiude subito i
     * pannelli (`changesTab` falso): lo fa 'Oggi' solo dopo aver ritrovato la notizia, così la notizia già aperta non si
     * chiude e riapre (perdendo il punto) e, se non si ritrova, resta tutto com'era (revisore, 27/11/2026).
     */
    data class Article(val link: String) : ShortcutTarget
}

/**
 * [changesTab]: l'azione porta in un'altra scheda, quindi prima si chiudono i pannelli da guardare
 * (`closeViewPanels`; senza «expense» la spesa nuova si apriva sotto le Impostazioni, collaudo giro 12). Vale anche
 * quando il numero dopo «note:» o «parcel:» non si legge e [target] è null, come prima.
 */
internal data class ShortcutRoute(val changesTab: Boolean, val target: ShortcutTarget?)

/** Smistamento di [action] (con o senza il prefisso `MainActivity.SHORTCUT_PREFIX`); azione sconosciuta = niente. */
internal fun shortcutRoute(action: String): ShortcutRoute {
    val a = action.removePrefix(MainActivity.SHORTCUT_PREFIX)
    val changesTab = a in setOf("money", "deadlines", "notes", "newnote", "expense", "today") ||
        a.startsWith("note:") || a.startsWith("parcel:")
    val target = when (a) {
        "medicine" -> ShortcutTarget.NewMedicine
        "deadline" -> ShortcutTarget.NewDeadline
        "task" -> ShortcutTarget.NewTask
        "mood" -> ShortcutTarget.Mood
        "history" -> ShortcutTarget.MedicineHistory
        "money" -> ShortcutTarget.Money
        "deadlines" -> ShortcutTarget.Deadlines
        "notes" -> ShortcutTarget.Notes
        "expense" -> ShortcutTarget.NewExpense
        "newnote" -> ShortcutTarget.NewNote
        "backup" -> ShortcutTarget.Backup
        "today" -> ShortcutTarget.Today
        else -> when {
            a.startsWith("note:") -> a.removePrefix("note:").toLongOrNull()?.let { ShortcutTarget.Note(it) }
            a.startsWith("parcel:") -> a.removePrefix("parcel:").toLongOrNull()?.let { ShortcutTarget.Parcel(it) }
            a.startsWith("article:") -> a.removePrefix("article:").takeIf { it.isNotEmpty() }?.let { ShortcutTarget.Article(it) }
            else -> null
        }
    }
    return ShortcutRoute(changesTab, target)
}

/**
 * Azione del tocco sul lettore nella tendina, dalla chiave della lettura ([it.daybriefing.app.news.ReadAloudStatus]:
 * «summary», «news:<link>»): il riepilogo porta a 'Oggi', una notizia a quella notizia (richiesta dell'utente, giro 14,
 * test 8.6, 27/11/2026). Chiave sconosciuta o nessuna lettura = null, l'app si apre e basta (come prima).
 */
internal fun readAloudShortcut(key: String?): String? = when {
    key == "summary" -> "today"
    key != null && key.startsWith("news:") && key.length > "news:".length -> "article:" + key.removePrefix("news:")
    else -> null
}
