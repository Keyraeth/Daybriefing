package it.daybriefing.app.data.news

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * File che il motore delle voci naturali (sherpa-onnx) vuole accanto a una voce Piper scaricata: l'elenco dei simboli
 * e i dati dentro il modello. I valori attesi sono quelli con cui la voce Paola ha funzionato nella prova tecnica del
 * 26/11/2026 (`tools/prova-voci/`).
 */
class PiperVoiceFilesTest {

    private fun resource(name: String) = javaClass.classLoader!!.getResource("piper/$name")!!.readText()

    private val paola by lazy { PiperVoiceFiles.parse(resource("it_IT-paola-medium.onnx.json")) }
    private val riccardo by lazy { PiperVoiceFiles.parse(resource("it_IT-riccardo-x_low.onnx.json")) }
    private val alba by lazy { PiperVoiceFiles.parse(resource("en_GB-alba-medium.onnx.json")) }

    /** Elenco dei simboli di Paola: uguale, byte per byte, a quello della prova (gruppi di vocali sui codici privati). */
    @Test
    fun tokensOfPaolaAreThoseOfTheTrial() {
        assertEquals(resource("it_IT-paola-medium.tokens.txt"), paola.tokens)
    }

    @Test
    fun voiceSettingsComeFromTheJson() {
        assertEquals(22050, paola.sampleRate)
        assertEquals(1, paola.speakers)
        assertEquals("Italian", paola.language)
        assertEquals("it", paola.espeakVoice)
        assertEquals(0.5f, paola.noiseScale)
        assertEquals(0.333f, paola.noiseW)
        assertEquals(1f, paola.lengthScale)
        assertEquals(16000, riccardo.sampleRate)
        assertEquals(0.667f, riccardo.noiseScale)
        assertEquals(0.8f, riccardo.noiseW)
    }

    /** Le voci vecchie (Riccardo) non hanno gruppi di vocali: nessun codice privato nell'elenco. */
    @Test
    fun oldVoicesHaveNoClusters() {
        val lines = riccardo.tokens.split('\n').filter { it.isNotEmpty() }
        assertEquals(130, lines.size)
        assertTrue(lines.none { it.codePointAt(0) in 0xE000..0xE004 })
        assertTrue(riccardo.tokens.endsWith("\n") && "\r" !in riccardo.tokens)
    }

    /** Dati che sherpa-onnx legge dentro il modello: gli stessi 128 byte aggiunti in coda alla Paola della prova. */
    @Test
    fun metadataOfPaolaAreThoseOfTheTrial() {
        val expected = ("72120a0a6d6f64656c5f7479706512047669747372100a07636f6d6d656e741205706970657272130a086c616e677561676512074974616c69616e720b0a05766f69636512026974720f0a0a6861735f65737065616b120131720f0a0a6e5f737065616b65727312013172140a0b73616d706c655f7261746512053232303530")
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(expected, PiperVoiceFiles.metadata(paola))
    }

    /** I gruppi di vocali diventano un simbolo solo, se la voce li conosce; i simboli che non conosce si tolgono. */
    @Test
    fun codepointsMergeClusters() {
        val known = PiperVoiceFiles.knownSymbols(paola.tokens)
        assertArrayEquals(intArrayOf('ˈ'.code, 0xE001, 't'.code, 'o'.code), PiperVoiceFiles.codepoints("ˈaʊto", known))
        assertArrayEquals(intArrayOf('s'.code, 'ˈ'.code, 0xE002), PiperVoiceFiles.codepoints("sˈeɪ", known))
        assertArrayEquals(intArrayOf('p'.code, 'ˈ'.code, 'o'.code, 'ɪ'.code), PiperVoiceFiles.codepoints("pˈoɪ", known))
        assertArrayEquals(intArrayOf('a'.code), PiperVoiceFiles.codepoints("a☃", known))
        val old = PiperVoiceFiles.knownSymbols(riccardo.tokens)
        assertArrayEquals(intArrayOf('ˈ'.code, 'a'.code, 'ʊ'.code, 't'.code, 'o'.code), PiperVoiceFiles.codepoints("ˈaʊto", old))
    }

    /** Ogni fonema che il convertitore italiano scrive è un simbolo conosciuto dalle due voci italiane. */
    @Test
    fun italianPhonemesAreKnownByBothVoices() {
        val text = "Buongiorno! Gli gnocchi della zia, la sciarpa gialla, 12,5 gradi alle 20:30; perché sì, caffè e tè."
        val phonemes = ItalianPhonemes.phonemes(text)
        for (voice in listOf(paola, riccardo)) {
            val known = PiperVoiceFiles.knownSymbols(voice.tokens)
            val unknown = phonemes.codePoints().toArray().filter { it !in known }.map { String(Character.toChars(it)) }
            assertEquals(emptyList<String>(), unknown)
        }
    }

    /** Ogni fonema che il convertitore inglese scrive è un simbolo conosciuto da Alba (gruppi di vocali compresi). */
    @Test
    fun englishPhonemesAreKnownByAlba() {
        val dict = java.io.File("src/main/assets/speech/cmudict.txt").inputStream().use { PronunciationDictionary.load(it) }
        val text = "Good morning! It's Wednesday, 26th November: 12°C in London, rain from 4:30 PM. " +
            "The XQZ meeting is near the car park; buy bread, milk and orange juice. Daybriefing's thought: enjoy!"
        val phonemes = EnglishPhonemes.phonemes(text, dict)
        val known = PiperVoiceFiles.knownSymbols(alba.tokens)
        // I gruppi di vocali sui codici privati, come fa `codepoints`: poi ogni simbolo dev'essere conosciuto.
        val merged = PiperVoiceFiles.CLUSTERS.foldIndexed(phonemes) { i, t, c -> t.replace(c, String(Character.toChars(0xE000 + i))) }
        val unknown = merged.codePoints().toArray().filter { it !in known }.map { String(Character.toChars(it)) }
        assertEquals(emptyList<String>(), unknown)
        assertEquals("en-gb-x-rp", alba.espeakVoice)
        assertEquals(22050, alba.sampleRate)
    }
}
