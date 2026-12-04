package it.daybriefing.app.data.news

import java.text.Normalizer
import java.util.Locale

/**
 * Testo inglese → fonemi nello stile di espeak-ng in inglese britannico, quello con cui è stata addestrata la voce
 * naturale Alba (tappa 5 della lettura ad alta voce, 26/11/2026). Come per l'italiano ([ItalianPhonemes]) serve perché
 * sherpa-onnx dalla 2.0 non contiene più espeak-ng.
 *
 * L'ortografia inglese non basta a sapere come si legge una parola: le parole si cercano nel dizionario CMUdict
 * ([PronunciationDictionary], pronuncia americana) e si portano alla pronuncia britannica (niente «r» in fondo alla
 * sillaba, «o» corta di «hot»). Le parole che il dizionario non conosce: le sigle in maiuscolo lettera per lettera, le
 * altre con regole semplici e l'accento sulla prima vocale. Limiti noti: le parole con due pronunce («read», «live»)
 * prendono sempre la prima; gli anni si leggono come numeri («two thousand and twenty six»).
 */
object EnglishPhonemes {

    /** Fonemi del testo: parole separate da spazi, con la punteggiatura che fa le pause (. , : ; ! ?). */
    fun phonemes(text: String, dict: PronunciationDictionary): String {
        val chunks = mutableListOf<String>()
        for (m in PHRASE.findAll(normalize(foldForeign(text)))) {
            val words = WORD.findAll(m.groupValues[1]).map { it.value }.toList()
            if (words.isEmpty()) continue
            chunks += words.joinToString(" ") { wordPhonemes(it, dict) } + m.groupValues[2]
        }
        return chunks.joinToString(" ")
    }

    private val PHRASE = Regex("([^.,:;!?]+)([.,:;!?]?)")
    private val WORD = Regex("[A-Za-z]+(?:'[A-Za-z]+)*")

    // ---- Numeri e simboli in lettere ----

    /** Il testo con numeri e simboli in lettere («£5» → «five pounds»), maiuscole e minuscole come sono. */
    fun normalize(text: String): String {
        var t = text.replace('’', '\'')
        t = AM_PM.replace(t) { it.groupValues[1].uppercase(Locale.ROOT) + "M" }
        // Ore: «16:00» → «sixteen hundred», «8:05» → «eight oh five».
        t = TIME.replace(t) { m ->
            val hours = numberWords(m.groupValues[1])
            val minutes = m.groupValues[2].toInt()
            when {
                minutes == 0 -> "$hours hundred"
                minutes < 10 -> "$hours oh ${UNITS[minutes]}"
                else -> "$hours ${numberWords(minutes.toLong())}"
            }
        }
        // Separatore delle migliaia: «1,500» → «1500».
        t = THOUSANDS.replace(t) { it.value.replace(",", "") }
        t = MONEY.replace(t) { m ->
            val amount = m.groupValues[2]
            val (one, many) = CURRENCIES.getValue(m.groupValues[1])
            val unit = if (amount.trimStart('0') == "1") one else many
            val cents = m.groupValues[3]
            if (cents.isEmpty() || cents == "00") " $amount $unit " else " $amount $unit $cents "
        }
        t = DECIMAL.replace(t) { m ->
            m.groupValues[1] + " point " + m.groupValues[2].map { UNITS[it - '0'] }.joinToString(" ")
        }
        t = ORDINAL.replace(t) { ordinalWords(it.groupValues[1]) }
        t = t.replace("%", " percent").replace(DEGREES, " degrees").replace("&", " and ")
        t = DIGITS.replace(t) { numberWords(it.value) }
        return SPACES.replace(t, " ").trim()
    }

