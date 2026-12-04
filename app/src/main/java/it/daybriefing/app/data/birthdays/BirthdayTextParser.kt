package it.daybriefing.app.data.birthdays

import it.daybriefing.app.model.Birthday
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth

/**
 * Legge compleanni da un file di testo, una persona per riga, nei formati più comuni:
 * - "Mario Rossi 01/12/2000", "Mario Rossi - 1.12.2000", "Mario Rossi: 2000-12-01", "01/12/2000 Mario Rossi"
 * - "Mario Rossi 1 dicembre 2000", "Mario Rossi 1° dic 2000", "Mario Rossi primo dicembre duemila"
 * - "Mario Rossi December 1, 2000", "Mario Rossi 1st Dec 2000", senza anno: "Mario Rossi 01/12"
 * Le date in cifre si leggono giorno/mese (come in Italia); se il secondo numero è > 12 (es. 12/25/2000)
 * si capisce che è mese/giorno. Con [monthFirst] (es. telefono in inglese americano) vale il contrario.
 */
object BirthdayTextParser {

    data class Result(val birthdays: List<Birthday>, val skipped: List<String>)

    fun parse(text: String, monthFirst: Boolean = false): Result {
        val ok = mutableListOf<Birthday>()
        val skipped = mutableListOf<String>()
        // Una persona per riga, ma anche pi\u00F9 persone sulla stessa riga separate da "\u00B7" o ";".
        text.lineSequence().flatMap { it.split('\u00B7', ';') }.map { it.trim().trimStart('\uFEFF') }
            .filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { line ->
            val b = parseLine(line, monthFirst)
            if (b != null) ok += b else skipped += line
        }
        return Result(ok.distinctPeople(), skipped)
    }

    fun parseLine(line: String, monthFirst: Boolean = false): Birthday? =
        numeric(line, monthFirst) ?: textual(line)

    // ---------------- Date in cifre ----------------

