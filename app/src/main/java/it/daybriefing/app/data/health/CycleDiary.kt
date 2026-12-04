package it.daybriefing.app.data.health

import it.daybriefing.app.model.enumOrNull
import java.time.LocalDate

// ---------------- Diario del ciclo ----------------
// Richiesta dell'utente del 23/11/2026: importare da altre app tutti i dati del ciclo, non solo le mestruazioni.
// I nomi delle voci finiscono nel database e nei backup: valori nuovi in fondo, mai rinominare.

/** Gruppo in cui una voce compare nel diario. */
enum class SymptomGroup { BODY, MIND, MUCUS }

/**
 * Sintomi del diario, con un'intensità da 1 a 4 (come nell'app da cui si importa, che usa da + a ++++).
 * Le voci di [SymptomGroup.MUCUS] sono il muco cervicale.
 */
enum class CycleSymptom(val group: SymptomGroup) {
    CRAMPS(SymptomGroup.BODY),
    ACNE(SymptomGroup.BODY),
    ANXIETY(SymptomGroup.MIND),
    CONSTIPATION(SymptomGroup.BODY),
    BACKACHE(SymptomGroup.BODY),
    BODY_ACHE(SymptomGroup.BODY),
    TENDER_BREASTS(SymptomGroup.BODY),
    BREAST_PAIN(SymptomGroup.BODY),
    CHILLS(SymptomGroup.BODY),
    CONFUSION(SymptomGroup.MIND),
    SPASMS(SymptomGroup.BODY),
    RESTLESSNESS(SymptomGroup.MIND),
    DIARRHEA(SymptomGroup.BODY),
    DIZZINESS(SymptomGroup.BODY),
    FATIGUE(SymptomGroup.BODY),
    BLOATING(SymptomGroup.BODY),
    HEADACHE(SymptomGroup.BODY),
    INSOMNIA(SymptomGroup.MIND),
    IRRITABILITY(SymptomGroup.MIND),
    ITCHING(SymptomGroup.BODY),
    MOOD_SWINGS(SymptomGroup.MIND),
    MUSCLE_PAIN(SymptomGroup.BODY),
    STIFF_NECK(SymptomGroup.BODY),
    TYPICAL(SymptomGroup.BODY),
    NAUSEA(SymptomGroup.BODY),
    SHOULDER_PAIN(SymptomGroup.BODY),
    TENSION(SymptomGroup.MIND),
    POOR_CONCENTRATION(SymptomGroup.MIND),
    PELVIC_PAIN(SymptomGroup.BODY),
    LOWER_BACK_PAIN(SymptomGroup.BODY),
    MUCUS_DRY(SymptomGroup.MUCUS),
    MUCUS_STICKY(SymptomGroup.MUCUS),
    MUCUS_CREAMY(SymptomGroup.MUCUS),
    MUCUS_WATERY(SymptomGroup.MUCUS),
    MUCUS_EGG_WHITE(SymptomGroup.MUCUS),
}

/** Stato d'animo del diario del ciclo: parole, non le faccine di Umore (che sono un'altra cosa). */
enum class CycleMood {
    ANGRY, ANXIOUS, MELANCHOLIC, DEPRESSED, EXHAUSTED, SAD, IN_LOVE, HAPPY, DAZED, SLEEPY,
}

/**
 * Quello che si segna in un giorno del ciclo, oltre a inizio e fine delle mestruazioni ([Period]).
 * [flow] 0 = non segnato, 1..4 da leggero a molto abbondante. [temperature] in °C. [sex] = quante volte (0 = nessun
 * rapporto); [protectedSex] e [orgasm] null = non detto.
 */
