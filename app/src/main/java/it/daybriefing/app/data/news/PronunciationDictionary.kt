package it.daybriefing.app.data.news

import java.io.InputStream
import java.util.Locale

/**
 * Dizionario di pronuncia dell'inglese (CMUdict, licenza BSD, incluso nell'app in `assets/speech/cmudict.txt`: circa
 * 125 000 parole, la prima pronuncia di ognuna). Serve alla voce naturale inglese (26/11/2026).
 *
 * Il file resta in memoria così com'è (3,3 MB) con la posizione di ogni riga, e una parola si cerca per bisezione:
 * una tabella con 125 000 parole e pronunce come testi occuperebbe sei-sette volte tanto. Le righe sono ordinate byte
 * per byte; quelle che cominciano con «;» (la licenza in cima al file) si saltano.
 */
class PronunciationDictionary private constructor(private val data: ByteArray, private val starts: IntArray) {

    /** La pronuncia di [word] in simboli ARPAbet («HH AH0 L OW1»), o null se il dizionario non la conosce. */
    fun lookup(word: String): String? {
        if (word.isEmpty()) return null
        val key = word.lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = starts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compare(key, starts[mid])
            when {
                c < 0 -> hi = mid - 1
                c > 0 -> lo = mid + 1
                else -> {
                    val from = starts[mid] + key.size + 1
                    var to = from
                    while (to < data.size && data[to] != NL) to++
                    return String(data, from, to - from, Charsets.UTF_8).trim()
                }
            }
        }
        return null
    }

    /** [key] confrontata con la parola della riga che comincia in [start] (finisce allo spazio). */
    private fun compare(key: ByteArray, start: Int): Int {
        var i = 0
        while (true) {
            val p = start + i
            val d = if (p < data.size && data[p] != SPACE && data[p] != NL) data[p].toInt() and 0xFF else -1
            val k = if (i < key.size) key[i].toInt() and 0xFF else -1
            if (k != d) return if (k < 0) -1 else if (d < 0) 1 else k - d
            if (k < 0) return 0
            i++
        }
    }

    companion object {
        private const val NL = '\n'.code.toByte()
        private const val SPACE = ' '.code.toByte()
        private const val COMMENT = ';'.code.toByte()

        fun load(input: InputStream): PronunciationDictionary {
            val data = input.readBytes()
            val starts = ArrayList<Int>(130_000)
            var lineStart = 0
            while (lineStart < data.size) {
                var end = lineStart
                while (end < data.size && data[end] != NL) end++
                if (end > lineStart && data[lineStart] != COMMENT) starts += lineStart
                lineStart = end + 1
            }
            return PronunciationDictionary(data, starts.toIntArray())
        }
    }
}