    private val iso = Regex("""(?<!\d)(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)""")
    private val dmy = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})(?:[-/.](\d{2}|\d{4}))?(?![\d/.-]*\d)""")

    private fun numeric(line: String, monthFirst: Boolean): Birthday? {
        iso.find(line)?.let { m ->
            val (y, mo, d) = m.destructured
            return build(line, m.range, mo.toInt(), d.toInt(), y.toInt())
        }
        dmy.find(line)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.let(::fullYear)
            val (day, month) = when {
                a > 12 -> a to b // 25/12: per forza giorno/mese
                b > 12 -> b to a // 12/25: per forza mese/giorno
                monthFirst -> b to a
                else -> a to b
            }
            return build(line, m.range, month, day, y)
        }
        return null
    }

    private fun fullYear(s: String): Int {
        val n = s.toInt()
        if (s.length == 4) return n
        // "90" → 1990, "05" → 2005: anni a due cifre vicini a oggi.
        val current = LocalDate.now().year % 100
        return if (n > current) 1900 + n else 2000 + n
    }

    // ---------------- Date a parole ----------------

    private val months: Map<String, Int> = mapOf(
        "gennaio" to 1, "febbraio" to 2, "marzo" to 3, "aprile" to 4, "maggio" to 5, "giugno" to 6,
        "luglio" to 7, "agosto" to 8, "settembre" to 9, "ottobre" to 10, "novembre" to 11, "dicembre" to 12,
        "january" to 1, "february" to 2, "march" to 3, "april" to 4, "may" to 5, "june" to 6,
        "july" to 7, "august" to 8, "september" to 9, "october" to 10, "november" to 11, "december" to 12,
        "gen" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "mag" to 5, "giu" to 6, "lug" to 7, "ago" to 8,
        "set" to 9, "sett" to 9, "ott" to 10, "nov" to 11, "dic" to 12,
        "jan" to 1, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "sept" to 9, "oct" to 10, "dec" to 12,
    )

    private val wordPattern = Regex("""[\p{L}\p{N}°º']+""")

    private fun textual(line: String): Birthday? {
        // Parole con la loro posizione nella riga (per togliere poi la data e tenere il nome).
        val words = wordPattern.findAll(line).toList()
        val norm = words.map { normalize(it.value) }
        val mi = norm.indexOfFirst { it.trimEnd('.') in months }
        if (mi < 0) return null
        val month = months.getValue(norm[mi].trimEnd('.'))

        // Giorno: prima del mese ("1 dicembre", "primo dicembre") o dopo ("December 1").
        var day: Int? = null
        var first = mi
        var lastIdx = mi
        if (mi > 0) dayOf(norm[mi - 1])?.let { day = it; first = mi - 1 }
        if (day == null && mi + 1 < norm.size) dayOf(norm[mi + 1])?.let { day = it; lastIdx = mi + 1 }
        val d = day ?: return null

        // Anno: subito dopo ("2000", "duemila").
        var year: Int? = null
        val yi = lastIdx + 1
        if (yi < norm.size) {
            val w = norm[yi]
            year = w.toIntOrNull()?.takeIf { w.length == 4 } ?: italianNumber(w)?.takeIf { it in 1900..2100 }
            if (year != null) lastIdx = yi
        }
        val range = words[first].range.first..words[lastIdx].range.last
        return build(line, range, month, d, year)
    }

    private fun dayOf(w: String): Int? {
        val digits = w.trimEnd('°', 'º').removeSuffix("st").removeSuffix("nd").removeSuffix("rd").removeSuffix("th")
        digits.toIntOrNull()?.let { return it.takeIf { n -> n in 1..31 } }
        if (w == "primo" || w == "first") return 1
        englishOrdinals[w]?.let { return it }
        return italianNumber(w)?.takeIf { it in 1..31 }
    }

    private val englishOrdinals = listOf(
        "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth",
        "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth", "eighteenth",
        "nineteenth", "twentieth",
    ).mapIndexed { i, s -> s to i + 1 }.toMap()

    /**
     * Numeri italiani scritti a parole, fino a qualche migliaio: "tre", "ventuno", "trentuno",
     * "duemila", "duemilaventi", "millenovecentonovanta", "millenovecentottantacinque".
     */
    fun italianNumber(word: String): Int? {
        val w = normalize(word)
        if (w.isEmpty() || w.any { !it.isLetter() }) return null
        var i = 0
        var total = 0
        var current = 0
        var matched = false
        while (i < w.length) {
            val (p, v) = numberParts.firstOrNull { w.startsWith(it.first, i) } ?: return null
            when (v) {
                THOUSAND -> { total += 1000 * (if (current == 0) 1 else current); current = 0 }
                HUNDRED -> current = 100 * (if (current == 0) 1 else current)
                else -> current += v
            }
            i += p.length
            matched = true
        }
        return if (matched) total + current else null
    }

    private const val THOUSAND = -1000
    private const val HUNDRED = -100

    /** Pezzi dei numeri a parole, i più lunghi prima ("diciannove" prima di "dieci"); mille e cento moltiplicano. */
    private val numberParts = listOf(
        "mille" to THOUSAND, "mila" to THOUSAND, "cento" to HUNDRED,
        "diciannove" to 19, "diciotto" to 18, "diciassette" to 17, "sedici" to 16, "quindici" to 15,
        "quattordici" to 14, "tredici" to 13, "dodici" to 12, "undici" to 11, "dieci" to 10,
        "venti" to 20, "vent" to 20, "trenta" to 30, "trent" to 30, "quaranta" to 40, "quarant" to 40,
        "cinquanta" to 50, "cinquant" to 50, "sessanta" to 60, "sessant" to 60, "settanta" to 70, "settant" to 70,
        "ottanta" to 80, "ottant" to 80, "ttanta" to 80, "novanta" to 90, "novant" to 90,
        "quattro" to 4, "cinque" to 5, "sette" to 7, "otto" to 8, "tto" to 8, "nove" to 9,
        "uno" to 1, "una" to 1, "un" to 1, "due" to 2, "tre" to 3, "sei" to 6,
    )

    // ---------------- Comune ----------------

    private fun build(line: String, dateRange: IntRange, month: Int, day: Int, year: Int?): Birthday? {
        if (month !in 1..12) return null
        val maxDay = YearMonth.of(year ?: 2000, month).lengthOfMonth() // 2000 è bisestile: il 29/2 è valido
        if (day !in 1..maxDay) return null
        val name = (line.substring(0, dateRange.first) + " " + line.substring(minOf(dateRange.last + 1, line.length)))
            .replace(spaces, " ")
            .trim(' ', '-', '–', '—', ':', ',', ';', '\t', '|', '(', ')')
            .trim()
        if (name.isEmpty() || name.none { it.isLetter() }) return null
        return Birthday(name, month, day, year?.takeIf { it in 1900..2100 })
    }

    private val spaces = Regex("""\s+""")
    private val marks = Regex("\\p{M}+")

    private fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")
}