    private val AM_PM = Regex("\\b([aApP])\\.[mM]\\.")
    private val TIME = Regex("\\b(\\d{1,2}):(\\d{2})\\b")
    private val THOUSANDS = Regex("\\b\\d{1,3}(?:,\\d{3})+\\b")
    private val MONEY = Regex("([£$€])\\s?(\\d+)(?:\\.(\\d{2}))?\\b")
    private val CURRENCIES = mapOf("£" to ("pound" to "pounds"), "$" to ("dollar" to "dollars"), "€" to ("euro" to "euros"))
    private val DECIMAL = Regex("(\\d+)\\.(\\d+)")
    private val ORDINAL = Regex("\\b(\\d+)(?:st|nd|rd|th)\\b", RegexOption.IGNORE_CASE)
    private val DEGREES = Regex("\\s?°[CcFf]?")
    private val DIGITS = Regex("\\d+")
    private val SPACES = Regex("\\s+")

    private val UNITS = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val ORDINALS = mapOf(
        "one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth",
        "nine" to "ninth", "twelve" to "twelfth",
    )

    private fun numberWords(digits: String): String {
        val n = digits.trimStart('0').ifEmpty { "0" }
        // Oltre i miliardi (codici, numeri di telefono): cifra per cifra.
        if (n.length > 12) return digits.map { UNITS[it - '0'] }.joinToString(" ")
        return numberWords(n.toLong())
    }

    /** Numeri all'inglese britannico: «one hundred and one», «two thousand and twenty six». */
    private fun numberWords(n: Long): String = when {
        n < 20 -> UNITS[n.toInt()]
        n < 100 -> {
            val u = (n % 10).toInt()
            TENS[(n / 10).toInt()] + if (u == 0) "" else " " + UNITS[u]
        }
        n < 1000 -> {
            val r = n % 100
            UNITS[(n / 100).toInt()] + " hundred" + if (r == 0L) "" else " and " + numberWords(r)
        }
        n < 1_000_000 -> big(n, 1000, "thousand")
        n < 1_000_000_000 -> big(n, 1_000_000, "million")
        else -> big(n, 1_000_000_000, "billion")
    }

    private fun big(n: Long, unit: Long, name: String): String {
        val r = n % unit
        val head = numberWords(n / unit) + " " + name
        return when {
            r == 0L -> head
            r < 100 -> "$head and ${numberWords(r)}"
            else -> "$head ${numberWords(r)}"
        }
    }

    private fun ordinalWords(digits: String): String {
        val words = numberWords(digits)
        val last = words.substringAfterLast(' ')
        val ordinal = ORDINALS[last] ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        return words.dropLast(last.length) + ordinal
    }

