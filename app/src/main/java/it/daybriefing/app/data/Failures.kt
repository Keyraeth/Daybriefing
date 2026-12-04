package it.daybriefing.app.data

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

// ---------------- Errori: un modo solo (consolidamento del codice, capitolo 3, 24/11/2026) ----------------

/**
 * Registro degli errori dell'app: tutte le righe con l'etichetta [TAG] (`adb logcat -s Daybriefing`), una frase
 * in italiano che dice cosa non è riuscito («Spedizione non aggiornata»), poi l'errore.
 */
internal object Failures {
    const val TAG = "Daybriefing"

    /** Dove va la riga: il registro di Android nell'app; i test la raccolgono (`FailuresTest`). */
    @Volatile internal var sink: (String, Throwable?) -> Unit = { line, e -> Log.w(TAG, line, e) }

    /**
     * Scrive che [what] non è riuscito. [onlyType]: dati di salute (umore, ciclo, medicine) e testi letti da fuori
     * che possono contenerli: solo il tipo di errore, mai il suo testo né la traccia, che possono riportare il
     * contenuto (scelta di privacy). I testi delle notifiche delle banche non vanno mai nel registro (regola di privacy).
     */
    fun log(what: String, e: Throwable, onlyType: Boolean = false) {
        if (onlyType) sink("$what: ${e.javaClass.simpleName}", null) else sink(what, e)
    }
}

/**
 * Come `runCatching`, ma un errore finisce sempre nel registro ([Failures.log]) e l'annullamento di una coroutine
 * passa: la coroutine si ferma lì, senza scambiarlo per un errore (prima «Aggiornamento non riuscito» o «Resoconto
 * non riuscito» finti, e il codice dopo continuava). Il risultato si usa come quello di `runCatching`
 * (`getOrNull`, `isSuccess`, `onSuccess`…).
 *
 * Non serve dove l'errore è un caso normale e previsto (un numero scritto male, una data che non si legge): lì
 * `runCatching` con il suo ripiego va bene. Dopo un lavoro lungo che può finire con un errore diverso
 * dall'annullamento anche quando è annullato (una lettura di rete interrotta), resta `ensureActive()`.
 */
internal inline fun <T> runLogged(what: String, onlyType: Boolean = false, block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Failures.log(what, e, onlyType)
        Result.failure(e)
    }
