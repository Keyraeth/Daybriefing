package it.daybriefing.app.health

import it.daybriefing.app.data.health.CycleDay
import it.daybriefing.app.data.health.CycleDayCodec
import it.daybriefing.app.data.health.CycleMood
import it.daybriefing.app.data.health.CycleSymptom
import it.daybriefing.app.data.health.formatTemperature
import it.daybriefing.app.data.health.parseTemperature
import it.daybriefing.app.data.health.temperatureChars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Diario del ciclo (23/11/2026): i dati di un giorno si salvano come testo e tornano uguali. */
class CycleDiaryTest {
    private val d = LocalDate.of(2026, 11, 23)

    @Test
    fun symptomsAndMoodsGoThroughTheTextAndBack() {
        val symptoms = mapOf(CycleSymptom.HEADACHE to 3, CycleSymptom.CRAMPS to 4, CycleSymptom.MUCUS_EGG_WHITE to 1)
        val moods = setOf(CycleMood.HAPPY, CycleMood.SLEEPY)
        assertEquals(symptoms, CycleDayCodec.decodeSymptoms(CycleDayCodec.encodeSymptoms(symptoms)))
        assertEquals(moods, CycleDayCodec.decodeMoods(CycleDayCodec.encodeMoods(moods)))
    }

    @Test
    fun unknownNamesAndBadLevelsAreIgnoredOrClamped() {
        // Nomi di versioni future o testo rovinato: si salta la voce, il resto si legge.
        assertEquals(
            mapOf(CycleSymptom.NAUSEA to 4, CycleSymptom.ACNE to 1),
            CycleDayCodec.decodeSymptoms("NAUSEA:9,SCONOSCIUTO:2,ACNE:0,HEADACHE:x,"),
        )
        assertEquals(setOf(CycleMood.SAD), CycleDayCodec.decodeMoods("SAD,FUTURO,,"))
        assertEquals(emptyMap<CycleSymptom, Int>(), CycleDayCodec.decodeSymptoms(""))
    }

    @Test
    fun encodingIsStableWhateverTheOrder() {
        // Stesso giorno, stesso testo: serve a riconoscere i doppioni dell'importazione.
        val a = CycleDayCodec.encodeSymptoms(mapOf(CycleSymptom.NAUSEA to 2, CycleSymptom.ACNE to 1))
        val b = CycleDayCodec.encodeSymptoms(mapOf(CycleSymptom.ACNE to 1, CycleSymptom.NAUSEA to 2))
        assertEquals(a, b)
    }

    @Test
    fun temperatureIsReadWithCommaOrDotAndShownWithoutTrailingZeros() {
        assertEquals(36.45, parseTemperature("36,45")!!, 0.0)
        assertEquals(36.5, parseTemperature(" 36.5 ")!!, 0.0)
        assertEquals(null, parseTemperature(""))
        assertEquals(null, parseTemperature("3,6"))
        assertEquals(null, parseTemperature("36,4,5"))
        assertEquals("36,3", formatTemperature(36.3, java.util.Locale.ITALY))
        assertEquals("37", formatTemperature(37.0, java.util.Locale.ITALY))
        assertEquals("36.45", formatTemperature(36.45, java.util.Locale.UK))
        // Telefono in persiano o in arabo (revisione della tappa 3): cifre 0-9 nel campo, e le loro si leggono.
        val persian = formatTemperature(36.45, java.util.Locale.forLanguageTag("fa"))
        assertTrue(persian.all { it in '0'..'9' || it == ',' || it == '.' })
        assertEquals(36.45, parseTemperature(persian)!!, 0.0)
        assertEquals(36.5, parseTemperature("۳۶٫۵")!!, 0.0)
        assertEquals(36.5, parseTemperature("٣٦٫٥")!!, 0.0)
        assertEquals("36,5", "3 6,5 °C".temperatureChars())
        assertEquals("۳۶٫۵", "۳۶٫۵".temperatureChars())
    }

    @Test
    fun emptyDayIsRecognised() {
        assertTrue(CycleDay(d).isEmpty)
        assertFalse(CycleDay(d, flow = 2).isEmpty)
        assertFalse(CycleDay(d, temperature = 36.4).isEmpty)
        assertFalse(CycleDay(d, sex = 1).isEmpty)
        assertFalse(CycleDay(d, masturbation = true).isEmpty)
        assertFalse(CycleDay(d, note = "  appunto ").isEmpty)
        assertTrue(CycleDay(d, note = "   ").isEmpty)
    }

    @Test
    fun mergingKeepsWhatIsAlreadyThereAndAddsTheRest() {
        // Importando sopra un giorno già scritto non si perde niente di quello che c'era.
        val mine = CycleDay(d, flow = 2, symptoms = mapOf(CycleSymptom.HEADACHE to 2), note = "mia nota")
        val other = CycleDay(
            d, flow = 4, symptoms = mapOf(CycleSymptom.HEADACHE to 4, CycleSymptom.NAUSEA to 1), moods = setOf(CycleMood.SAD),
            temperature = 36.5, sex = 1, protectedSex = false, note = "altra",
        )
        val merged = mine.mergedWith(other)
        assertEquals(2, merged.flow)
        assertEquals(mapOf(CycleSymptom.HEADACHE to 2, CycleSymptom.NAUSEA to 1), merged.symptoms)
        assertEquals(setOf(CycleMood.SAD), merged.moods)
        assertEquals(36.5, merged.temperature!!, 0.0)
        assertEquals(1, merged.sex)
        assertEquals(false, merged.protectedSex)
        assertEquals("mia nota\naltra", merged.note)
        // Unire lo stesso giorno due volte non cambia niente.
        assertEquals(merged, merged.mergedWith(other))
    }

    @Test
    fun aShortNoteIsNotLostInsideAWordOfTheOtherNote() {
        // Revisione della tappa 1: «testa» stava dentro «Mal di testa forte» e la nota importata spariva.
        val mine = CycleDay(d, note = "Mal di testa forte, presa l'aspirina")
        val merged = mine.mergedWith(CycleDay(d, note = "testa"))
        assertEquals("Mal di testa forte, presa l'aspirina\ntesta", merged.note)
        assertEquals(merged, merged.mergedWith(CycleDay(d, note = "testa")))
        // Note di più righe già presenti: niente doppioni.
        val twoLines = CycleDay(d, note = "uno\ndue")
        assertEquals(twoLines, twoLines.mergedWith(CycleDay(d, note = "uno\ndue")))
    }
}
