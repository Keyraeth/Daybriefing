package it.daybriefing.app.data.news

import java.text.Normalizer
import java.util.Locale

/**
 * Parole da nascondere nelle notizie (richiesta dell'utente del 23/11/2026, scelte dello stesso giorno: parola
 * intera, solo le notizie nuove, per tutti). Una notizia si nasconde se il titolo o il testo del feed contengono una
 * delle parole **intera**: «auto» nasconde «L'auto dell'anno» ma non «automatico». Maiuscole e accenti non contano, e
 * lettere e numeri attaccati o separati da spazi e trattini sono la stessa cosa: «gta6» = «GTA 6» = «GTA-6».
 * Una frase («grande fratello») vale solo con le parole una dopo l'altra.
 *
 * Limite: nelle lingue scritte senza spazi tra le parole (cinese, giapponese, thai) una frase intera è una parola sola,
 * quindi una parola cercata lì dentro non si trova.
 */
object NewsMute {
    /** Lunghezza massima di una parola o frase. */
    const val MAX_WORD = 60

    /** Quante parole al massimo (per tutti: è solo un limite di sicurezza, non un limite gratuito). */
    const val MAX_WORDS = 200

    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /**
     * Le parti di un testo da confrontare: minuscole, senza accenti, solo lettere e cifre; tutto il resto separa le
     * parti, e anche il passaggio tra lettere e cifre («gta6» → «gta», «6»).
     */
    fun tokens(text: String): List<String> {
        val plain = MARKS.replace(Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD), "")
        val out = ArrayList<String>()
        val part = StringBuilder()
        var kind = 0 // 0 = separatore, 1 = lettera, 2 = cifra
        for (ch in plain) {
            val k = when {
                ch.isLetter() -> 1
                ch.isDigit() -> 2
                else -> 0
            }
            if (k != kind && part.isNotEmpty()) {
                out += part.toString()
                part.setLength(0)
            }
            if (k != 0) part.append(ch)
            kind = k
        }
        if (part.isNotEmpty()) out += part.toString()
        return out
    }

    /** La parola scritta dall'utente, con gli spazi sistemati; null se non ha né lettere né cifre. */
    fun clean(word: String): String? =
        word.trim().replace(SPACES, " ").take(MAX_WORD).trim().takeIf { tokens(it).isNotEmpty() }

    /** Due parole uguali per il confronto («gta6» e «GTA 6»): non si aggiunge la seconda. */
    fun same(a: String, b: String): Boolean = tokens(a) == tokens(b)

    /** Confronto con un elenco di parole, preparato una volta per molte notizie. */
    class Matcher(words: Collection<String>) {
        private val wanted: List<List<String>> = words.map { tokens(it) }.filter { it.isNotEmpty() }

        fun matches(text: String): Boolean {
            if (wanted.isEmpty()) return false
            val t = tokens(text)
            return wanted.any { w -> containsRun(t, w) }
        }

        private fun containsRun(t: List<String>, w: List<String>): Boolean {
            for (i in 0..t.size - w.size) {
                if (w.indices.all { j -> t[i + j] == w[j] }) return true
            }
            return false
        }
    }
}
