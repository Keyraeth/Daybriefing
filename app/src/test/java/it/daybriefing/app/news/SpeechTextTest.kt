package it.daybriefing.app.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Il testo letto ad alta voce va alla sintesi vocale una frase per volta: la pausa ferma la voce e «riprendi»
 * ricomincia dalla frase interrotta (la sintesi vocale di Android non sa fermarsi a metà).
 */
class SpeechTextTest {

    @Test
    fun eachSentenceIsAPiece() {
        assertEquals(listOf("Ciao.", "Come stai?", "Bene!"), SpeechText.sentences("Ciao. Come stai? Bene!"))
    }

    @Test
    fun newLinesSeparateAndEmptyPartsAreDropped() {
        assertEquals(listOf("Titolo", "Primo paragrafo.", "Secondo…", "Fine"), SpeechText.sentences("  Titolo\n\nPrimo paragrafo. Secondo… \n Fine \n"))
        assertEquals(emptyList<String>(), SpeechText.sentences(" \n "))
    }

    @Test
    fun nothingIsLost() {
        val sentence = "Questa è una frase di prova abbastanza lunga."
        val text = List(200) { sentence }.joinToString(" ")
        val parts = SpeechText.sentences(text)
        assertEquals(200, parts.size)
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    @Test
    fun aHugeSentenceWithoutStopsIsSplitAnyway() {
        val parts = SpeechText.sentences("a".repeat(1200), max = 500)
        assertEquals(listOf(500, 500, 200), parts.map { it.length })
        assertTrue(SpeechText.sentences("b".repeat(9000)).all { it.length <= 3500 })
    }
}
