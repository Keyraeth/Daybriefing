package it.daybriefing.app.notifications

/** Perché si riprogrammano sveglie e lavori: le differenze tra i casi sono in [reschedulePlan]. */
enum class RescheduleCause {
    /** Ogni avvio del processo dell'app (anche quello fatto partire da una sveglia o dal riavvio del telefono). */
    APP_START,
    /** Telefono riacceso: le sveglie di sistema sono perse, i lavori di WorkManager no. */
    PHONE_RESTART,
    /** Permesso «sveglie e promemoria» dato o tolto: le sveglie vanno rifatte, esatte o no ([MedicineAlarms.canBeExact]). */
    EXACT_ALARMS_PERMISSION,
    /** Ora o fuso del telefono cambiati: le sveglie sono istanti fissi calcolati con l'orologio di prima. */
    CLOCK_CHANGED,
    /** Ripristino di un backup: dati e impostazioni nuovi. */
    RESTORE,
}

/** Cosa fare dei lavori giornalieri all'orario scelto (avvisi delle scadenze e «Buongiorno»). */
enum class DailyWork {
    /** Programmati se attivi, tenendo il lavoro che c'è già (`scheduleDaily` con reschedule = false). */
    KEEP_EXISTING,
    /** Non si toccano: WorkManager li tiene dopo un riavvio. */
    UNTOUCHED,
    /** Riallineati all'orario scelto sul nuovo orologio, mai un giro subito (`DailyTime.realignOnClockChange`). */
    REALIGN,
    /** Rifatti o spenti secondo le impostazioni appena ripristinate. */
    FROM_SETTINGS,
}

/**
 * Le differenze volute tra i casi (consolidamento del codice, capitolo 6, 24/11/2026; test `ReschedulePlanTest`).
 * Le sveglie di sistema (medicine, cose da fare, note, umore, prodotti prioritari) si rifanno sempre.
 *
 * @property notifyMissedNotes un promemoria di una nota già passato senza sveglia (telefono spento a quell'ora) avvisa
 *   in ritardo; dopo un ripristino delle Note si toglie senza avvisare (scelte dell'utente del 18/11/2026).
 * @property parcels le spedizioni hanno solo un lavoro di WorkManager, che resta dopo un riavvio e con l'ora cambiata:
 *   si rifà all'avvio dell'app e dopo un ripristino (spedizioni nuove).
 */
internal data class ReschedulePlan(val notifyMissedNotes: Boolean, val parcels: Boolean, val daily: DailyWork)

internal fun reschedulePlan(cause: RescheduleCause, notesRestored: Boolean = false): ReschedulePlan = when (cause) {
    RescheduleCause.APP_START -> ReschedulePlan(notifyMissedNotes = true, parcels = true, daily = DailyWork.KEEP_EXISTING)
    RescheduleCause.PHONE_RESTART, RescheduleCause.EXACT_ALARMS_PERMISSION ->
        ReschedulePlan(notifyMissedNotes = true, parcels = false, daily = DailyWork.UNTOUCHED)
    RescheduleCause.CLOCK_CHANGED -> ReschedulePlan(notifyMissedNotes = true, parcels = false, daily = DailyWork.REALIGN)
    RescheduleCause.RESTORE -> ReschedulePlan(notifyMissedNotes = !notesRestored, parcels = true, daily = DailyWork.FROM_SETTINGS)
}
