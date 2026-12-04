package it.daybriefing.app.news

import it.daybriefing.app.data.settings.ReadingPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Voce e velocità della lettura ad alta voce (tappa 3, 25/11/2026): la lingua della voce è quella del testo (revisione,
 * punto 110), l'elenco mostra solo le voci senza internet, numerate per motore.
 */
class SpeechVoicesTest {

    @Test
    fun voiceLanguageFollowsTheTextNotThePhone() {
        // Telefono in tedesco, app in inglese: prima la voce era tedesca.
        assertEquals(Locale.ENGLISH, SpeechVoices.locale("en", Locale.GERMANY))
        // Stessa lingua: si tiene il paese del telefono (inglese britannico, italiano svizzero).
        assertEquals(Locale.UK, SpeechVoices.locale("en", Locale.UK))
        assertEquals(Locale("it", "CH"), SpeechVoices.locale("it", Locale("it", "CH")))
        assertEquals(Locale.ITALIAN, SpeechVoices.locale("it", Locale.FRANCE))
    }

    @Test
    fun chosenVoiceAndSpeed() {
        val prefs = ReadingPrefs(speechVoice = "com.google.android.tts|it-it-x-itd-local", speechRate = 130)
        assertEquals(SpeechVoice("com.google.android.tts", "it-it-x-itd-local", 1.3f), SpeechVoice.of(prefs))
        // «Voce del telefono» con una velocità scelta.
        assertEquals(SpeechVoice(null, null, 0.8f), SpeechVoice.of(ReadingPrefs(speechRate = 80)))
        // Cursore mai toccato: resta la velocità del telefono (rate null).
        assertNull(SpeechVoice.of(ReadingPrefs(speechVoice = "g|v")).rate)
    }

    @Test
    fun chosenVoiceUsedOnlyForTextInItsLanguage() {
        // Stessa regola per l'elenco e per la lettura: una voce italiana non legge una notizia tedesca.
        val italian = voice("g", "it-a", Locale.ITALY)
        assertTrue(SpeechVoices.usable(italian, "it"))
        assertFalse(SpeechVoices.usable(italian, "de"))
        assertFalse(SpeechVoices.usable(voice("g", "it-n", Locale.ITALY, offline = false), "it"))
        assertFalse(SpeechVoices.usable(voice("g", "it-m", Locale.ITALY, installed = false), "it"))
    }

    @Test
    fun brokenSavedVoiceIsThePhoneVoice() {
        assertEquals(SpeechVoice(), SpeechVoice.of(ReadingPrefs(speechVoice = "senza-separatore")))
        assertEquals(SpeechVoice(), SpeechVoice.of(ReadingPrefs(speechVoice = "|")))
    }

    private fun voice(engine: String, name: String, locale: Locale, quality: Int = 300, offline: Boolean = true, installed: Boolean = true) =
        VoiceInfo(engine, engine.uppercase(), name, locale, quality, offline, installed)

    @Test
    fun onlyInstalledOfflineVoicesOfTheLanguage() {
        val groups = SpeechVoices.groups(
            listOf(
                voice("g", "it-b", Locale.ITALY),
                voice("g", "it-a", Locale.ITALY),
                voice("g", "it-net", Locale.ITALY, offline = false),
                voice("g", "it-missing", Locale.ITALY, installed = false),
                voice("g", "en-a", Locale.UK),
            ),
            language = "it",
            display = Locale.ITALIAN,
        )
        assertEquals(1, groups.size)
        // Numerate in ordine di nome, così «Voce 1» resta la stessa.
        assertEquals(listOf("g|it-a", "g|it-b"), groups[0].voices.map { it.key })
        assertEquals(listOf(1, 2), groups[0].voices.map { it.number })
        assertTrue(groups[0].voices.all { it.country == null })
    }

    @Test
    fun numbersRestartForEachEngineAndEnginesWithoutVoicesDisappear() {
        val groups = SpeechVoices.groups(
            listOf(voice("b", "x", Locale.ITALY), voice("a", "y", Locale.ITALY), voice("c", "z", Locale.US)),
            language = "it",
            display = Locale.ITALIAN,
        )
        assertEquals(listOf("A", "B"), groups.map { it.label })
        assertEquals(listOf(1, 1), groups.map { it.voices.single().number })
    }

    @Test
    fun countryShownOnlyWhenThereAreMoreCountries() {
        val groups = SpeechVoices.groups(
            listOf(voice("g", "us", Locale.US), voice("g", "uk", Locale.UK)),
            language = "en",
            display = Locale.ITALIAN,
        )
        val countries = groups[0].voices.map { it.country }
        assertEquals(2, countries.filterNotNull().size)
        assertTrue(countries.contains(Locale.UK.getDisplayCountry(Locale.ITALIAN)))
    }

    @Test
    fun moreNaturalOnlyWhenBetterThanTheOthers() {
        val same = SpeechVoices.groups(listOf(voice("g", "a", Locale.ITALY, 400), voice("g", "b", Locale.ITALY, 400)), "it", Locale.ITALIAN)
        assertTrue(same[0].voices.none { it.natural })
        val mixed = SpeechVoices.groups(listOf(voice("g", "a", Locale.ITALY, 300), voice("g", "b", Locale.ITALY, 500)), "it", Locale.ITALIAN)
        assertFalse(mixed[0].voices[0].natural)
        assertTrue(mixed[0].voices[1].natural)
    }

    @Test
    fun keyRoundTrip() {
        val key = SpeechVoices.key("com.example.tts", "voce-1")
        assertEquals("com.example.tts" to "voce-1", SpeechVoices.parse(key))
        assertNull(SpeechVoices.parse(null))
    }
}
