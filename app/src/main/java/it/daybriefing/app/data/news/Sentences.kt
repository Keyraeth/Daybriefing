package it.daybriefing.app.data.news

/**
 * Dove finiscono le frasi per la lettura ad alta voce, con la voce del telefono (`SpeechText.sentences`) e con le voci
 * naturali ([NeuralText.chunks]). Si taglia dopo i segni di fine frase seguiti da uno spazio e a ogni a capo, ma non
 * dopo un'abbreviazione comune («S.p.A.», «ecc.», «dott.», «e.g.», «Mr.») né dopo una lettera sola col punto (iniziali
 * dei nomi): prima la voce si fermava lì con il tono di fine frase (scelta dell'utente del 26/11/2026, revisione 119).
 * Un'abbreviazione in fondo a una frase («…le mele ecc. Poi…») tiene insieme le due frasi: è il prezzo deciso.
 */
internal object Sentences {

    /** [text] diviso dopo i segni in [marks] (es. ".!?…") seguiti da spazi e a ogni a capo; pezzi senza spazi ai lati. */
    fun split(text: String, marks: String): List<String> {
        val boundary = Regex("(?<=[${escapeClass(marks)}])\\s+|\\n+")
        val out = mutableListOf<String>()
        var start = 0
        for (m in boundary.findAll(text)) {
            val piece = text.substring(start, m.range.first)
            if ('\n' !in m.value && endsWithAbbreviation(piece)) continue
            out += piece
            start = m.range.last + 1
        }
        out += text.substring(start)
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** Vero se [piece] finisce con un'abbreviazione o un'iniziale seguita dal punto. */
    internal fun endsWithAbbreviation(piece: String): Boolean {
        if (!piece.endsWith('.')) return false
        val word = piece.substringAfterLast(' ').substringAfterLast('\'').substringAfterLast('’')
            .dropWhile { !it.isLetter() }
            .dropLast(1)
        return when {
            word.length == 1 -> word[0].isLetter()
            DOTTED.matches(word) -> true
            else -> word.lowercase() in COMMON
        }
    }

    private fun escapeClass(chars: String): String = chars.map { if (it in "\\]^-[") "\\$it" else "$it" }.joinToString("")

    /** Abbreviazioni con i punti dentro: «S.p.A», «s.r.l», «e.g», «p.es», «U.S.A». */
    private val DOTTED = Regex("(?:\\p{L}{1,4}\\.)+\\p{L}{1,4}")

    /**
     * Abbreviazioni comuni senza punti dentro, in italiano e in inglese (le lingue dell'app). Escluse le parole che
     * spesso chiudono davvero una frase («no», «all», «on», «est», «ten», «col»).
     */
    private val COMMON = setOf(
        // Italiano
        "ecc", "dott", "dr", "sig", "sigg", "es", "nr", "pag", "pagg", "prof", "ing", "avv", "arch", "geom", "rag",
        "sen", "art", "artt", "cap", "vol", "fig", "tel", "cfr", "ca", "spett", "gent", "egr", "pres", "dir", "rif",
        "ss", "sec", "min", "vs", "fr", "cav", "mons", "gen", "magg",
        // Inglese
        "etc", "mr", "mrs", "ms", "st", "inc", "ltd", "co", "jr", "sr", "corp", "approx", "dept", "gov", "mt",
    )
}
