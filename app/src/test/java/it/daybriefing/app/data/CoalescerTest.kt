package it.daybriefing.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aggiornamento dei widget da un posto solo (consolidamento, capitolo 6): richieste ravvicinate da 'Oggi', dalle Spese,
 * dalle Note, da una notifica o dal widget diventano un solo giro; chi deve finire prima che Android fermi l'app
 * (ricevitori, lavori in background) aspetta con [Coalescer.settle] che il giro sia fatto.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CoalescerTest {

    @Test
    fun closeRequestsBecomeOneRunAfterTheLast() = runTest {
        var runs = 0
        val c = Coalescer(backgroundScope, 1_000) { runs++ }
        c.request()
        advanceTimeBy(600)
        c.request()
        advanceTimeBy(600)
        c.request()
        advanceTimeBy(999)
        runCurrent()
        assertEquals(0, runs)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, runs)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, runs)
    }

    @Test
    fun requestWithoutWaitRunsAtOnceAndCoversThePendingOne() = runTest {
        var runs = 0
        val c = Coalescer(backgroundScope, 1_000) { runs++ }
        c.request()
        advanceTimeBy(300)
        // «Presa» toccato sul widget: chi lo tocca guarda il widget, niente attesa.
        c.request(wait = 0)
        runCurrent()
        assertEquals(1, runs)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, runs)
    }

    @Test
    fun requestsFarApartRunEachTime() = runTest {
        var runs = 0
        val c = Coalescer(backgroundScope, 1_000) { runs++ }
        c.request()
        advanceTimeBy(1_500)
        c.request()
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(2, runs)
    }

    @Test
    fun settleWaitsForThePendingRun() = runTest {
        var runs = 0
        val c = Coalescer(backgroundScope, 1_000) { runs++ }
        c.request()
        val waiting = async { c.settle(5_000); runs }
        runCurrent()
        assertFalse(waiting.isCompleted)
        advanceTimeBy(1_001)
        runCurrent()
        assertTrue(waiting.isCompleted)
        assertEquals(1, waiting.await())
    }

    @Test
    fun settleWithNothingRequestedReturnsAtOnce() = runTest {
        val c = Coalescer(backgroundScope, 1_000) { }
        val waiting = async { c.settle(5_000) }
        runCurrent()
        assertTrue(waiting.isCompleted)
    }

    @Test
    fun requestDuringARunGetsItsOwnRunAfterIt() = runTest {
        val gate = CompletableDeferred<Unit>()
        var started = 0
        var finished = 0
        val c = Coalescer(backgroundScope, 1_000) {
            started++
            if (started == 1) gate.await()
            finished++
        }
        c.request()
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(1, started)
        // Dati cambiati mentre il primo giro scrive: serve un altro giro, non va perso.
        c.request()
        val waiting = async { c.settle(10_000) }
        advanceTimeBy(1_001)
        runCurrent()
        // Un giro alla volta: il secondo aspetta la fine del primo.
        assertEquals(1, started)
        assertFalse(waiting.isCompleted)
        gate.complete(Unit)
        runCurrent()
        assertEquals(2, finished)
        assertTrue(waiting.isCompleted)
    }

    @Test
    fun settleGivesUpAfterItsLimit() = runTest {
        val never = CompletableDeferred<Unit>()
        val c = Coalescer(backgroundScope, 1_000) { never.await() }
        c.request()
        val waiting = async { c.settle(5_000) }
        advanceTimeBy(4_999)
        runCurrent()
        assertFalse(waiting.isCompleted)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(waiting.isCompleted)
    }
}
