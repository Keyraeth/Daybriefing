package it.daybriefing.app.data.news

import java.text.Normalizer
import java.util.Locale

/**
 * Testo italiano → fonemi nello stile di espeak-ng, quello con cui sono state addestrate le voci Piper (voci naturali,
 * tappa 5 della lettura ad alta voce, 26/11/2026). Serve perché sherpa-onnx dalla 2.0 non contiene più espeak-ng
 * (licenza GPL): le voci vogliono i fonemi già pronti.
 *
 * Sono regole dell'ortografia, senza dizionario: accento sulla penultima salvo accento scritto (e salvo le parole dei
 * numeri e quelle di due vocali come «zia», «due»). Limiti noti: l'accento delle sdrucciole («macchina», «telefono»)
 * e le e/o aperte o chiuse, che espeak conosce e queste regole no. È il prototipo della prova tecnica
 * (`tools/prova-voci/regole_it.py`) portato riga per riga, più le correzioni con i loro test (`ItalianPhonemesTest`).
 */
object ItalianPhonemes {
    private const val VOW = "aeiouàèéìíòóùú"
    private const val ITALIAN_ACCENTS = "àèéìíòóùú"
    private val ACC = mapOf('à' to 'a', 'è' to 'ɛ', 'é' to 'e', 'ì' to 'i', 'í' to 'i', 'ò' to 'ɔ', 'ó' to 'o', 'ù' to 'u', 'ú' to 'u')

    /** Parole senza accento proprio: si appoggiano alla vicina. */
    private val CLITICS = (
        "il lo la i gli le un uno una di a da in con su per tra fra e o ma se che non mi ti si ci vi ne del della dello " +
            "dei degli delle al alla allo ai agli alle dal dalla dallo dai dagli dalle nel nella nello nei negli nelle sul " +
            "sulla sullo sui sugli sulle col"
        ).split(' ').toSet()

    private val UNITS = listOf(
        "zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci",
        "undici", "dodici", "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto", "diciannove",
    )
    private val TENS = listOf("", "", "venti", "trenta", "quaranta", "cinquanta", "sessanta", "settanta", "ottanta", "novanta")

    /** Parole dei numeri con l'accento non sulla penultima: posizione della vocale accentata contando dalla fine. */
    private val NUM_STRESS = mapOf("undici" to 3, "dodici" to 3, "tredici" to 3, "quattordici" to 3, "quindici" to 3, "sedici" to 3)

    /** Fonemi del testo: parole separate da spazi, con la punteggiatura che fa le pause (. , : ; ! ?). */
    fun phonemes(text: String): String {
        val chunks = mutableListOf<String>()
        for (m in PHRASE.findAll(normalize(text))) {
            val words = WORD.findAll(m.groupValues[1]).map { it.value }.toList()
            if (words.isEmpty()) continue
            chunks += words.joinToString(" ") { wordPhonemes(it) } + m.groupValues[2]
        }
        return chunks.joinToString(" ")
    }

    private val PHRASE = Regex("([^.,:;!?]+)([.,:;!?]?)")
    private val WORD = Regex("[a-zàèéìíòóùú]+")

    /** Il testo in minuscolo con numeri e simboli in lettere («12,5%» → «dodici virgola cinque per cento»). */
    fun normalize(text: String): String {
        var t = foldForeign(text.lowercase(Locale.ROOT).replace('’', '\''))
        // Separatore delle migliaia: «1.500» → «1500».
        t = THOUSANDS.replace(t) { it.value.replace(".", "") }
        // Ore: «20:30» → «20 e 30», «16:00» → «16».
        t = TIME.replace(t) { m ->
            val minutes = m.groupValues[2].toInt()
            if (minutes == 0) m.groupValues[1] else "${m.groupValues[1]} e $minutes"
        }
        t = DECIMAL.replace(t) { "${it.groupValues[1]} virgola ${it.groupValues[2]}" }
        t = EURO_BEFORE.replace(t) { "${it.groupValues[1]} euro" }
        t = t.replace("€", " euro ").replace("%", " per cento").replace(DEGREES, " gradi").replace("&", " e ")
        t = DIGITS.replace(t) { numberWords(it.value) }
        // «l'ombrello» → «lombrello», «c'è» → «cè».
        t = ELISION.replace(t) { it.groupValues[1] + it.groupValues[2] }
        return SPACES.replace(t, " ").trim()
    }

