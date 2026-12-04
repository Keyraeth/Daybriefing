package it.daybriefing.app.data.health

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipInputStream
import kotlin.math.abs

/**
 * Importazione del ciclo da «Il mio calendario mestruale» (Simple Design), file di backup `.pc` (richiesta
 * dell'utente del 23/11/2026; formato in docs/aree/salute.md). Il file è un flusso di Java serializzato che contiene
 * uno ZIP; nello ZIP `cloud.db` è un database SQLite con tutto. Qui la parte che non dipende da Android (nei test);
 * la lettura del database è in [CycleFileReader].
 */
object SimpleDesignPc {

    /** Il file non è un backup di quell'app (o è di una versione che non conosciamo). */
    class NotRecognized : Exception("not a .pc backup")

    /**
     * Toglie l'involucro di Java serializzato: il contenuto sta in blocchi di dati (0x77 = lunghezza in 1 byte,
     * 0x7A = in 4 byte) dopo l'intestazione AC ED 00 05. Restituisce lo ZIP che c'è dentro; un file che è già uno ZIP
     * passa così com'è.
     */
    fun unwrap(bytes: ByteArray): ByteArray {
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return bytes
        if (bytes.size < 4 || bytes[0] != 0xAC.toByte() || bytes[1] != 0xED.toByte() || bytes[2] != 0.toByte() || bytes[3] != 5.toByte()) {
            throw NotRecognized()
        }
        val out = ByteArrayOutputStream(bytes.size)
        var i = 4
        while (i < bytes.size) {
            when (bytes[i].toInt() and 0xFF) {
                0x77 -> {
                    if (i + 1 >= bytes.size) throw NotRecognized()
                    val n = bytes[i + 1].toInt() and 0xFF
                    if (i + 2 + n > bytes.size) throw NotRecognized()
                    out.write(bytes, i + 2, n)
                    i += 2 + n
                }
                0x7A -> {
                    if (i + 4 >= bytes.size) throw NotRecognized()
                    val n = ((bytes[i + 1].toInt() and 0xFF) shl 24) or ((bytes[i + 2].toInt() and 0xFF) shl 16) or
                        ((bytes[i + 3].toInt() and 0xFF) shl 8) or (bytes[i + 4].toInt() and 0xFF)
                    if (n < 0 || i + 5 + n > bytes.size) throw NotRecognized()
                    out.write(bytes, i + 5, n)
                    i += 5 + n
                }
                else -> break // dopo i dati possono esserci oggetti: non servono
            }
        }
        val data = out.toByteArray()
        val zipAt = indexOf(data, byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4))
        if (zipAt < 0) throw NotRecognized()
        return data.copyOfRange(zipAt, data.size)
    }

    private fun indexOf(data: ByteArray, what: ByteArray): Int {
        outer@ for (i in 0..data.size - what.size) {
            for (j in what.indices) if (data[i + j] != what[j]) continue@outer
            return i
        }
        return -1
    }

    /** Il database `cloud.db` dentro lo ZIP. Limite di grandezza contro i file rovinati. */
    fun cloudDb(zip: ByteArray, maxBytes: Int = 64 * 1024 * 1024): ByteArray {
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: throw NotRecognized()
                if (e.name != "cloud.db") continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw NotRecognized()
                }
                return out.toByteArray()
            }
        }
    }

    /** Una riga della tabella «Period» dell'altra app. */
    data class PeriodRow(val date: Int, val period: Int)

    /** Una riga della tabella «Note» dell'altra app (un giorno). I nomi sono i suoi. */
    data class NoteRow(
        val date: Int,
        val temperature: Double = 0.0,
        val symptom: String = "",
        val mood: String = "",
        val note: String = "",
        val intimate: Int = 0,
        val condom: Int = 0,
        val sextimes: Int = 0,
        val organsm: Int = 0,
        val masturbate: Int = 0,
    )

    /** Codici dei sintomi dell'altra app, ricavati confrontando i suoi due file (database e testo «Medico»). */
    val symptomCodes: Map<Int, CycleSymptom> = mapOf(
        1 to CycleSymptom.CRAMPS, 2 to CycleSymptom.ACNE, 3 to CycleSymptom.ANXIETY, 5 to CycleSymptom.CONSTIPATION,
        6 to CycleSymptom.BACKACHE, 8 to CycleSymptom.BODY_ACHE, 9 to CycleSymptom.TENDER_BREASTS, 10 to CycleSymptom.BREAST_PAIN,
        14 to CycleSymptom.CHILLS, 15 to CycleSymptom.CONFUSION, 16 to CycleSymptom.SPASMS, 17 to CycleSymptom.RESTLESSNESS,
        20 to CycleSymptom.DIARRHEA, 21 to CycleSymptom.DIZZINESS, 23 to CycleSymptom.FATIGUE, 25 to CycleSymptom.BLOATING,
        26 to CycleSymptom.HEADACHE, 30 to CycleSymptom.INSOMNIA, 31 to CycleSymptom.IRRITABILITY, 32 to CycleSymptom.ITCHING,
        34 to CycleSymptom.MOOD_SWINGS, 35 to CycleSymptom.MUSCLE_PAIN, 36 to CycleSymptom.STIFF_NECK, 38 to CycleSymptom.TYPICAL,
        39 to CycleSymptom.NAUSEA, 41 to CycleSymptom.SHOULDER_PAIN, 44 to CycleSymptom.TENSION, 45 to CycleSymptom.POOR_CONCENTRATION,
        49 to CycleSymptom.PELVIC_PAIN, 51 to CycleSymptom.MUCUS_DRY, 52 to CycleSymptom.MUCUS_STICKY, 53 to CycleSymptom.MUCUS_CREAMY,
        54 to CycleSymptom.MUCUS_WATERY, 55 to CycleSymptom.MUCUS_EGG_WHITE, 61 to CycleSymptom.LOWER_BACK_PAIN,
    )

    /** Il sintomo «Flusso» dell'altra app è il flusso del giorno. */
    const val FLOW_CODE = 24

    /** Codici degli stati d'animo dell'altra app (ricavati come i sintomi). */
    val moodCodes: Map<Int, CycleMood> = mapOf(
        2 to CycleMood.ANGRY, 3 to CycleMood.ANXIOUS, 6 to CycleMood.MELANCHOLIC, 10 to CycleMood.DEPRESSED,
        18 to CycleMood.EXHAUSTED, 24 to CycleMood.SAD, 30 to CycleMood.IN_LOVE, 35 to CycleMood.HAPPY,
        58 to CycleMood.DAZED, 66 to CycleMood.SLEEPY,
    )

    /** Quello che si è capito del file: mestruazioni, giorni del diario e quante voci non si sono riconosciute. */
    data class Parsed(val periods: List<Period>, val days: List<CycleDay>, val unknownItems: Int)

    fun parse(periodRows: List<PeriodRow>, noteRows: List<NoteRow>): Parsed {
        var unknown = 0
        val periods = periodRows.mapNotNull { r ->
            val start = dateOf(r.date)
            if (start == null) { unknown++; return@mapNotNull null }
            // Giorni di mestruazioni meno uno, col segno meno quando è il valore predefinito; 0 = un giorno solo.
            val extra = abs(r.period) // con Int.MIN_VALUE resta negativo: fuori dall'intervallo, fine da segnare
            Period(0, start, if (extra in 0..15) start.plusDays(extra.toLong()) else null)
        }.distinctBy { it.start }.sortedBy { it.start }
        val days = noteRows.mapNotNull { r ->
            val date = dateOf(r.date)
            if (date == null) { unknown++; return@mapNotNull null }
            var flow = 0
            val symptoms = mutableMapOf<CycleSymptom, Int>()
            r.symptom.split('#').filter { it.isNotBlank() }.forEach { part ->
                val code = part.substringBefore(':').trim().toIntOrNull()
                val level = part.substringAfter(':', "").trim().toIntOrNull()?.coerceIn(1, 4)
                val known = code?.let { symptomCodes[it] }
                when {
                    code == FLOW_CODE && level != null -> flow = level
                    known != null && level != null -> symptoms[known] = level
                    else -> unknown++
                }
            }
            val moods = mutableSetOf<CycleMood>()
            r.mood.split(',').filter { it.isNotBlank() }.forEach { c ->
                val m = c.trim().toIntOrNull()?.let { moodCodes[it] }
                if (m != null) moods += m else unknown++
            }
            val sex = r.intimate == 1
            CycleDay(
                date = date,
                flow = flow,
                symptoms = symptoms,
                moods = moods,
                temperature = celsius(r.temperature),
                // «quante volte» vale 1 anche nei giorni senza rapporto: conta solo se il rapporto c'è.
                sex = if (sex) r.sextimes.coerceIn(1, 20) else 0,
                protectedSex = if (!sex) null else when (r.condom) { 1 -> true; 0 -> false; else -> null },
                orgasm = if (!sex) null else orgasmOf(r.organsm),
                masturbation = r.masturbate == 1,
                note = r.note.trim(),
            ).takeUnless { it.isEmpty }
        }.groupBy { it.date }.map { (_, same) -> same.reduce { a, b -> a.mergedWith(b) } }.sortedBy { it.date }
        return Parsed(periods, days, unknown)
    }

    /** Orgasmo: 2 = sì, 1 = no, 0 = non detto (confermato dall'utente il 23/11/2026 su un giorno del suo calendario). */
    internal fun orgasmOf(v: Int): Boolean? = when (v) { 2 -> true; 1 -> false; else -> null }

    /** Temperatura basale in °C: l'altra app può usare i °F; valori fuori da ogni senso si scartano. */
    internal fun celsius(t: Double): Double? {
        if (t.isNaN() || t <= 0.0) return null
        val c = if (t > 50) (t - 32) * 5 / 9 else t
        return (Math.round(c * 100) / 100.0).takeIf { it in 34.0..43.0 }
    }

    /** Data scritta come AAAAMMGG; null se non è una data vera. */
    internal fun dateOf(yyyymmdd: Int): LocalDate? {
        val y = yyyymmdd / 10000
        val m = yyyymmdd / 100 % 100
        val d = yyyymmdd % 100
        if (y !in 1900..2200 || m !in 1..12 || d < 1 || d > YearMonth.of(y, m).lengthOfMonth()) return null
        return LocalDate.of(y, m, d)
    }
}

