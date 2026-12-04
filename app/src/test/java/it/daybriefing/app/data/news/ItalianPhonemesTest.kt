package it.daybriefing.app.data.news

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regole di pronuncia dell'italiano per le voci naturali (tappa 5 della lettura ad alta voce, 26/11/2026): senza
 * espeak-ng (GPL) il testo va trasformato in fonemi da noi. I risultati attesi delle frasi «di prova» sono quelli del
 * prototipo della prova tecnica (`tools/prova-voci/regole_it.py`), le cui frasi lette dalla voce Paola si capivano
 * come quelle di espeak (riconoscitore vocale, 26/11/2026). Le correzioni fatte dopo il prototipo hanno i loro test.
 */
class ItalianPhonemesTest {

    private fun check(text: String, expected: String) = assertEquals(text, expected, ItalianPhonemes.phonemes(text))

    @Test
    fun sentencesOfThePrototype() {
        check("Buongiorno! Oggi è martedì 25 novembre.", "bʊondʒˈorno! ˈodʒːɪ ˈɛ martedˈi ventitʃˈinkwe novˈembre.")
        check(
            "A Milano adesso ci sono 12 gradi, tra 8 e 14 durante la giornata.",
            "a milˈano adˈesso tʃɪ sˈono dˈoditʃɪ ɡrˈadɪ, tra ˈotːo e kwatːˈorditʃɪ dʊrˈante la dʒornˈata.",
        )
        check("Dalle 16 arriva la pioggia: meglio prendere l'ombrello.", "dalle sˈeditʃɪ arɾˈiva la pjˈodʒːa: mˈeʎo prendˈere lombrˈello.")
        check(
            "Domani scade: bollo auto. Oggi Marco compie 40 anni: ricordati di fare gli auguri.",
            "domˈanɪ skˈade: bˈollo ˈaʊto. ˈodʒːɪ mˈarko kˈompje kwarˈanta ˈannɪ: rikordˈatɪ dɪ fˈare ʎɪ aʊɡˈurɪ.",
        )
        check(
            "Stasera alle 20 c'è una medicina da prendere. Da fare oggi: chiamare Luca alle 15 e comprare il pane.",
            "stazˈera alle vˈentɪ tʃˈɛ ʊna meditʃˈina da prendˈere. da fˈare ˈodʒːɪ: kjamˈare lˈuka alle kwˈinditʃɪ e komprˈare il pˈane.",
        )
        check(
            "Per finire, 3 notizie nuove. La prima: il governo approva la manovra, sciopero dei treni venerdì.",
            "per finˈire, trˈe notˈitsje nʊˈove. la prˈima: il ɡovˈerno apːrˈova la manˈovra, ʃopˈero deɪ trˈenɪ venerdˈi.",
        )
        check(
            "La macchina del telefono è rimasta nel garage, perché nessuno sapeva quale chiave usare.",
            "la makːˈina del telefˈono ˈɛ rimˈasta nel ɡarˈadʒe, perkˈe nessˈuno sapˈeva kwˈale kjˈave ʊzˈare.",
        )
    }

    @Test
    fun lettersAndGroups() {
        check("Il cuoco guida piano sulla strada bagnata verso Bologna.", "il kʊˈoko ɡwˈida pjˈano sʊlla strˈada baɲˈata vˈerso bolˈoɲa.")
        check("Ghiaccio, ghepardo, cielo, giugno, aiuola, euro, pausa, poi.", "ɡjˈatʃːo, ɡepˈardo, tʃˈelo, dʒˈuɲo, ajʊˈola, ˈeʊro, pˈaʊza, pˈoɪ.")
        check("Città, perché, così, più, già, però, caffè, tè.", "tʃitːˈa, perkˈe, kozˈi, pjˈu, dʒˈa, perˈɔ, kaffˈɛ, tˈɛ.")
        check(
            "Lo zaino, la pizza, il jazz, uno yogurt, la xilofono, un kiwi, il web.",
            "lo tsˈajno, la pˈitsːa, il jˈatsː, ʊno iˈoɡʊrt, la ksilofˈono, ʊn kˈiwɪ, il wˈeb.",
        )
        check("Rosa, casa, sbaglio, smettere, sveglia, svenire, slitta, snello, spesa.", "rˈoza, kˈaza, zbˈaʎo, zmetːˈere, zvˈeʎa, zvenˈire, zlˈitːa, znˈello, spˈeza.")
        check("Quanto costa? Ventitré euro.", "kwˈanto kˈosta? ventitrˈe ˈeʊro.")
    }

