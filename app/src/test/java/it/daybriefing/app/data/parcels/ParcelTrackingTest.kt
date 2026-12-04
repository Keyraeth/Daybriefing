package it.daybriefing.app.data.parcels

import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.prices.PricePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ParcelTrackingTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val today = LocalDate.of(2026, 11, 13)
    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()
    private fun ids(list: List<Carrier>) = list.map { it.id }

    // ---- Riconoscimento del corriere ----

    @Test fun postalFormatChecksDigitAndPrefersOriginThenOwnCountry() {
        assertTrue(Carriers.s10Valid("RR123456785IT"))
        assertFalse(Carriers.s10Valid("RR123456784IT"))
        assertEquals(listOf("cainiao", "poste_it"), ids(Carriers.detect("RR123456785CN", "IT")).take(2))
        assertEquals("royal_mail", Carriers.detect("rr 123 456 785 gb", "IT").first().id)
    }

    @Test fun uniqueFormatsWinOverGenericNumbers() {
        assertEquals("ups", Carriers.detect("1Z 999 AA1 01 2345 6784", "IT").first().id)
        assertEquals("amazon", Carriers.detect("TBA123456789012", "DE").first().id)
        assertEquals("cainiao", Carriers.detect("LP00123456789012", "IT").first().id)
        assertEquals("dhl", Carriers.detect("JJD000390007891234", "IT").first().id)
        assertEquals("usps", Carriers.detect("9400 1000 0000 0000 0000 00", "US").first().id)
    }

    /** Corrieri aggiunti il 24/11/2026 (scelta dell'utente del 21/11/2026, «Più corrieri»). */
    @Test fun carriersAddedForEuropeAndChina() {
        assertEquals("packeta", Carriers.detect("Z 123 456 7890", "CZ").first().id)
        assertEquals("packeta", Carriers.detect("Z1234567890", "IT").first().id)
        assertEquals("4px", Carriers.detect("4PX3000123456789CN", "IT").first().id)
        // 13 cifre in Romania: prima FAN Courier; in Italia restano prima Poste e SDA.
        assertEquals("fan_courier", Carriers.detect("1234567890123", "RO").first().id)
        assertTrue(Carriers.detect("1234567890123", "IT").first().id in setOf("poste_it", "sda"))
        // Posta croata dal formato postale.
        assertEquals("hrvatska_posta", Carriers.detect("RR123456785HR", "IT").first().id)
        // Riconosciuti dal link.
        assertEquals("packeta", Carriers.fromLink("https://tracking.packeta.com/it/Z1234567890")?.id)
        assertEquals("inpost", Carriers.fromLink("https://www.yodel.co.uk/tracking/JD0002200000000000")?.id)
        assertEquals("venipak", Carriers.fromLink("https://venipak.com/tracking/track/1234567/")?.id)
        // Ogni corriere ha un id unico e una pagina con il numero dentro.
        assertEquals(Carriers.all.size, Carriers.all.map { it.id }.toSet().size)
        Carriers.all.forEach { c -> assertTrue(c.id, c.url("ABC123", "IT").contains("ABC123")) }
        assertTrue(Carriers.byId("inpost")!!.url("ABC123", "GB").startsWith("https://inpost.co.uk/"))
    }

    /**
     * Amazon in Italia: «IT» + 10 cifre (scelta dell'utente del 24/11/2026, forma vista su un solo pacco vero). È un
     * numero «possibile», non sicuro: si riconosce incollandolo, ma da un testo condiviso non si propone da solo.
     */
    @Test fun amazonItalianNumbers() {
        assertEquals("amazon", Carriers.detect("IT1234567890", "IT").first().id)
        assertEquals("amazon", Carriers.detect("it 1234567890", "DE").first().id)
        assertTrue(Carriers.detect("IT123456789", "IT").none { it.id == "amazon" })
        assertTrue(Carriers.detect("IT12345678901", "IT").none { it.id == "amazon" })
        assertNull(Carriers.find("Il tuo pacco IT1234567890 è in viaggio", "IT", sure = true))
        assertEquals("IT1234567890", Carriers.find("Il tuo pacco IT1234567890 è in viaggio", "IT")!!.number)
        // «I miei ordini» del sito Amazon del paese del numero, altrimenti del paese dell'utente.
        assertEquals("https://www.amazon.it/gp/css/order-history", Carriers.amazonOrders("IT1234567890", "IT"))
        assertEquals("https://www.amazon.de/gp/css/order-history", Carriers.amazonOrders("DE1234567890", "IT"))
        assertEquals("https://www.amazon.co.uk/gp/css/order-history", Carriers.amazonOrders("UK1234567890", "IT"))
        assertEquals("https://www.amazon.co.uk/gp/css/order-history", Carriers.amazonOrders("TBA123456789012", "GB"))
        assertEquals("https://www.amazon.com/gp/css/order-history", Carriers.amazonOrders("TBA123456789012", "US"))
        assertEquals("https://www.amazon.nl/gp/css/order-history", Carriers.amazonOrders("TBA123456789012", "NL"))
    }

    /**
     * Amazon negli altri paesi europei (richiesta dell'utente del 24/11/2026): sigla del paese + 10 cifre, come
     * «UK2001003586» nella documentazione di Amazon Shipping e «DE…» per la Germania. Negli Stati Uniti non c'è «US…»:
     * lì sono i TBA, già riconosciuti. La pagina pubblica di tracciamento resta quella di prima (paese dell'utente).
     */
    @Test fun amazonEuropeanNumbers() {
        listOf("DE", "FR", "ES", "UK", "NL", "BE", "PL", "SE", "AT", "IE").forEach { cc ->
            assertEquals(cc, "amazon", Carriers.detect("${cc}1234567890", "IT").first().id)
        }
        assertTrue(Carriers.detect("US1234567890", "US").none { it.id == "amazon" })
        assertTrue(Carriers.detect("GB1234567890", "GB").none { it.id == "amazon" })
        assertEquals("https://track.amazon.it/tracking/DE1234567890", Carriers.byId("amazon")!!.url("DE1234567890", "IT"))
    }

    @Test fun ambiguousNumbersListLocalCarriersFirst() {
        // 12 cifre: in Italia prima i corrieri italiani, poi quelli presenti ovunque.
        val it = ids(Carriers.detect("123456789012", "IT"))
        assertTrue(it.indexOf("brt") < it.indexOf("fedex"))
        assertTrue("dhl" in it && "poste_it" in it)
        val de = ids(Carriers.detect("123456789012", "DE"))
        assertTrue(de.indexOf("gls") < de.indexOf("brt"))
        assertEquals("dpd", Carriers.detect("12345678901234", "DE").first().id)
        assertTrue(Carriers.detect("ABC", "IT").isEmpty())
        assertTrue(Carriers.detect("ordine", "IT").isEmpty())
    }

    @Test fun findsNumberOrCarrierLinkInSharedText() {
        val mail = "Ciao! Il tuo ordine è stato spedito con UPS. Numero di tracciamento: 1Z999AA10123456784. Grazie"
        val f = Carriers.find(mail, "IT", sure = true)!!
        assertEquals("1Z999AA10123456784", f.number)
        assertEquals("ups", f.carriers.first().id)
        assertNull(f.link)
        val link = Carriers.find("Segui qui https://www.poste.it/cerca/index.html#/risultati-spedizioni/RR123456785IT", "IT", sure = true)!!
        assertEquals("poste_it", link.carriers.first().id)
        assertEquals("RR123456785IT", link.number)
        assertTrue(link.link!!.startsWith("https://www.poste.it/"))
        // Un testo qualsiasi non diventa una spedizione; un numero solo possibile sì, ma non tra le proposte sicure.
        assertNull(Carriers.find("Riunione alle 10 in sala 2", "IT", sure = true))
        assertNull(Carriers.find("Codice 123456789012", "IT", sure = true))
        assertEquals("123456789012", Carriers.find("Codice 123456789012", "IT")!!.number)
        // Condiviso solo un numero lungo (Cainiao di AliExpress): si propone; un telefono da solo no.
        assertEquals("181032650845788159", Carriers.find(" 181032650845788159\n", "IT", sure = true)!!.number)
        assertNull(Carriers.find("+39 333 1234567", "IT", sure = true))
        // Link di un corriere che non conosciamo: lo si legge così com'è.
        val other = Carriers.find("https://tracking.esempio.com/t/ABCD", "IT")!!
        assertEquals("", other.number)
        assertEquals("https://tracking.esempio.com/t/ABCD", other.link)
    }

    @Test fun pagesOfEveryCarrierHaveTheNumber() {
        Carriers.all.forEach { c ->
            val url = c.url("RR123456785IT", "IT")
            assertTrue(c.id, url.startsWith("https://") && "RR123456785IT" in url)
        }
        assertEquals(Carriers.all.size, Carriers.all.map { it.id }.toSet().size)
        assertEquals("ups", Carriers.fromLink("https://www.ups.com/track?tracknum=1Z")?.id)
        assertEquals("amazon", Carriers.fromLink("https://track.amazon.it/tracking/TBA1")?.id)
        assertNull(Carriers.fromLink("https://www.amazon.it/dp/B000"))
    }

    // ---- Lettura dello stato ----

    @Test fun wordsOfManyLanguages() {
        assertEquals(ParcelStatus.DELIVERED, TrackingText.classify("Consegnato al destinatario"))
        assertEquals(ParcelStatus.DELIVERED, TrackingText.classify("Delivered, Front Door/Porch"))
        assertEquals(ParcelStatus.DELIVERED, TrackingText.classify("Die Sendung wurde zugestellt."))
        assertEquals(ParcelStatus.DELIVERED, TrackingText.classify("Votre colis est livré"))
        assertEquals(ParcelStatus.OUT_FOR_DELIVERY, TrackingText.classify("In consegna"))
        assertEquals(ParcelStatus.OUT_FOR_DELIVERY, TrackingText.classify("Out for Delivery"))
        assertEquals(ParcelStatus.OUT_FOR_DELIVERY, TrackingText.classify("En reparto"))
        assertEquals(ParcelStatus.PROBLEM, TrackingText.classify("Tentata consegna: destinatario assente"))
        assertEquals(ParcelStatus.PROBLEM, TrackingText.classify("Delivery attempted - no one available"))
        assertEquals(ParcelStatus.PICKUP, TrackingText.classify("Pronto per il ritiro presso il Punto Poste"))
        assertEquals(ParcelStatus.DELIVERED, TrackingText.classify("Ritirato dal destinatario presso il punto di ritiro"))
        assertEquals(ParcelStatus.TRANSIT, TrackingText.classify("Arrivata al centro operativo di Bologna"))
        assertEquals(ParcelStatus.TRANSIT, TrackingText.classify("Spedizione consegnata al corriere"))
        assertEquals(ParcelStatus.INFO, TrackingText.classify("Shipping label created, USPS awaiting item"))
        // Previsioni: non è ancora consegnato.
        assertTrue(TrackingText.classify("Sarà consegnato domani") != ParcelStatus.DELIVERED)
        assertTrue(TrackingText.classify("Expected to be delivered by Friday") != ParcelStatus.DELIVERED)
        assertEquals(ParcelStatus.UNKNOWN, TrackingText.classify("Chi siamo"))
    }

    @Test fun timelineInRowsNewestFirst() {
        val rows = listOf(
            "13/11/2026 09:12\nIn consegna\nMilano",
            "12/11/2026 22:40\nPartita dal centro di smistamento\nBologna",
            "11/11/2026 15:03\nSpedizione presa in carico",
        )
        val text = "Spedizione RR123456785IT\nStato: in consegna\n" + rows.joinToString("\n") + "\nAssistenza clienti"
        val r = TrackingText.read(text, rows + listOf(rows.joinToString("\n")), "RR123456785IT", today, zone)
        assertTrue(r.found)
        assertEquals(ParcelStatus.OUT_FOR_DELIVERY, r.status)
        assertEquals(3, r.events.size)
        assertEquals(at(2026, 11, 13, 9, 12), r.events[0].at)
        assertEquals("In consegna · Milano", r.events[0].text)
        assertEquals(ParcelStatus.TRANSIT, r.events[1].status)
    }

    @Test fun oldestFirstPagesAndTextualDatesInEnglish() {
        val rows = listOf(
            "November 10, 2026 4:05 pm  Shipping label created",
            "November 11, 2026 8:30 am  Departed facility, MEMPHIS TN",
            "November 12, 2026 11:47 am  Delivered, Front Door",
        )
        val r = TrackingText.read("Tracking 9400100000000000000000\n" + rows.joinToString("\n"), rows, "9400100000000000000000", today, zone, monthFirst = true)
        assertEquals(ParcelStatus.DELIVERED, r.status)
        assertEquals(at(2026, 11, 12, 11, 47), r.events.first().at)
        assertEquals(at(2026, 11, 10, 16, 5), r.events.last().at)
    }

    @Test fun dayHeadersWithTimesOnlyAndGermanWords() {
        val text = "Sendung 00340434161094042557\nMittwoch, 12. November 2026\n18:20\nDie Sendung wurde im Zustellfahrzeug geladen\nDonnerstag, 13. November 2026\n10:02\nDie Sendung wurde zugestellt."
        val rows = listOf("10:02\nDie Sendung wurde zugestellt.", "18:20\nDie Sendung wurde im Zustellfahrzeug geladen")
        val r = TrackingText.read(text, rows, "00340434161094042557", today, zone)
        assertEquals(ParcelStatus.DELIVERED, r.status)
        assertEquals(at(2026, 11, 13, 10, 2), r.events[0].at)
        assertEquals(at(2026, 11, 12, 18, 20), r.events[1].at)
    }

    @Test fun plainTextLinesWhenThePageHasNoUsefulRows() {
        val text = """
            Traccia spedizione
            Numero: 1Z999AA10123456784
            13/11/2026 07:55 Out for delivery
            12/11/2026 21:10 Arrived at facility
            Domande frequenti: cosa succede se il pacco viene consegnato in ritardo?
        """.trimIndent()
        val r = TrackingText.read(text, emptyList(), "1Z999AA10123456784", today, zone)
        assertEquals(ParcelStatus.OUT_FOR_DELIVERY, r.status)
        assertEquals(2, r.events.size)
    }

    @Test fun numberWrittenInGroupsIsRecognised() {
        val f = Carriers.find("1Z 999 AA1 01 2345 6784", "IT")!!
        assertEquals("1Z999AA10123456784", f.number)
        assertEquals("ups", f.carriers.first().id)
    }

    @Test fun blockWithManyUpdatesIsSplitByLines() {
        // Un solo elemento con tutti i passaggi (nessuna riga più piccola): si leggono le righe del testo.
        val block = "13/11/2026 07:55 In consegna\n12/11/2026 21:10 Arrivata al centro di Milano\n11/11/2026 10:00 Spedizione registrata"
        val r = TrackingText.read("Spedizione RR123456785IT\n$block", listOf(block), "RR123456785IT", today, zone)
        assertEquals(3, r.events.size)
        assertEquals(ParcelStatus.OUT_FOR_DELIVERY, r.status)
    }

    @Test fun aliexpressNumbersAlsoProposeCainiao() {
        assertTrue("cainiao" in ids(Carriers.detect("181032650845788159", "IT")))
    }

    @Test fun brtOnlyForTheTwelveDigitsItsPageAccepts() {
        // vas.brt.it legge solo numeri di spedizione di 12 cifre: per gli altri BRT non si propone (prima da 11 a 19
        // cifre, e un numero AliExpress di 18 cifre in Italia partiva da BRT invece che da Cainiao).
        assertTrue("brt" in ids(Carriers.detect("123456789012", "IT")))
        for (n in listOf("12345678901", "1234567890123", "12345678901234", "181032650845788159", "1234567890123456789")) {
            assertFalse(n, "brt" in ids(Carriers.detect(n, "IT")))
        }
        assertEquals("cainiao", Carriers.detect("181032650845788159", "IT").first().id)
    }

    @Test fun cainiaoDataBecomesUpdates() {
        val body = """{"module":[{"mailNo":"181032650845788159","status":"DELIVERING","detailList":[
            {"time":1794564600000,"timeStr":"2026-11-13 18:10:00","timeZone":"GMT+1","desc":"Package arrived at facility of the local delivery company","standerdDesc":"In attesa del transito all'ufficio di consegna finale","actionCode":"TD_TRANS_ARRIVE_DCP"},
            {"time":1794481246000,"desc":"Import customs clearance complete","standerdDesc":"Sdoganamento alla dogana di importazione completato","actionCode":"CC_IM_SUCCESS"},
            {"time":1794470154000,"desc":"At destination country/region","standerdDesc":"Consegnato dall'ufficio linehaul","actionCode":"LH_HO_OUT_SUCCESS"},
            {"time":1794283193000,"desc":"Last-mile delivery forecast","standerdDesc":"Gestore aggiornato","actionCode":"LAST_MILE_ASN_NOTIFY"},
            {"time":1794186840000,"timeStr":"2026-11-06 22:14:00","timeZone":"GMT+8","desc":"Accepted by carrier","standerdDesc":"Ricevuto dalla società di logistica","actionCode":"PU_PICKUP_SUCCESS"}
        ]}],"success":true}"""
        val r = CainiaoTracking.parse(body)
        assertTrue(r.found)
        assertEquals(5, r.events.size)
        // Evento in Italia: 18:10 ora italiana (il campo time lo darebbe alle 11:10).
        assertEquals(at(2026, 11, 13, 18, 10), r.events.first().at)
        assertEquals(java.time.Instant.parse("2026-11-06T14:14:00Z").toEpochMilli(), r.events.last().at)
        assertEquals("In attesa del transito all'ufficio di consegna finale", r.events.first().text)
        assertEquals(ParcelStatus.TRANSIT, r.status)
        assertTrue(r.events.none { it.status == ParcelStatus.DELIVERED })
        // Numero sconosciuto: nessun passaggio.
        assertFalse(CainiaoTracking.parse("""{"module":[{"mailNo":"123","mailNoSource":"EXTERNAL","detailList":[]}],"success":true}""").found)
        assertFalse(CainiaoTracking.parse("not json").found)
    }

    @Test fun pageWithoutTheNumberIsNotRead() {
        val r = TrackingText.read("Traccia la tua spedizione\nInserisci il codice", emptyList(), "RR123456785IT", today, zone)
        assertFalse(r.found)
        assertTrue(r.events.isEmpty())
    }

    // ---- Quando controllare e avvisare ----

    @Test fun checksStopWhenDeliveredOrTooOld() {
        val now = at(2026, 11, 13, 12)
        val day = 24 * 3600_000L
        assertTrue(ParcelPlan.tracking(ParcelStatus.TRANSIT, now - 10 * day, now))
        assertFalse(ParcelPlan.tracking(ParcelStatus.DELIVERED, now - day, now))
        assertFalse(ParcelPlan.tracking(ParcelStatus.TRANSIT, now - 61 * day, now))
        assertTrue(ParcelPlan.due(null, ParcelPlan.NORMAL, now))
        assertFalse(ParcelPlan.due(now - 3600_000L, ParcelPlan.NORMAL, now))
        assertTrue(ParcelPlan.due(now - 2 * 3600_000L, ParcelPlan.NORMAL, now))
    }

    @Test fun priorityParcelsAreCheckedMoreOften() {
        val min = 60_000L
        val parcels = (1L..4L).map { PricePlan.Entry(id = it, createdAt = it * 1000, priority = it == 2L || it == 3L) }
        // Tutte quelle scelte; con "Massima frequenza" tutte.
        assertEquals(setOf(2L, 3L), ParcelPlan.fastIds(parcels, allFast = false))
        assertEquals((1L..4L).toSet(), ParcelPlan.fastIds(parcels, allFast = true))
        assertEquals(15 * min, ParcelPlan.interval(fast = true, fastMinutes = 15, frequency = PriceFrequency.NORMAL))
        assertEquals(60 * min, ParcelPlan.interval(fast = false, fastMinutes = 15, frequency = PriceFrequency.OFTEN))
        assertEquals(120 * min, ParcelPlan.interval(fast = false, fastMinutes = 15, frequency = PriceFrequency.NORMAL))
        assertEquals(30L, ParcelPlan.workerMinutes(anyFast = true, fastMinutes = 30, frequency = PriceFrequency.NORMAL))
        assertEquals(60L, ParcelPlan.workerMinutes(anyFast = false, fastMinutes = 30, frequency = PriceFrequency.OFTEN))
        assertEquals(120L, ParcelPlan.workerMinutes(anyFast = false, fastMinutes = 30, frequency = PriceFrequency.NORMAL))
        // Un po' di anticipo è ammesso (Android non è puntuale).
        assertTrue(ParcelPlan.due(0, 30 * min, 21 * min))
        assertFalse(ParcelPlan.due(0, 30 * min, 15 * min))
    }

    @Test fun inTodayOnlyWhenOutForDeliveryOrDeliveredToday() {
        fun parcel(status: ParcelStatus, eventAt: Long?, checkedAt: Long? = null, deliveredAt: Long? = null) = Parcel(
            id = 1, number = "RR123456785IT", carrier = null, customUrl = null, title = "", status = status,
            events = eventAt?.let { listOf(TrackEvent(it, "x", status)) }.orEmpty(), checkedAt = checkedAt, failures = 0,
            createdAt = 0, deliveredAt = deliveredAt,
        )
        assertTrue(ParcelPlan.arrivingToday(parcel(ParcelStatus.OUT_FOR_DELIVERY, at(2026, 11, 13, 8)), today, zone))
        // "In consegna" di ieri: forse la consegna non è riuscita, non si mostra.
        assertFalse(ParcelPlan.arrivingToday(parcel(ParcelStatus.OUT_FOR_DELIVERY, at(2026, 11, 12, 8)), today, zone))
        // Senza passaggi conta quando si è letto lo stato.
        assertTrue(ParcelPlan.arrivingToday(parcel(ParcelStatus.OUT_FOR_DELIVERY, null, checkedAt = at(2026, 11, 13, 7)), today, zone))
        assertTrue(ParcelPlan.arrivingToday(parcel(ParcelStatus.DELIVERED, at(2026, 11, 13, 11)), today, zone))
        assertFalse(ParcelPlan.arrivingToday(parcel(ParcelStatus.DELIVERED, at(2026, 11, 10, 11), deliveredAt = at(2026, 11, 13, 9)), today, zone))
        assertFalse(ParcelPlan.arrivingToday(parcel(ParcelStatus.TRANSIT, at(2026, 11, 13, 6)), today, zone))
    }

    @Test fun notifiesOnlyNewUpdatesAfterTheFirstRead() {
        val old = listOf(TrackEvent(at(2026, 11, 12, 22), "Partita da Bologna", ParcelStatus.TRANSIT))
        val new = listOf(TrackEvent(at(2026, 11, 13, 9), "In consegna", ParcelStatus.OUT_FOR_DELIVERY)) + old
        val oldKey = ParcelPlan.key(old, ParcelStatus.TRANSIT)
        assertTrue(ParcelPlan.shouldNotify(true, oldKey, ParcelPlan.key(new, ParcelStatus.OUT_FOR_DELIVERY)))
        assertFalse(ParcelPlan.shouldNotify(true, oldKey, ParcelPlan.key(old, ParcelStatus.TRANSIT)))
        // Appena aggiunta: nessun avviso.
        assertFalse(ParcelPlan.shouldNotify(false, null, ParcelPlan.key(new, ParcelStatus.OUT_FOR_DELIVERY)))
        // Senza passaggi conta lo stato; uno stato sconosciuto non avvisa.
        assertTrue(ParcelPlan.shouldNotify(true, null, ParcelPlan.key(emptyList(), ParcelStatus.DELIVERED)))
        assertFalse(ParcelPlan.shouldNotify(true, "x", ParcelPlan.key(emptyList(), ParcelStatus.UNKNOWN)))
    }

    @Test fun readWithoutUpdatesKeepsTheSavedOnes() {
        val saved = listOf(TrackEvent(at(2026, 11, 12, 22), "Partita da Bologna", ParcelStatus.TRANSIT))
        // Pagina caricata a metà (lo stato vicino al numero, i passaggi non ancora): non cancella quelli salvati.
        assertTrue(ParcelPlan.partial(saved, TrackRead(true, emptyList(), ParcelStatus.TRANSIT)))
        // «Consegnato» vale anche da solo: la consegna non deve sparire (dopo, i controlli si fermano).
        assertFalse(ParcelPlan.partial(saved, TrackRead(true, emptyList(), ParcelStatus.DELIVERED)))
        // Mai letti passaggi: lo stato da solo vale (pagine che mostrano solo lo stato).
        assertFalse(ParcelPlan.partial(emptyList(), TrackRead(true, emptyList(), ParcelStatus.DELIVERED)))
        // Passaggi letti: si sostituiscono come sempre.
        val new = listOf(TrackEvent(at(2026, 11, 13, 9), "In consegna", ParcelStatus.OUT_FOR_DELIVERY))
        assertFalse(ParcelPlan.partial(saved, TrackRead(true, new, ParcelStatus.OUT_FOR_DELIVERY)))
    }

    @Test fun summaryOnlyAndFutureDatesIgnored() {
        val text = "Spedizione 1Z999AA10123456784\nConsegnato\nConsegna prevista: 20/11/2026"
        val r = TrackingText.read(text, emptyList(), "1Z999AA10123456784", today, zone)
        assertTrue(r.events.isEmpty())
        assertEquals(ParcelStatus.DELIVERED, r.status)
    }
}
