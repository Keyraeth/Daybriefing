package it.daybriefing.app.data.news

/**
 * Testo diviso in pezzi brevi per le voci naturali (26/11/2026): il motore genera un pezzo per volta mentre il
 * precedente suona, così la voce parte subito e una frase lunghissima non fa aspettare. I pezzi finiscono dopo la
 * punteggiatura forte (. ! ? … ; :), non dopo le abbreviazioni e le iniziali ([Sentences]); uno più lungo di [max]
 * caratteri si spezza dopo una virgola o, se non c'è, a uno spazio.
 */
object NeuralText {
    fun chunks(text: String, max: Int = 300): List<String> =
        Sentences.split(text, ".!?…;:").flatMap { split(it, max) }

    private fun split(sentence: String, max: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = sentence
        while (rest.length > max) {
            val window = rest.substring(0, max + 1)
            val comma = window.lastIndexOf(", ")
            val space = window.lastIndexOf(' ')
            val cut = when {
                comma >= max / 3 -> comma + 1
                space > 0 -> space
                else -> max
            }
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}