    /** Lettere di altre lingue come la lettera senza segni («café» → «cafe»). */
    private fun foldForeign(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            when {
                c.code < 128 -> out.append(c)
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

    // ---- Parole ----

    private fun wordPhonemes(word: String, dict: PronunciationDictionary): String {
        dict.lookup(word)?.let { return fromArpabet(it, word.lowercase(Locale.ROOT)) }
        if (word.length > 2 && word.endsWith("'s", ignoreCase = true)) {
            val base = wordPhonemes(word.dropLast(2), dict)
            return base + possessive(base)
        }
        val letters = word.filter { it != '\'' }
        if (letters.length in 2..5 && letters.all { it.isUpperCase() }) {
            return letters.map { LETTERS.getValue(it) }.joinToString(" ")
        }
        return guess(letters.lowercase(Locale.ROOT))
    }

    /** «'s» dopo una parola: «ɪz» dopo s, z, ʃ, ʒ («boss's»), «s» dopo le consonanti sorde, altrimenti «z». */
    private fun possessive(base: String): String {
        val last = base.lastOrNull() ?: return "z"
        return when (last) {
            's', 'z', 'ʃ', 'ʒ' -> "ɪz"
            'p', 't', 'k', 'f', 'θ' -> "s"
            else -> "z"
        }
    }

    /** Nomi delle lettere, per leggere le sigle. */
    private val LETTERS = mapOf(
        'A' to "ˈeɪ", 'B' to "bˈiː", 'C' to "sˈiː", 'D' to "dˈiː", 'E' to "ˈiː", 'F' to "ˈɛf", 'G' to "dʒˈiː",
        'H' to "ˈeɪtʃ", 'I' to "ˈaɪ", 'J' to "dʒˈeɪ", 'K' to "kˈeɪ", 'L' to "ˈɛl", 'M' to "ˈɛm", 'N' to "ˈɛn",
        'O' to "ˈəʊ", 'P' to "pˈiː", 'Q' to "kjˈuː", 'R' to "ˈɑː", 'S' to "ˈɛs", 'T' to "tˈiː", 'U' to "jˈuː",
        'V' to "vˈiː", 'W' to "dˈʌbəljuː", 'X' to "ˈɛks", 'Y' to "wˈaɪ", 'Z' to "zˈɛd",
    )

    // ---- Dal dizionario (pronuncia americana) alla pronuncia britannica ----

    private val ARPA_VOWELS = setOf("AA", "AE", "AH", "AO", "AW", "AY", "EH", "ER", "EY", "IH", "IY", "OW", "OY", "UH", "UW")

    private val CONSONANTS = mapOf(
        "B" to "b", "CH" to "tʃ", "D" to "d", "DH" to "ð", "F" to "f", "G" to "ɡ", "HH" to "h", "JH" to "dʒ",
        "K" to "k", "L" to "l", "M" to "m", "N" to "n", "NG" to "ŋ", "P" to "p", "S" to "s", "SH" to "ʃ", "T" to "t",
        "TH" to "θ", "V" to "v", "W" to "w", "Y" to "j", "Z" to "z", "ZH" to "ʒ",
    )

    /** Vocale seguita da una «r» che non si pronuncia (in fondo alla sillaba): «hair» → ɛə, «car» → ɑː. */
    private val BEFORE_SILENT_R = mapOf(
        "EH" to "ɛə", "EY" to "ɛə", "IH" to "ɪə", "IY" to "ɪə", "UH" to "ʊə", "UW" to "ʊə", "AA" to "ɑː",
        "AE" to "ɑː", "AO" to "ɔː", "OW" to "ɔː", "AY" to "aɪə", "AW" to "aʊə", "AH" to "ɜː",
    )

    private fun fromArpabet(arpabet: String, spelling: String): String {
        val phones = arpabet.split(' ').filter { it.isNotEmpty() }
        fun base(k: Int) = phones.getOrNull(k)?.trimEnd('0', '1', '2')
        fun isVowel(k: Int) = base(k) in ARPA_VOWELS
        val out = StringBuilder()
        var i = 0
        while (i < phones.size) {
            val phone = phones[i]
            val b = base(i)!!
            if (b !in ARPA_VOWELS) {
                out.append(if (b == "R") "ɹ" else CONSONANTS[b] ?: "")
                i++
                continue
            }
            val stress = phone.last()
            when (stress) {
                '1' -> out.append('ˈ')
                '2' -> out.append('ˌ')
            }
            val silentR = base(i + 1) == "R" && !isVowel(i + 2)
            val beforeVowel = isVowel(i + 1)
            val vowel = when {
                b == "ER" && beforeVowel -> if (stress == '0') "əɹ" else "ʌɹ"
                b == "ER" -> if (stress == '0') "ə" else "ɜː"
                silentR && b in BEFORE_SILENT_R -> BEFORE_SILENT_R.getValue(b)
                else -> britishVowel(b, stress, i == phones.size - 1, spelling)
            }
            out.append(vowel)
            i += if (silentR && b != "ER" && b in BEFORE_SILENT_R) 2 else 1
        }
        return out.toString()
    }

    private fun britishVowel(b: String, stress: Char, last: Boolean, spelling: String): String = when (b) {
        // «hot», «want»: o corta all'inglese; «father», «calm»: a lunga.
        "AA" -> if ('o' in spelling || "wa" in spelling || "qua" in spelling) "ɒ" else "ɑː"
        "AE" -> "æ"
        "AH" -> if (stress == '0') "ə" else "ʌ"
        // «dog», «long»: o corta; «thought», «call», «more»: o lunga.
        "AO" -> if ('o' in spelling && LONG_O.none { it in spelling }) "ɒ" else "ɔː"
        "AW" -> "aʊ"
        "AY" -> "aɪ"
        "EH" -> "ɛ"
        "EY" -> "eɪ"
        "IH" -> "ɪ"
        "IY" -> if (stress == '0' && last) "i" else "iː"
        "OW" -> "əʊ"
        "OY" -> "ɔɪ"
        "UH" -> "ʊ"
        "UW" -> "uː"
        else -> ""
    }

    private val LONG_O = listOf("au", "aw", "ough", "or", "oa", "oo", "al")

    // ---- Parole che il dizionario non conosce ----

    private const val LETTER_VOWELS = "aeiouy"
    private const val IPA_VOWELS = "aeiouæɑɒɔəɛɜɪʊʌ"

    /** Ortografia → fonemi con regole semplici; accento sulla prima vocale. */
    private fun guess(w: String): String {
        val n = w.length
        fun at(k: Int): Char? = w.getOrNull(k)
        fun vowelAt(k: Int) = at(k)?.let { it in LETTER_VOWELS } ?: false
        val out = StringBuilder()
        var i = 0
        while (i < n) {
            val rest = w.substring(i)
            val c = w[i]
            // Gruppi di lettere, dal più lungo.
            val group = GROUPS.firstOrNull { (letters, _) -> rest.startsWith(letters) }
            if (group != null) {
                out.append(group.second)
                i += group.first.length
                continue
            }
            // Vocale + r che non si pronuncia (in fondo alla sillaba): «or» → ɔː, «er» in fondo → ə.
            if (c in "aeiou" && at(i + 1) == 'r' && !vowelAt(i + 2) && at(i + 2) != 'r') {
                out.append(
                    when (c) {
                        'a' -> "ɑː"
                        'o' -> "ɔː"
                        'e' -> if (i + 2 == n || (i + 3 == n && at(i + 2) == 's')) "ə" else "ɜː"
                        else -> "ɜː"
                    },
                )
                i += 2
                continue
            }
            if (c in "aeiou") {
                // «e» muta in fondo («blate»), se la parola ha già una vocale.
                if (c == 'e' && i == n - 1 && i > 0 && w.take(i).any { it in LETTER_VOWELS }) {
                    i++
                    continue
                }
                // Vocale lunga con la «e» muta: a-e, i-e, o-e…
                val magic = i + 2 == n - 1 && w[n - 1] == 'e' && at(i + 1)?.let { it !in LETTER_VOWELS } == true
                out.append(if (magic) LONG.getValue(c) else SHORT.getValue(c))
                i++
                continue
            }
            if (c == at(i + 1)) {
                // Consonanti doppie: una volta sola.
                i++
                continue
            }
            out.append(
                when (c) {
                    'y' -> when {
                        i == 0 && vowelAt(1) -> "j"
                        i == n - 1 -> "i"
                        else -> "ɪ"
                    }
                    'c' -> if (at(i + 1)?.let { it in "eiy" } == true) "s" else "k"
                    'g' -> if (at(i + 1)?.let { it in "eiy" } == true) "dʒ" else "ɡ"
                    'r' -> if (vowelAt(i + 1)) "ɹ" else ""
                    'x' -> "ks"
                    'j' -> "dʒ"
                    'q' -> "k"
                    else -> c.toString()
                },
            )
            i++
        }
        val first = out.indexOfFirst { it in IPA_VOWELS }
        if (first >= 0) out.insert(first, 'ˈ')
        return out.toString()
    }

    private val GROUPS = listOf(
        "tion" to "ʃən", "sion" to "ʒən", "igh" to "aɪ", "ph" to "f", "th" to "θ", "sh" to "ʃ", "ch" to "tʃ",
        "ck" to "k", "ng" to "ŋ", "qu" to "kw", "wh" to "w", "ee" to "iː", "ea" to "iː", "ie" to "iː", "oo" to "uː",
        "ai" to "eɪ", "ay" to "eɪ", "ey" to "eɪ", "oa" to "əʊ", "ou" to "aʊ", "ow" to "aʊ", "oi" to "ɔɪ",
        "oy" to "ɔɪ", "au" to "ɔː", "aw" to "ɔː",
    )
    private val SHORT = mapOf('a' to "æ", 'e' to "ɛ", 'i' to "ɪ", 'o' to "ɒ", 'u' to "ʌ")
    private val LONG = mapOf('a' to "eɪ", 'e' to "iː", 'i' to "aɪ", 'o' to "əʊ", 'u' to "juː")
}