/**
 * Cosa cambia importando [SimpleDesignPc.Parsed] sopra i dati che ci sono già: le mestruazioni che si sovrappongono a
 * quelle già segnate non si aggiungono (vale quello che ha scritto l'utente); i giorni del diario si uniscono con
 * [CycleDay.mergedWith] e si salvano solo quelli che cambiano. Importare due volte lo stesso file non cambia niente.
 */
data class CycleImportPlan(
    val periods: List<Period>,
    val days: List<CycleDay>,
    /** Totali nel file, per dire all'utente cosa c'era. */
    val periodsInFile: Int,
    val daysInFile: Int,
    val unknownItems: Int,
    val first: LocalDate?,
    val last: LocalDate?,
) {
    val isEmpty: Boolean get() = periods.isEmpty() && days.isEmpty()

    companion object {
        fun of(parsed: SimpleDesignPc.Parsed, existingPeriods: List<Period>, existingDays: Map<LocalDate, CycleDay>): CycleImportPlan {
            val taken = existingPeriods.map { it.start to (it.end ?: it.start.plusDays(CycleMath.DEFAULT_PERIOD - 1L)) }.toMutableList()
            val newPeriods = parsed.periods.filter { p ->
                val end = p.end ?: p.start.plusDays(CycleMath.DEFAULT_PERIOD - 1L)
                val overlaps = taken.any { (s, e) -> !p.start.isAfter(e) && !end.isBefore(s) }
                if (!overlaps) taken += p.start to end
                !overlaps
            }
            val newDays = parsed.days.mapNotNull { d ->
                val mine = existingDays[d.date] ?: return@mapNotNull d
                mine.mergedWith(d).takeIf { it != mine }
            }
            val dates = parsed.periods.flatMap { listOfNotNull(it.start, it.end) } + parsed.days.map { it.date }
            return CycleImportPlan(newPeriods, newDays, parsed.periods.size, parsed.days.size, parsed.unknownItems, dates.minOrNull(), dates.maxOrNull())
        }
    }
}

