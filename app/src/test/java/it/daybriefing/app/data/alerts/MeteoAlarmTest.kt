package it.daybriefing.app.data.alerts

import it.daybriefing.app.model.AlertLevel
import it.daybriefing.app.model.HazardType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MeteoAlarmTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val rome = ZoneId.of("Europe/Rome")
    private val now = ZonedDateTime.of(2026, 11, 10, 19, 30, 0, 0, rome)

    private fun warning(area: String, level: String, type: String, onset: String, expires: String, msgType: String = "Alert") = """
        {"alert": {"msgType": "$msgType", "status": "Actual", "info": [
          {"language": "it-IT", "onset": "$onset", "expires": "$expires", "web": "https://meteoalarm.org/x",
           "area": [{"areaDesc": "$area"}],
           "parameter": [{"valueName": "awareness_level", "value": "$level"}, {"valueName": "awareness_type", "value": "$type"}]}
        ]}}
    """.trimIndent()

    private fun feed(vararg w: String) =
        MeteoAlarmParser.parse(json.decodeFromString(MaFeedDto.serializer(), """{"warnings": [${w.joinToString(",")}]}"""))

    private val sample by lazy {
        feed(
            // In corso oggi in Emilia-Romagna
            warning("Emilia e Romagna", "3; orange; Severe", "10; Rain", "2026-11-10T01:00:00+01:00", "2026-11-11T00:59:00+01:00"),
            // Domani in Emilia-Romagna
            warning("Emilia e Romagna", "4; red; Extreme", "3; Thunderstorm", "2026-11-11T13:00:00+01:00", "2026-11-11T23:59:00+01:00"),
            // Già scaduta
            warning("Emilia e Romagna", "2; yellow; Moderate", "4; Fog", "2026-11-08T02:00:00+01:00", "2026-11-08T07:59:00+01:00"),
            // Verde: da ignorare
            warning("Emilia e Romagna", "1; green; Minor", "1; Wind", "2026-11-10T00:00:00+01:00", "2026-11-11T00:00:00+01:00"),
            // Annullata: da ignorare
            warning("Emilia e Romagna", "3; orange; Severe", "1; Wind", "2026-11-10T00:00:00+01:00", "2026-11-11T00:00:00+01:00", msgType = "Cancel"),
            // Dopodomani: fuori dalla panoramica
            warning("Emilia e Romagna", "3; orange; Severe", "1; Wind", "2026-11-12T13:00:00+01:00", "2026-11-12T23:59:00+01:00"),
            // Altra regione
            warning("Liguria", "3; orange; Severe", "10; Rain", "2026-11-10T01:00:00+01:00", "2026-11-12T00:59:00+01:00"),
        )
    }

    @Test
    fun parserSkipsGreenAndCancelled() {
        assertEquals(5, sample.size)
        assertTrue(sample.none { it.level == AlertLevel.NONE })
    }

    @Test
    fun regionNameVariantsMatch() {
        for (name in listOf("Emilia-Romagna", "Emilia e Romagna", "emilia romagna")) {
            val alerts = AlertMatcher.alertsFor(AlertPlace(name, "IT", null), sample, now)
            assertEquals("region '$name'", 2, alerts.size)
        }
    }

    @Test
    fun todayAndTomorrowAreSeparated_expiredAndLaterDropped() {
        val alerts = AlertMatcher.alertsFor(AlertPlace("Emilia-Romagna", "IT", null), sample, now)
        val today = alerts.single { it.today }
        assertEquals(AlertLevel.ORANGE, today.level)
        assertEquals(HazardType.RAIN, today.hazard)
        val tomorrow = alerts.single { !it.today }
        assertEquals(AlertLevel.RED, tomorrow.level)
        assertEquals(HazardType.THUNDERSTORM, tomorrow.hazard)
    }

    /** Revisione 116: con l'app aperta le allerte calcolate al download devono seguire l'ora di adesso. */
    @Test
    fun currentDropsEndedAlertsAndMovesTomorrowToToday() {
        val alerts = AlertMatcher.alertsFor(AlertPlace("Emilia-Romagna", "IT", null), sample, now)
        // Un'ora dopo la fine di quella di oggi (00:59 dell'11): resta solo quella che era di domani, ora di oggi.
        val later = ZonedDateTime.of(2026, 11, 11, 2, 0, 0, 0, rome)
        val current = AlertMatcher.current(alerts, later)
        val only = current.single()
        assertEquals(AlertLevel.RED, only.level)
        assertTrue(only.today)
        // Finita anche quella: niente.
        assertTrue(AlertMatcher.current(alerts, ZonedDateTime.of(2026, 11, 12, 0, 0, 0, 0, rome)).isEmpty())
        // Con l'ora del download non cambia niente.
        assertEquals(alerts, AlertMatcher.current(alerts, now))
    }

    @Test
    fun otherRegionsAndCountriesGetNothing() {
        assertTrue(AlertMatcher.alertsFor(AlertPlace("Lombardia", "IT", null), sample, now).isEmpty())
        // Una città francese non prende le allerte italiane anche se il feed fosse sbagliato.
        assertTrue(AlertMatcher.alertsFor(AlertPlace("Provence-Alpes-Côte d'Azur", "FR", null, listOf("Nice", "Alpes-Maritimes")), sample, now).isEmpty())
    }

    private fun areaFeed(vararg areas: String) = feed(
        *areas.map { warning(it, "2; yellow; Moderate", "1; Wind", "2026-11-10T01:00:00+01:00", "2026-11-11T00:59:00+01:00") }.toTypedArray(),
    )

    @Test
    fun germanKreisAndStadt() {
        val f = areaFeed("Stadt München", "Kreis Harburg")
        val munich = AlertPlace("Bavaria", "DE", "Germany", listOf("Munich", "Upper Bavaria", "München", "Kreisfreie Stadt München"), listOf("Bayern"))
        assertEquals(1, AlertMatcher.alertsFor(munich, f, now).size)
        val berlin = AlertPlace("Berlin", "DE", "Germany", listOf("Berlin"), listOf("Berlin"))
        assertTrue(AlertMatcher.alertsFor(berlin, f, now).isEmpty())
    }

    @Test
    fun frenchDepartement() {
        val f = areaFeed("Var", "Paris", "Corse-du-Sud")
        val paris = AlertPlace("Île-de-France", "FR", "France", listOf("Paris", "Département de Paris"))
        assertEquals(1, AlertMatcher.alertsFor(paris, f, now).size)
        val toulon = AlertPlace("Provence-Alpes-Côte d'Azur", "FR", "France", listOf("Toulon", "Département du Var"))
        assertEquals(1, AlertMatcher.alertsFor(toulon, f, now).size)
        val lyon = AlertPlace("Auvergne-Rhône-Alpes", "FR", "France", listOf("Lyon", "Rhône"))
        assertTrue(AlertMatcher.alertsFor(lyon, f, now).isEmpty())
    }

    @Test
    fun ukRegionsDoNotMatchWholeCountry() {
        val f = areaFeed("London & South East England | East of England")
        val london = AlertPlace("England", "GB", "United Kingdom", listOf("London", "Greater London"), listOf("England"))
        assertEquals(1, AlertMatcher.alertsFor(london, f, now).size)
        val manchester = AlertPlace("England", "GB", "United Kingdom", listOf("Manchester", "Greater Manchester"), listOf("England"))
        assertTrue(AlertMatcher.alertsFor(manchester, f, now).isEmpty())
    }

    @Test
    fun spanishCoastAreas() {
        val f = areaFeed("Litoral de Barcelona")
        val bcn = AlertPlace("Catalonia", "ES", "Spain", listOf("Barcelona", "Província de Barcelona"), listOf("Catalunya"))
        assertEquals(1, AlertMatcher.alertsFor(bcn, f, now).size)
    }

    @Test
    fun oldSavedCitiesWithoutCountryCodeStillMatch() {
        assertFalse(AlertMatcher.alertsFor(AlertPlace("Liguria", null, "Italia"), sample, now).isEmpty())
    }

    @Test
    fun englishAndGermanRegionNames() {
        assertEquals(RegionNames.equivalents("Lombardia"), RegionNames.equivalents("Lombardy"))
        assertEquals(RegionNames.equivalents("Trentino-Alto Adige/Südtirol"), RegionNames.equivalents("Trentino Alto Adige"))
    }
}
