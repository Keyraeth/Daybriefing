package it.daybriefing.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * Modo unico per «prova, e se va male scrivi nel registro» (consolidamento, capitolo 3, 24/11/2026): un errore vero
 * non sparisce mai in silenzio, l'annullamento di una coroutine non diventa mai un errore. Le righe del registro si
 * raccolgono qui al posto di `android.util.Log`, che nei test non c'è.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FailuresTest {
    private val lines = mutableListOf<Pair<String, Throwable?>>()
    private lateinit var saved: (String, Throwable?) -> Unit

    @Before fun catchTheLog() {
        saved = Failures.sink
        Failures.sink = { line, e -> lines += line to e }
    }

    @After fun restoreTheLog() { Failures.sink = saved }

    @Test fun successGivesTheValueAndWritesNothing() {
        val r = runLogged("Prova") { 42 }
        assertEquals(42, r.getOrNull())
        assertTrue(lines.isEmpty())
    }

    @Test fun anErrorIsWrittenWithWhatFailedAndTheError() {
        val boom = IOException("rete assente")
        val r = runLogged("Spedizione non aggiornata") { throw boom }
        assertSame(boom, r.exceptionOrNull())
        assertEquals(listOf("Spedizione non aggiornata" to boom), lines)
    }

    @Test fun healthDataWritesOnlyTheTypeOfError() {
        // Il testo dell'errore può contenere dati di salute (nome di una medicina, una nota): non va nel registro.
        val r = runLogged("Resoconto del ciclo non scritto", onlyType = true) { throw IOException("Nota: mal di testa") }
        assertTrue(r.isFailure)
        assertEquals(listOf("Resoconto del ciclo non scritto: IOException" to null), lines)
    }

    @Test fun errorsOfTheVirtualMachineAreTakenLikeRunCatching() {
        // Come `runCatching` (che sostituisce): anche un `Error`, es. memoria esaurita leggendo un file enorme.
        val r = runLogged("File non letto") { throw OutOfMemoryError("troppo grande") }
        assertTrue(r.exceptionOrNull() is OutOfMemoryError)
        assertEquals(1, lines.size)
    }

    @Test fun cancellationPassesThroughAndIsNotAnError() {
        try {
            runLogged("Prova") { throw CancellationException("chiusa") }
            fail("l'annullamento doveva passare")
        } catch (_: CancellationException) {
        }
        assertTrue(lines.isEmpty())
    }

    @Test fun aCancelledCoroutineStopsWithoutWritingAnErrorOrGoingOn() = runTest {
        // Il caso vero: la schermata (o il ViewModel) si chiude mentre il lavoro aspetta la rete. Con `runCatching`
        // l'annullamento diventava «non riuscito» e il codice dopo continuava (stato scritto, messaggio mostrato).
        val never = CompletableDeferred<Int>()
        var after = false
        val job = launch {
            runLogged("Prezzo non aggiornato") { never.await() }
            after = true
        }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
        assertFalse(after)
        assertTrue(lines.isEmpty())
    }

    @Test fun aValueOrNullForTheCommonCase() {
        assertNull(runLogged("Prova") { error("no") }.getOrNull())
        assertEquals(1, lines.size)
    }
}