/** Legge dal telefono il file scelto dall'utente. Il file e la copia del database restano sul telefono. */
object CycleFileReader {
    /**
     * Il file vero è di poche decine di kB: il limite basso evita di riempire la memoria se si sceglie per sbaglio un
     * file grande (un video), visto che il selettore accetta qualsiasi file (revisione della tappa 2).
     */
    private const val MAX_FILE = 8 * 1024 * 1024
    private const val TMP_PREFIX = "cycle-import-"

    suspend fun readPc(context: Context, uri: Uri): SimpleDesignPc.Parsed = withContext(Dispatchers.IO) {
        // Copie rimaste da una lettura interrotta (app chiusa da Android a metà): hanno dati di salute, si tolgono.
        context.cacheDir.listFiles { f -> f.name.startsWith(TMP_PREFIX) }?.forEach { it.delete() }
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            // Prima l'intestazione: un file che non comincia come un `.pc` (o uno ZIP) non si legge nemmeno.
            val head = ByteArray(4)
            if (input.readNBytesCompat(head) < 4) throw SimpleDesignPc.NotRecognized()
            val javaStream = head[0] == 0xAC.toByte() && head[1] == 0xED.toByte()
            val zip = head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
            if (!javaStream && !zip) throw SimpleDesignPc.NotRecognized()
            val out = ByteArrayOutputStream()
            out.write(head)
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_FILE) throw SimpleDesignPc.NotRecognized()
            }
            out.toByteArray()
        } ?: throw SimpleDesignPc.NotRecognized()
        val db = SimpleDesignPc.cloudDb(SimpleDesignPc.unwrap(bytes), maxBytes = 4 * MAX_FILE)
        if (db.size < 100 || String(db, 0, 15, Charsets.US_ASCII) != "SQLite format 3") throw SimpleDesignPc.NotRecognized()
        // Modo di scrittura «WAL» → classico: senza i suoi file a fianco SQLite non lo aprirebbe in sola lettura.
        if (db[18] == 2.toByte()) db[18] = 1
        if (db[19] == 2.toByte()) db[19] = 1
        val tmp = File(context.cacheDir, "$TMP_PREFIX${System.nanoTime()}.db")
        try {
            tmp.writeBytes(db)
            SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { sql ->
                val periods = sql.rawQuery("SELECT * FROM Period", null).use { c ->
                    buildList { while (c.moveToNext()) add(SimpleDesignPc.PeriodRow(c.int("date"), c.int("period"))) }
                }
                val notes = sql.rawQuery("SELECT * FROM Note", null).use { c ->
                    buildList {
                        while (c.moveToNext()) add(
                            SimpleDesignPc.NoteRow(
                                date = c.int("date"),
                                temperature = c.double("temperature"),
                                symptom = c.text("symptom"),
                                mood = c.text("mood"),
                                note = c.text("note"),
                                intimate = c.int("intimate"),
                                condom = c.int("condom"),
                                sextimes = c.int("sextimes"),
                                organsm = c.int("organsm"),
                                masturbate = c.int("masturbate"),
                            ),
                        )
                    }
                }
                SimpleDesignPc.parse(periods, notes)
            }
        } finally {
            // Il database copiato ha dati di salute: si cancella sempre, anche se la lettura viene annullata.
            withContext(NonCancellable) { tmp.delete() }
        }
    }

    /** Legge fino a riempire [b] (o alla fine del file); `readNBytes` c'è solo da Android 13. */
    private fun java.io.InputStream.readNBytesCompat(b: ByteArray): Int {
        var got = 0
        while (got < b.size) {
            val n = read(b, got, b.size - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    // Colonne che una versione dell'altra app potrebbe non avere: valore vuoto invece di un errore.
    private fun Cursor.int(name: String): Int = getColumnIndex(name).let { if (it < 0 || isNull(it)) 0 else getInt(it) }
    private fun Cursor.double(name: String): Double = getColumnIndex(name).let { if (it < 0 || isNull(it)) 0.0 else getDouble(it) }
    private fun Cursor.text(name: String): String = getColumnIndex(name).let { if (it < 0 || isNull(it)) "" else getString(it).orEmpty() }
}
