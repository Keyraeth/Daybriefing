package it.daybriefing.app.data.news

import it.daybriefing.app.news.SpeechText
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * La lettura ad alta voce non si ferma dopo le abbreviazioni comuni e le iniziali dei nomi (scelta dell'utente del
 * 26/11/2026, revisione 119), né con la voce del telefono né con le voci naturali.
 */
class SentencesTest {

    private fun both(text: String): List<List<String>> = listOf(SpeechText.sentences(text), NeuralText.chunks(text))

    @Test
    fun abbreviationsDoNotEndTheSentence() {
        val text = "Chiamare Rossi S.p.A. per il preventivo ecc. entro sera. Poi il resto."
        both(text).forEach {
            assertEquals(listOf("Chiamare Rossi S.p.A. per il preventivo ecc. entro sera.", "Poi il resto."), it)
        }
    }

    @Test
    fun commonItalianAndEnglishAbbreviations() {
        listOf(
            "Il dott. Bianchi arriva.",
            "La sig. Verdi chiama.",
            "Frutta, per es. le mele.",
            "Via Roma n. 5 al piano terra.",
            "Il prof. Neri e l'avv. Gialli.",
            "Rossi s.r.l. ha chiuso.",
            "Dr. Smith met Mr. Brown, e.g. at noon etc. today.",
            "Apple Inc. vs. Google.",
        ).forEach { s -> both(s).forEach { assertEquals(s, listOf(s), it) } }
    }

    @Test
    fun initialsDoNotEndTheSentence() {
        val text = "Ha parlato J. R. R. Tolkien. Fine."
        both(text).forEach { assertEquals(listOf("Ha parlato J. R. R. Tolkien.", "Fine."), it) }
    }

    @Test
    fun abbreviationsInsideQuotesOrBrackets() {
        val text = "Mele (ecc. pere) e «S.p.A. Rossi». Fine."
        both(text).forEach { assertEquals(listOf("Mele (ecc. pere) e «S.p.A. Rossi».", "Fine."), it) }
    }

    @Test
    fun ordinaryWordsStillEndTheSentence() {
        val text = "Va tutto bene. Andiamo al mare. That is all. No. Carry on. Ok."
        assertEquals(
            listOf("Va tutto bene.", "Andiamo al mare.", "That is all.", "No.", "Carry on.", "Ok."),
            SpeechText.sentences(text),
        )
        assertEquals(SpeechText.sentences(text), NeuralText.chunks(text))
    }

    @Test
    fun aNewLineAlwaysSplits() {
        both("Rossi S.p.A.\nNuovo paragrafo").forEach { assertEquals(listOf("Rossi S.p.A.", "Nuovo paragrafo"), it) }
    }
}
