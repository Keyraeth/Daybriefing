package it.daybriefing.app.data.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pezzi brevi per le voci naturali: uno si genera mentre il precedente suona. */
class NeuralTextTest {

    @Test
    fun sentencesAreSplitAfterStrongPunctuation() {
        assertEquals(
            listOf("Buongiorno!", "Oggi è martedì.", "Da fare:", "chiamare Luca;", "comprare il pane…", "Fine"),
            NeuralText.chunks("Buongiorno! Oggi è martedì. Da fare: chiamare Luca; comprare il pane… Fine"),
        )
    }

    @Test
    fun newLinesSplitToo() {
        assertEquals(listOf("Titolo", "Testo dell'articolo."), NeuralText.chunks("Titolo\n\nTesto dell'articolo."))
    }

    /** Numeri con il punto o i due punti senza spazio dopo («12.5», «20:30») restano interi. */
    @Test
    fun numbersAreNotSplit() {
        assertEquals(listOf("Alle 20:30 ci sono 12.5 gradi."), NeuralText.chunks("Alle 20:30 ci sono 12.5 gradi."))
    }

    @Test
    fun longSentencesBreakAfterACommaOrASpace() {
        val long = (1..40).joinToString(", ") { "parola$it" }
        val chunks = NeuralText.chunks(long, max = 60)
        assertTrue(chunks.all { it.length <= 60 })
        assertTrue(chunks.dropLast(1).all { it.endsWith(",") })
        assertEquals(long, chunks.joinToString(" "))
        val noCommas = (1..40).joinToString(" ") { "parola$it" }
        val pieces = NeuralText.chunks(noCommas, max = 60)
        assertTrue(pieces.all { it.length <= 60 })
        assertEquals(noCommas, pieces.joinToString(" "))
    }

    @Test
    fun aWordLongerThanTheLimitIsCut() {
        assertEquals(listOf("a".repeat(10), "a".repeat(10), "aaaaa"), NeuralText.chunks("a".repeat(25), max = 10))
    }

    @Test
    fun emptyText() {
        assertEquals(emptyList<String>(), NeuralText.chunks("  \n "))
    }
}
