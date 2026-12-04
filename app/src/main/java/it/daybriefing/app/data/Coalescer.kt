package it.daybriefing.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Un lavoro chiesto da più posti e fatto una volta sola (consolidamento del codice, capitolo 6): le richieste
 * ravvicinate diventano un solo giro, [waitMs] dopo l'ultima; un giro alla volta. Una richiesta arrivata mentre un
 * giro è in corso ne ottiene un altro dopo (i dati possono essere cambiati a metà): niente giri doppi, niente persi.
 * Lo usa l'aggiornamento dei widget (`WidgetUpdates`); test in `CoalescerTest`.
 */
internal class Coalescer(
    private val scope: CoroutineScope,
    private val waitMs: Long,
    private val work: suspend () -> Unit,
) {
    private val lock = Any()
    private val oneAtATime = Mutex()
    private var waiting: Job? = null
    /** Il giro che coprirà le richieste fatte fin qui e non ancora partito. */
    private var next: CompletableDeferred<Unit>? = null
    private val running = mutableSetOf<CompletableDeferred<Unit>>()

    /** [wait] = 0 per chi guarda già il risultato (il tocco sul widget): il giro parte subito e copre quelli in attesa. */
    fun request(wait: Long = waitMs) {
        synchronized(lock) {
            waiting?.cancel()
            val done = next ?: CompletableDeferred<Unit>().also { next = it }
            waiting = scope.launch {
                delay(wait)
                synchronized(lock) {
                    // Un'altra richiesta arrivata a fine attesa ha già fatto partire lo stesso giro, oppure ha preso il
                    // posto di questa attesa (che è annullata, anche se è arrivata fin qui) e farà lei il giro.
                    if (next !== done || waiting !== coroutineContext.job) return@launch
                    next = null
                    running += done
                    // Da qui il giro non si annulla più: una richiesta nuova aspetta il suo turno, non lo interrompe.
                    waiting = null
                }
                try {
                    oneAtATime.withLock { work() }
                } finally {
                    synchronized(lock) { running -= done }
                    done.complete(Unit)
                }
            }
        }
    }

    /**
     * Aspetta che le richieste fatte fin qui siano eseguite, al massimo [maxMs]: chi deve finire prima che Android
     * fermi l'app (un ricevitore, un lavoro in background) lo chiama alla fine.
     */
    suspend fun settle(maxMs: Long) {
        val pending = synchronized(lock) { listOfNotNull(next) + running }
        if (pending.isEmpty()) return
        withTimeoutOrNull(maxMs) { pending.forEach { it.await() } }
    }
}
