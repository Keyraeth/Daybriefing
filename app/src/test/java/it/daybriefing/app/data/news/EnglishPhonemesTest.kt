package it.daybriefing.app.data.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Pronuncia dell'inglese per la voce naturale Alba (inglese britannico, 26/11/2026): parole dal dizionario CMUdict
 * (pronuncia americana, portata a quella britannica che la voce ha imparato da espeak), le altre con regole semplici.
 */
class EnglishPhonemesTest {

    private val dict by lazy { File("src/main/assets/speech/cmudict.txt").inputStream().use { PronunciationDictionary.load(it) } }

    private fun check(text: String, expected: String) = assertEquals(text, expected, EnglishPhonemes.phonemes(text, dict))
    private fun words(text: String, expected: String) = assertEquals(text, expected, EnglishPhonemes.normalize(text))

    @Test
    fun dictionaryLookup() {
        assertEquals("HH AH0 L OW1", dict.lookup("hello"))
        assertEquals("HH AH0 L OW1", dict.lookup("Hello"))
        // La prima e l'ultima parola del file, una prima della prima e una dopo l'ultima.
        assertEquals("B AW1 T", dict.lookup("'bout"))
        assertEquals("Z IH0 W IH1 K IY0", dict.lookup("zywicki"))
        assertNull(dict.lookup("''"))
        assertNull(dict.lookup("zzzzzz"))
        assertNull(dict.lookup("zorblatquix"))
        assertNull(dict.lookup(""))
    }

    @Test
    fun britishVowels() {
        check("hello", "həlˈəʊ")
        check("the weather in London", "ðə wˈɛðə ɪn lˈʌndən")
        check("car", "kˈɑː")
        check("very", "vˈɛɹi")
        check("hair", "hˈɛə")
        check("near", "nˈɪə")
        check("dog", "dˈɒɡ")
        check("thought", "θˈɔːt")
        check("hot", "hˈɒt")
        check("father", "fˈɑːðə")
        check("memory", "mˈɛməɹi")
        check("bird", "bˈɜːd")
    }

    @Test
    fun sentencesKeepTheirPauses() {
        check("Good evening! Today is Wednesday.", "ɡˈʊd ˈiːvnɪŋ! tədˈeɪ ˈɪz wˈɛnzdi.")
    }

    @Test
    fun numbers() {
        words("25", "twenty five")
        words("101", "one hundred and one")
        words("1,500", "one thousand five hundred")
        words("2026", "two thousand and twenty six")
        words("12.5", "twelve point five")
        words("3,000,000", "three million")
        words("November 25th", "November twenty fifth")
        words("the 1st and 2nd", "the first and second")
        words("1234567890123", "one two three four five six seven eight nine zero one two three")
    }

    @Test
    fun timesAndSymbols() {
        words("at 16:00", "at sixteen hundred")
        words("at 16:30", "at sixteen thirty")
        words("8:05", "eight oh five")
        words("4:30 PM", "four thirty PM")
        words("43°", "forty three degrees")
        words("12°C", "twelve degrees")
        words("30%", "thirty percent")
        words("£5", "five pounds")
        words("$1", "one dollar")
        words("€20", "twenty euros")
        words("Tom & Jerry", "Tom and Jerry")
    }

    /** Sigle in maiuscolo che il dizionario non conosce: lettera per lettera (quelle che conosce, come le conosce). */
    @Test
    fun unknownAcronymsAreSpelled() {
        check("XQZ", "ˈɛks kjˈuː zˈɛd")
        check("PM", "pˈiːˈɛm")
    }

    /** Parole che il dizionario non conosce: regole semplici, accento sulla prima vocale. */
    @Test
    fun unknownWordsAreGuessed() {
        check("zorblat", "zˈɔːblæt")
        check("daybriefing", "dˈeɪbɹiːfɪŋ")
        check("Daybriefing's", "dˈeɪbɹiːfɪŋz")
    }

    @Test
    fun emptyAndPunctuationOnly() {
        check("", "")
        check("...", "")
        check("“Hello”", "həlˈəʊ")
    }
}