    private val THOUSANDS = Regex("\\b\\d{1,3}(?:\\.\\d{3})+\\b")
    private val TIME = Regex("\\b(\\d{1,2}):(\\d{2})\\b")
    private val DECIMAL = Regex("(\\d+),(\\d+)")
    private val EURO_BEFORE = Regex("€\\s?(\\d+)")
    private val DEGREES = Regex("\\s?°c?")
    private val DIGITS = Regex("\\d+")
    private val ELISION = Regex("([\\p{L}\\p{N}])'([\\p{L}\\p{N}])")
    private val SPACES = Regex("\\s+")

    /** Lettere di altre lingue come la lettera senza segni («ü» → «u»), salvo le vocali accentate italiane. */
    private fun foldForeign(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            when {
                c in ITALIAN_ACCENTS || c.code < 128 -> out.append(c)
                c == 'ß' -> out.append("ss")
                c == 'æ' -> out.append("ae")
                c == 'œ' -> out.append("oe")
                c == 'ø' -> out.append('o')
                else -> out.append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD).replace(MARKS, ""))
            }
        }
        return out.toString()
    }

    private val MARKS = Regex("\\p{M}+")

    private fun numberWords(digits: String): String {
        val n = digits.trimStart('0').ifEmpty { "0" }
        // Oltre i miliardi (codici, numeri di telefono): cifra per cifra.
        if (n.length > 12) return digits.map { UNITS[it - '0'] }.joinToString(" ")
        return numberWords(n.toLong())
    }

    private fun numberWords(n: Long): String = when {
        n < 20 -> UNITS[n.toInt()]
        n < 100 -> {
            val t = (n / 10).toInt()
            val u = (n % 10).toInt()
            var w = TENS[t]
            if (u == 1 || u == 8) w = w.dropLast(1)
            if (u == 0) w else w + (if (u == 3) "tré" else UNITS[u])
        }
        n < 1000 -> {
            val h = (n / 100).toInt()
            val r = n % 100
            var w = if (h == 1) "cento" else UNITS[h] + "cento"
            if (r == 0L) {
                w
            } else {
                val rest = numberWords(r)
                // «centottanta»
                if (rest.startsWith("o")) w = w.dropLast(1)
                w + rest
            }
        }
        n < 1_000_000 -> {
            val k = n / 1000
            val r = n % 1000
            val w = if (k == 1L) "mille" else numberWords(k) + "mila"
            if (r == 0L) w else w + numberWords(r)
        }
        n < 1_000_000_000 -> big(n, 1_000_000, "un milione", "milioni")
        else -> big(n, 1_000_000_000, "un miliardo", "miliardi")
    }

    private fun big(n: Long, unit: Long, one: String, many: String): String {
        val k = n / unit
        val r = n % unit
        val w = if (k == 1L) one else numberWords(k) + " " + many
        return if (r == 0L) w else w + " " + numberWords(r)
    }

    private fun isVowel(c: Char?) = c != null && c in VOW

    private fun isGlide(w: String, i: Int): Boolean {
        val ch = w[i]
        val nxt = w.getOrNull(i + 1)
        val prv = w.getOrNull(i - 1)
        // qu, gu, u + vocale; i + vocale (pioggia, chiave; ci/gi/gli + vocale: la i non si sente)
        if ((ch == 'u' || ch == 'i') && isVowel(nxt)) return true
        // dei, auto: i o u dopo una vocale, in fondo o prima di una consonante
        if ((ch == 'i' || ch == 'u') && isVowel(prv) && nxt == null) return true
        if ((ch == 'i' || ch == 'u') && prv != null && prv in "aeoàèéòó" && nxt != null && !isVowel(nxt)) return true
        return false
    }

    /**
     * Parola di due vocali vicine che comincia con i o u («zia», «mio», «due», «tuo», «cui»): l'accento va sulla
     * prima, che si sente piena. Non per «qua», «qui» (qu, gu) né «cio», «gia» (ci, gi), dove i e u non si sentono.
     */
    private fun twoVowelStress(w: String): Int {
        // Un accento scritto decide da solo («più», «può»).
        if (w.any { it in ACC }) return -1
        val vowels = w.indices.filter { w[it] in VOW }
        if (vowels.size != 2 || vowels[1] != vowels[0] + 1) return -1
        val first = vowels[0]
        val prv = w.getOrNull(first - 1)
        return when (w[first]) {
            'i' -> if (prv != null && prv in "cg") -1 else first
            'u' -> if (prv != null && prv in "qg") -1 else first
            else -> -1
        }
    }

    private fun stressIndex(word: String): Int {
        val accented = word.indexOfFirst { it in ACC }
        if (accented >= 0) return accented
        val nuclei = word.indices.filter { word[it] in VOW && !isGlide(word, it) }
        if (nuclei.isEmpty()) return -1
        val fromEnd = minOf(NUM_STRESS[word] ?: 2, nuclei.size)
        return nuclei[nuclei.size - fromEnd]
    }

    private fun wordPhonemes(word: String): String {
        val w = word.lowercase(Locale.ROOT)
        val n = w.length
        val clitic = w in CLITICS
        val full = if (clitic) -1 else twoVowelStress(w)
        var st = when {
            clitic -> -1
            full >= 0 -> full
            else -> stressIndex(w)
        }
        if (!clitic && st < 0 && w.count { it in VOW } == 1) st = w.indexOfFirst { it in VOW }
        fun at(k: Int): Char? = w.getOrNull(k)
        fun atIn(k: Int, set: String): Boolean = at(k)?.let { it in set } ?: false

        val out = StringBuilder()
        var i = 0
        while (i < n) {
            val c = w[i]
            val nx = at(i + 1)
            val front = nx != null && nx in "eiéèì"
            val dbl = c == nx && c !in VOW && c != 'h'
            if (c in VOW) {
                var v = ACC[c] ?: c
                val stressed = i == st
                if (c == 'i' && i != full && isGlide(w, i)) {
                    // ci/gi/gli + vocale: la i non si sente. All'inizio della parola si sente («ieri»): il prototipo
                    // la toglieva.
                    if (i > 0 && (atIn(i - 1, "cg") || (at(i - 1) == 'l' && at(i - 2) == 'g'))) {
                        i++
                        continue
                    }
                    out.append(if (nx == null) "ɪ" else "j")
                    i++
                    continue
                }
                if (c == 'u' && i != full && isGlide(w, i)) {
                    out.append(if (i == 0 || atIn(i - 1, "qg")) "w" else "ʊ")
                    i++
                    continue
                }
                if (!stressed) {
                    v = when {
                        v == 'u' -> 'ʊ'
                        v == 'i' && i == n - 1 -> 'ɪ'
                        v == 'ɛ' -> 'e'
                        v == 'ɔ' -> 'o'
                        else -> v
                    }
                }
                if (stressed) out.append('ˈ')
                out.append(v)
                i++
                continue
            }
            when (c) {
                'h' -> i++
                'c' -> when {
                    nx == 'c' && atIn(i + 2, "ei") -> { out.append("tʃː"); i += 2 }
                    nx == 'c' && at(i + 2) == 'h' -> { out.append("kː"); i += 3 }
                    nx == 'c' -> { out.append("kː"); i += 2 }
                    nx == 'h' -> { out.append("k"); i += 2 }
                    front -> { out.append("tʃ"); i++ }
                    else -> { out.append("k"); i++ }
                }
                'g' -> when {
                    nx == 'g' && atIn(i + 2, "ei") -> { out.append("dʒː"); i += 2 }
                    nx == 'g' -> { out.append("ɡː"); i += 2 }
                    nx == 'h' -> { out.append("ɡ"); i += 2 }
                    nx == 'l' && at(i + 2) == 'i' -> {
                        out.append("ʎ")
                        // «gli» + vocale: la i non si sente; «gli» da solo: la i resta.
                        i += if (isVowel(at(i + 3))) 3 else 2
                    }
                    nx == 'n' -> { out.append("ɲ"); i += 2 }
                    front -> { out.append("dʒ"); i++ }
                    else -> { out.append("ɡ"); i++ }
                }
                's' -> when {
                    nx == 'c' && atIn(i + 2, "ei") -> { out.append("ʃ"); i += 2 }
                    nx == 's' -> { out.append("ss"); i += 2 }
                    (isVowel(at(i - 1)) && isVowel(nx)) || (nx != null && nx in "bdgvlmnr") -> { out.append("z"); i++ }
                    else -> { out.append("s"); i++ }
                }
                'z' -> if (nx == 'z') { out.append("tsː"); i += 2 } else { out.append("ts"); i++ }
                'q' -> { out.append("k"); i++ }
                'r' -> if (nx == 'r') { out.append("rɾ"); i += 2 } else { out.append("r"); i++ }
                'x' -> { out.append("ks"); i++ }
                'j' -> { out.append("j"); i++ }
                'y' -> { out.append("i"); i++ }
                'k' -> { out.append("k"); i++ }
                else -> when {
                    dbl && c in "ptbd" -> { out.append(c).append('ː'); i += 2 }
                    dbl -> { out.append(c).append(c); i += 2 }
                    else -> {
                        if (c in "bdflmnptvw") out.append(c)
                        i++
                    }
                }
            }
        }
        return out.toString()
    }
}
