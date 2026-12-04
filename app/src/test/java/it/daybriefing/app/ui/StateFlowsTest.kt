package it.daybriefing.app.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Fotografia del consolidamento (capitolo 1, 24/11/2026): molti ViewModel espongono lo stato con
 * [stateWhileSubscribed] (non tutti: `DashboardViewModel` no). Il comportamento di oggi: valore iniziale finché il flusso non parte, flusso attivo finché
 * qualcuno osserva più 5 secondi (una rotazione non lo fa ripartire), poi fermo. Prova il tempo con
 * `kotlinx-coroutines-test` (tempo virtuale, nessuna attesa vera).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StateFlowsTest {

    @Test fun startsWithTheInitialValueAndFollowsTheSourceWhileObserved() = runTest {
        val source = MutableStateFlow(1)
        val state = source.map { it * 10 }.stateWhileSubscribed(backgroundScope, initial = -1)
        assertEquals(-1, state.value)

        val seen = mutableListOf<Int>()
        val watcher = launch { state.collect { seen += it } }
        runCurrent()
        source.value = 2
        runCurrent()
        assertEquals(listOf(-1, 10, 20), seen)
        watcher.cancel()
    }

    @Test fun keepsRunningFiveSecondsAfterTheLastObserverThenStops() = runTest {
        var starts = 0
        var running = false
        val source = MutableStateFlow(1)
        val state = source.onStart { starts++; running = true }.onCompletion { running = false }
            .stateWhileSubscribed(backgroundScope, initial = 0)

        val first = launch { state.collect {} }
        runCurrent()
        assertEquals(1, starts)
        first.cancel()
        runCurrent()

        // Entro 5 secondi (es. una rotazione dello schermo) il flusso resta attivo e non riparte.
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(true, running)
        val second = launch { state.collect {} }
        runCurrent()
        assertEquals(1, starts)
        second.cancel()
        runCurrent()

        // Dopo 5 secondi senza nessuno si ferma; tiene l'ultimo valore e riparte al prossimo osservatore.
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(false, running)
        assertEquals(1, state.value)
        val third = launch { state.collect {} }
        runCurrent()
        assertEquals(2, starts)
        third.cancel()
    }
}