data class CycleDay(
    val date: LocalDate,
    val flow: Int = 0,
    val symptoms: Map<CycleSymptom, Int> = emptyMap(),
    val moods: Set<CycleMood> = emptySet(),
    val temperature: Double? = null,
    val sex: Int = 0,
    val protectedSex: Boolean? = null,
    val orgasm: Boolean? = null,
    val masturbation: Boolean = false,
    val note: String = "",
) {
    val isEmpty: Boolean
        get() = flow == 0 && symptoms.isEmpty() && moods.isEmpty() && temperature == null && sex == 0 &&
            protectedSex == null && orgasm == null && !masturbation && note.isBlank()

    /**
     * Unisce [other] (stesso giorno, per esempio importato) a questo: quello che c'è già resta com'è, si aggiunge
     * solo quello che manca. Unire due volte la stessa cosa non cambia niente (importare due volte non fa doppioni).
     */
    fun mergedWith(other: CycleDay): CycleDay = copy(
        flow = if (flow != 0) flow else other.flow,
        symptoms = other.symptoms + symptoms,
        moods = moods + other.moods,
        temperature = temperature ?: other.temperature,
        sex = if (sex != 0) sex else other.sex,
        protectedSex = protectedSex ?: other.protectedSex,
        orgasm = orgasm ?: other.orgasm,
        masturbation = masturbation || other.masturbation,
        note = mergeNotes(note, other.note),
    )

    /**
     * La nota dell'altro giorno si aggiunge in fondo, a meno che non ci sia già come righe intere (confronto per righe:
     * una nota corta come «ok» non va persa solo perché quelle lettere compaiono dentro una parola della nota già scritta).
     */
    private fun mergeNotes(mine: String, theirs: String): String {
        val o = theirs.trim()
        return when {
            o.isEmpty() || ("\n" + mine.trim() + "\n").contains("\n" + o + "\n") -> mine
            mine.isBlank() -> o
            else -> mine.trimEnd() + "\n" + o
        }
    }
}

/** Separatore dei decimali arabo e persiano («٫»), come nelle Spese ([it.daybriefing.app.data.money.MoneyParser]). */
private const val ARABIC_DECIMAL = '٫'

/**
 * Temperatura scritta dall'utente nel diario, con la virgola, il punto o «٫», anche con le cifre arabe o persiane
 * della tastiera (revisione della tappa 3: con il telefono in persiano non si leggeva e si perdeva salvando); fuori
 * dai valori possibili del corpo (34-43 °C) è null.
 */
fun parseTemperature(text: String): Double? {
    val latin = text.trim().map { c ->
        when {
            c == ',' || c == ARABIC_DECIMAL -> '.'
            c.isDigit() -> '0' + Character.digit(c, 10)
            else -> c
        }
    }.joinToString("")
    return latin.toDoubleOrNull()?.takeIf { it in 34.0..43.0 }?.let { Math.round(it * 100) / 100.0 }
}

/**
 * Temperatura salvata, sempre con le cifre 0-9 (in persiano o in arabo `String.format` userebbe le loro, che poi non
 * si rileggono), con la virgola se la lingua del telefono la usa e senza zeri in fondo (36,3).
 */
fun formatTemperature(t: Double, locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val text = String.format(java.util.Locale.ROOT, "%.2f", t).trimEnd('0').trimEnd('.')
    return if (java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator == ',') text.replace('.', ',') else text
}

/** Caratteri ammessi nel campo della temperatura: cifre (anche arabe o persiane), virgola, punto e «٫». */
fun String.temperatureChars(): String = filter { it.isDigit() || it == ',' || it == '.' || it == ARABIC_DECIMAL }.take(5)

/** Testo salvato nel database per sintomi ("HEADACHE:3,NAUSEA:1") e stati d'animo ("HAPPY,SAD"). */
object CycleDayCodec {
    fun encodeSymptoms(s: Map<CycleSymptom, Int>): String =
        s.entries.sortedBy { it.key.ordinal }.joinToString(",") { "${it.key.name}:${it.value.coerceIn(1, 4)}" }

    /** Voci sconosciute o rovinate si saltano; l'intensità resta tra 1 e 4. */
    fun decodeSymptoms(text: String): Map<CycleSymptom, Int> = text.split(',').mapNotNull { part ->
        val name = part.substringBefore(':').trim()
        val level = part.substringAfter(':', "").trim().toIntOrNull() ?: return@mapNotNull null
        enumOrNull<CycleSymptom>(name)?.let { it to level.coerceIn(1, 4) }
    }.toMap()

    fun encodeMoods(m: Set<CycleMood>): String = m.sortedBy { it.ordinal }.joinToString(",") { it.name }

    fun decodeMoods(text: String): Set<CycleMood> = text.split(',').mapNotNull { enumOrNull<CycleMood>(it.trim()) }.toSet()
}
