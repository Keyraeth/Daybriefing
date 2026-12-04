package it.daybriefing.app.data.backup

import it.daybriefing.app.data.Failures
import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.data.db.SubscriptionEntity
import it.daybriefing.app.data.money.Currencies
import it.daybriefing.app.model.DeadlineCategory
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackupRestoreTest {

    private fun name(d: LocalDate) = "daybriefing-$d.json"

    @Test fun keepsLastFiveDaysAndOnePerMonth() {
        val today = LocalDate.of(2026, 11, 16)
        // Un backup al giorno per 200 giorni, dal più recente.
        val files = (0L until 200L).map { name(today.minusDays(it)) }
        val deleted = BackupRetention.toDelete(files) { it }.toSet()
        val kept = files.filter { it !in deleted }.map { BackupRetention.dateOf(it)!! }
        // Gli ultimi 5 giorni...
        assertEquals((0L until 5L).map { today.minusDays(it) }, kept.take(BackupRetention.RECENT))
        // ...poi l'ultimo di ogni mese: novembre (11), ottobre (31), settembre (30), agosto, luglio, giugno.
        assertEquals(
            listOf(
                LocalDate.of(2026, 11, 11), LocalDate.of(2026, 10, 31), LocalDate.of(2026, 9, 30),
                LocalDate.of(2026, 8, 31), LocalDate.of(2026, 7, 31), LocalDate.of(2026, 6, 30),
            ),
            kept.drop(BackupRetention.RECENT),
        )
    }

    @Test fun sameDayKeepsOnlyTheNewestAndOtherFilesAreLeftAlone() {
        val day = LocalDate.of(2026, 11, 16)
        // Drive: due backup lo stesso giorno (il primo è il più nuovo) e un file fatto a mano con un altro nome.
        val files = listOf("new" to name(day), "old" to name(day), "manual" to "daybriefing-backup-2026-11-16.json")
        assertEquals(listOf("old" to name(day)), BackupRetention.toDelete(files) { it.second })
        assertNull(BackupRetention.dateOf("daybriefing-backup-2026-11-16.json"))
        assertEquals(day, BackupRetention.dateOf(name(day)))
    }

    @Test fun partsInTheDriveDescriptionRoundTrip() {
        val parts = setOf(BackupPart.NOTES, BackupPart.WEATHER, BackupPart.MOOD)
        assertEquals("WEATHER,MOOD,NOTES", BackupPart.encode(parts))
        assertEquals(parts, BackupPart.decode(BackupPart.encode(parts)))
        assertEquals(setOf(BackupPart.NOTES), BackupPart.decode("NOTES,SOMETHING_NEW"))
        assertNull(DriveFile("1", "daybriefing-2026-11-16.json").parts)
        assertEquals(parts, DriveFile("1", "x", description = BackupPart.encode(parts)).parts)
    }

    private fun deadline(id: Long, title: String, category: DeadlineCategory = DeadlineCategory.SUBSCRIPTION) =
        DeadlineEntity(id = id, title = title, dueEpochDay = 0, notifyDaysBefore = 3, repeatMonths = 1, category = category.name)

    private fun sub(id: Long, name: String, deadlineId: Long?, deletedAt: Long? = null) =
        SubscriptionEntity(id = id, name = name, cents = 999, currency = "EUR", deadlineId = deadlineId, deletedAt = deletedAt)

    @Test fun aDeletedSubscriptionNeverTakesTheDeadlineOfALiveOneWithTheSameName() {
        val deadlines = listOf(deadline(1, "Netflix · 9,99 €"))
        // Scadenze da un backup di prima dell'eliminazione: la 1 sembra ancora di quello eliminato.
        val stillPointing = relinkSubscriptions(listOf(sub(10, "Netflix", 1, deletedAt = 5L), sub(11, "Netflix", 99)), deadlines)
        assertEquals(listOf(11L to 1L), stillPointing.map { it.id to it.deadlineId })
        // Tutti e due scollegati, quello eliminato viene prima nell'elenco.
        val bothBroken = relinkSubscriptions(listOf(sub(10, "Netflix", 98, deletedAt = 5L), sub(11, "Netflix", 99)), deadlines)
        assertEquals(listOf(11L to 1L), bothBroken.map { it.id to it.deadlineId })
    }

    @Test fun subscriptionsFindTheirDeadlineAgainAfterAPartialRestore() {
        val deadlines = listOf(
            deadline(1, "Netflix · 9,99 €"),
            deadline(2, "Spotify · 10,99 €"),
            deadline(3, "Bollo auto", DeadlineCategory.entries.first { it != DeadlineCategory.SUBSCRIPTION }),
        )
        val subs = listOf(
            sub(10, "Netflix", 1), // collegato bene: non cambia
            sub(11, "Spotify", 1), // punta alla scadenza di Netflix: ritrova la sua
            sub(12, "Disney+", 3), // la sua scadenza non c'è più (e la 3 è di un altro tipo): collegamento tolto
        )
        val changed = relinkSubscriptions(subs, deadlines).associate { it.id to it.deadlineId }
        assertEquals(mapOf(11L to 2L, 12L to null), changed)
    }

    // 23/11/2026: una spesa ricorrente finita lascia la sua scadenza completata («Mutuo · …»). Ripristinando solo le
    // Spese da un backup in cui il mutuo era ancora attivo, non deve ricollegarsi a quella: il promemoria non tornerebbe.
    @Test fun aCompletedDeadlineIsNotTakenAgain() {
        val done = deadline(7, "Mutuo · 9,99 €").copy(completedAt = 1L)
        assertEquals(listOf(10L to null), relinkSubscriptions(listOf(sub(10, "Mutuo", 7)), listOf(done)).map { it.id to it.deadlineId })
        assertEquals(listOf(10L to null), relinkSubscriptions(listOf(sub(10, "Mutuo", 7)), listOf(done), sameBackup = true).map { it.id to it.deadlineId })
        assertEquals(listOf(10L to 8L), relinkSubscriptions(listOf(sub(10, "Mutuo", 7)), listOf(done, deadline(8, "Mutuo · 9,99 €"))).map { it.id to it.deadlineId })
    }

    @Test fun recurringExpenseEndAndInterestSurviveTheBackup() {
        val s = BSubscription(1, "Mutuo", 50_000, "€", null, 1, 7, true, 1_000L, endEpochDay = 20_000L, interestBp = -250)
        assertEquals(s, json.decodeFromString(BSubscription.serializer(), json.encodeToString(BSubscription.serializer(), s)))
        // File di prima, senza i campi: senza fine e senza interessi.
        val old = """{"id":1,"name":"Netflix","cents":999,"currency":"€","categoryId":null,"everyMonths":1,"deadlineId":7,"autoRecord":true,"createdAt":1000}"""
        val read = json.decodeFromString(BSubscription.serializer(), old)
        assertNull(read.endEpochDay)
        assertEquals(0, read.interestBp)
    }

    // Stessa configurazione di BackupManager.
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    @Test fun medicinePeriodClosedByAPlanChangeSurvivesTheBackup() {
        val m = BMedicine(1, "A", "", "480", 127, null, 1, false, 1_000L, deleted = true, endedAt = 2_000L)
        assertEquals(m, json.decodeFromString(BMedicine.serializer(), json.encodeToString(BMedicine.serializer(), m)))
        // File di prima, senza il campo: si legge.
        val old = """{"id":1,"name":"A","dose":"","times":"480","weekdaysMask":127,"pillsLeft":null,"pillsPerDose":1,"remind":true,"createdAt":1000,"deleted":true}"""
        assertNull(json.decodeFromString(BMedicine.serializer(), old).endedAt)
    }

    // Revisione, punto 54: senza questi campi, dopo un ripristino lo stesso avviso partiva una seconda volta.
    @Test fun alertsAlreadySentSurviveTheBackup() {
        val m = BMedicine(1, "A", "", "480", 127, 2, 1, true, 1_000L, stockAlerted = true)
        assertEquals(m, json.decodeFromString(BMedicine.serializer(), json.encodeToString(BMedicine.serializer(), m)))
        val p = BPriceItem(1, "https://x.test/p", "P", null, "€", 900, 1_000, createdAt = 1_000L, notifiedCents = 900)
        assertEquals(p, json.decodeFromString(BPriceItem.serializer(), json.encodeToString(BPriceItem.serializer(), p)))
        // File di prima, senza i campi: si leggono come «avviso non ancora mandato» (come prima).
        val oldMed = """{"id":1,"name":"A","dose":"","times":"480","weekdaysMask":127,"pillsLeft":2,"pillsPerDose":1,"remind":true,"createdAt":1000}"""
        assertEquals(false, json.decodeFromString(BMedicine.serializer(), oldMed).stockAlerted)
        val oldPrice = """{"id":1,"url":"https://x.test/p","title":"P","currency":"€","cents":900,"targetCents":1000,"createdAt":1000}"""
        assertNull(json.decodeFromString(BPriceItem.serializer(), oldPrice).notifiedCents)
    }

    // Revisione, punto 59: una scadenza rinominata (o cambiata di tipo) in Scadenze si scollegava a ogni ripristino.
    @Test fun aRenamedDeadlineStaysWithItsSubscription() {
        val other = DeadlineCategory.entries.first { it != DeadlineCategory.SUBSCRIPTION }
        val netflix = listOf(sub(10, "Netflix", 1))
        // Spese e Scadenze dallo stesso backup: rinominata, o rinominata e cambiata di tipo, resta sua.
        assertTrue(relinkSubscriptions(netflix, listOf(deadline(1, "Netflix famiglia")), sameBackup = true).isEmpty())
        assertTrue(relinkSubscriptions(netflix, listOf(deadline(1, "Famiglia", other)), sameBackup = true).isEmpty())
        // Una rinominata già collegata non va a un altro abbonamento scollegato.
        val two = relinkSubscriptions(netflix + sub(11, "Netflix", 99), listOf(deadline(1, "Netflix famiglia")), sameBackup = true)
        assertEquals(listOf(11L to null), two.map { it.id to it.deadlineId })
        // Cambiata di tipo, con il suo nome: resta sua anche da backup diversi.
        assertTrue(relinkSubscriptions(netflix, listOf(deadline(1, "Netflix · 9,99 €", other))).isEmpty())
        // Da backup diversi il numero da solo non basta: può essere una scadenza fatta a mano su un altro telefono
        // («Abbonamento» della palestra), che l'abbonamento poi riscriverebbe o cancellerebbe.
        assertEquals(listOf(10L to null), relinkSubscriptions(netflix, listOf(deadline(1, "Abbonamento"))).map { it.id to it.deadlineId })
    }

    // Revisione, punto 60: due abbonamenti con lo stesso nome e importi diversi, tutti e due scollegati, potevano
    // prendersi la scadenza l'uno dell'altro («fatta» registrava l'importo sbagliato).
    @Test fun sameNameSubscriptionsTakeTheDeadlineWithTheirAmount() {
        fun title(cents: Long) = "Netflix · " + Currencies.format(cents, "EUR")
        val deadlines = listOf(deadline(1, title(1399)), deadline(2, title(999)))
        val subs = listOf(
            SubscriptionEntity(id = 10, name = "Netflix", cents = 999, currency = "EUR", deadlineId = 98),
            SubscriptionEntity(id = 11, name = "Netflix", cents = 1399, currency = "EUR", deadlineId = 99),
        )
        assertEquals(mapOf(10L to 2L, 11L to 1L), relinkSubscriptions(subs, deadlines).associate { it.id to it.deadlineId })
        // Importo cambiato dopo il backup: si ritrova dal nome, senza prendere quella con l'importo dell'altro.
        val changed = listOf(subs[0].copy(cents = 1099), subs[1])
        assertEquals(mapOf(10L to 2L, 11L to 1L), relinkSubscriptions(changed, deadlines).associate { it.id to it.deadlineId })
    }

    // Revisione, punto 85: il ripristino diceva «riuscito» anche se una foto o una nota vocale non si scriveva. Ora
    // conta quelle non scritte (il messaggio dice quante) e va avanti con le altre.
    @Test fun filesThatCannotBeWrittenAreCounted() {
        val lines = mutableListOf<String>()
        val before = Failures.sink
        Failures.sink = { line, _ -> lines += line }
        try {
            val files = listOf(BAudio("a.jpg", ""), BAudio("b.jpg", ""), BAudio("c.jpg", ""))
            val written = mutableListOf<String>()
            val missing = writeEach(files, "Foto del backup non scritta") { a ->
                if (a.name == "b.jpg") throw java.io.IOException("disco pieno")
                written += a.name
            }
            assertEquals(1, missing)
            assertEquals(listOf("a.jpg", "c.jpg"), written)
            assertEquals(listOf("Foto del backup non scritta"), lines)
            assertEquals(0, writeEach(emptyList(), "x") { error("mai") })
        } finally {
            Failures.sink = before
        }
    }

    @Test fun aDeadlineIsNeverGivenToTwoSubscriptions() {
        val changed = relinkSubscriptions(listOf(sub(10, "Netflix", 1), sub(11, "Netflix", 99)), listOf(deadline(1, "Netflix · 9,99 €")))
        assertEquals(listOf(11L to null), changed.map { it.id to it.deadlineId })
        assertTrue(relinkSubscriptions(listOf(sub(10, "Netflix", 1)), listOf(deadline(1, "Netflix · 9,99 €"))).isEmpty())
    }
}