    @Test
    fun numbersOfThePrototype() {
        check(
            "Nel 1999 c'erano 2026 persone e 999 cani; 1000 gatti, 3000 topi e 128 uccelli.",
            "nel millenovetʃentonovantanˈove tʃerˈano dʊemilaventˈizeɪ persˈone e novetʃentonovantanˈove kˈanɪ; mˈille ɡˈatːɪ, tremˈila tˈopɪ e tʃentoventˈotːo ʊtʃːˈellɪ.",
        )
    }

    /** Correzione dopo il prototipo: una «i» all'inizio prima di una vocale non è muta (prima «ieri» diventava «eri»). */
    @Test
    fun initialIBeforeAVowelIsKept() {
        check("ieri", "jˈerɪ")
        check("iena", "jˈena")
    }

    /**
     * Correzione dopo il prototipo: le parole di due vocali vicine che cominciano con i o u («zia», «mio», «due», «tuo»,
     * «cui») hanno l'accento sulla prima (prima «zia» si leggeva «zià» e «due» «duè»). Non vale per «qua», «qui», «già»,
     * «ciao» e simili, dove la i o la u non si sentono da sole.
     */
    @Test
    fun twoVowelWordsStressTheFirst() {
        check("zia", "tsˈia")
        check("mio", "mˈio")
        check("due", "dˈue")
        check("tuo", "tˈuo")
        check("cui", "kˈuɪ")
        check("io", "ˈio")
        check("qua", "kwˈa")
        check("poi", "pˈoɪ")
        check("sei", "sˈeɪ")
    }

    private fun words(text: String, expected: String) = assertEquals(text, expected, ItalianPhonemes.normalize(text))

    /** Il prototipo leggeva cifra per cifra i numeri da 10 000 in su: ora fino ai miliardi. */
    @Test
    fun bigNumbers() {
        words("25000", "venticinquemila")
        words("21000", "ventunomila")
        words("1000000", "un milione")
        words("3000000", "tre milioni")
        words("2500000", "due milioni cinquecentomila")
        words("1000000000", "un miliardo")
        words("1234567890123", "uno due tre quattro cinque sei sette otto nove zero uno due tre")
        check("2500000", "dˈue miljˈonɪ tʃinkwetʃentomˈila")
        check("1000000", "ʊn miljˈone")
    }

    @Test
    fun thousandsDecimalsAndTimes() {
        words("1.500 euro", "millecinquecento euro")
        words("12,5 gradi", "dodici virgola cinque gradi")
        words("alle 20:30", "alle venti e trenta")
        words("alle 16:00", "alle sedici")
        words("8:05", "otto e cinque")
        check("1.500 euro", "milletʃinkwetʃˈento ˈeʊro")
        check("12,5 gradi", "dˈoditʃɪ virɡˈola tʃˈinkwe ɡrˈadɪ")
        check("alle 20:30", "alle vˈentɪ e trˈenta")
    }

    @Test
    fun symbols() {
        words("Il 30% in più", "il trenta per cento in più")
        words("costa 5 €", "costa cinque euro")
        words("costa €5", "costa cinque euro")
        words("12°C", "dodici gradi")
        words("Tom & Jerry", "tom e jerry")
        check("Il 30% in più", "il trˈenta per tʃˈento in pjˈu")
        check("12°C", "dˈoditʃɪ ɡrˈadɪ")
    }

    /** Lettere di altre lingue: si leggono come la lettera senza segni (prima la parola si spezzava). */
    @Test
    fun foreignLetters() {
        check("Müller", "mˈuller")
        check("España", "espˈana")
        check("Straße", "strˈasse")
    }

    @Test
    fun emptyAndPunctuationOnly() {
        check("", "")
        check("...", "")
        check("«Ciao»", "tʃˈao")
    }
}
