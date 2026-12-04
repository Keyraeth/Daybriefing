package it.daybriefing.app

import it.daybriefing.app.dashboard.AppTab
import it.daybriefing.app.dashboard.components.AddAction
import it.daybriefing.app.data.agenda.AgendaKind
import it.daybriefing.app.data.backup.AutoBackup
import it.daybriefing.app.data.backup.BackupPart
import it.daybriefing.app.data.diet.Meal
import it.daybriefing.app.data.health.CycleMood
import it.daybriefing.app.data.health.CycleSymptom
import it.daybriefing.app.data.health.MoodFactor
import it.daybriefing.app.data.news.NeuralVoices
import it.daybriefing.app.data.notes.NoteBackground
import it.daybriefing.app.data.parcels.Carriers
import it.daybriefing.app.data.parcels.ParcelStatus
import it.daybriefing.app.data.parcels.ParcelWorker
import it.daybriefing.app.data.prices.PriceAlarm
import it.daybriefing.app.data.prices.PriceAlarmReceiver
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.prices.PriceWorker
import it.daybriefing.app.data.settings.BackupDestination
import it.daybriefing.app.data.settings.BackupFrequency
import it.daybriefing.app.data.settings.BackupMode
import it.daybriefing.app.data.settings.NavStyle
import it.daybriefing.app.data.settings.NewsPreview
import it.daybriefing.app.data.settings.ReadMode
import it.daybriefing.app.data.sharing.CycleDiaryShare
import it.daybriefing.app.data.sharing.SharedArea
import it.daybriefing.app.data.sharing.SharingSync
import it.daybriefing.app.data.theme.ThemeFont
import it.daybriefing.app.data.weather.Pollen
import it.daybriefing.app.model.DeadlineCategory
import it.daybriefing.app.model.HeaderBanner
import it.daybriefing.app.model.NewsSourceType
import it.daybriefing.app.model.SectionType
import it.daybriefing.app.model.TempUnit
import it.daybriefing.app.model.ClockFormat
import it.daybriefing.app.model.ThemeMode
import it.daybriefing.app.money.MoneyPage
import it.daybriefing.app.news.ReadAloudService
import it.daybriefing.app.notifications.KEY_FORCE
import it.daybriefing.app.notifications.BackgroundRefresh
import it.daybriefing.app.notifications.BudgetAlerts
import it.daybriefing.app.notifications.DeadlineReminders
import it.daybriefing.app.notifications.MedicineAlarms
import it.daybriefing.app.notifications.MedicineWatchNotifications
import it.daybriefing.app.notifications.MoodReminder
import it.daybriefing.app.notifications.MorningBrief
import it.daybriefing.app.notifications.NoteReminders
import it.daybriefing.app.notifications.NudgeNotifications
import it.daybriefing.app.notifications.ParcelAlerts
import it.daybriefing.app.notifications.PriceAlerts
import it.daybriefing.app.notifications.RainAlert
import it.daybriefing.app.notifications.TodoAlarms
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.themes.AppIcon
import it.daybriefing.app.widget.TakeDoseAction
import it.daybriefing.app.widget.WidgetMidnight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.time.LocalTime
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Rete del consolidamento (capitolo 1, 24/11/2026): nomi che finiscono **fuori dal codice** (impostazioni, database,
 * backup, Condivisione, manifest, WorkManager, AlarmManager, canali di Android). Rinominarli o spostare una classe di
 * cartella non dà errori di compilazione ma rompe i dati già salvati, i widget già sulla Home, i lavori e le sveglie
 * già programmati (`CLAUDE.md`, «Nomi salvati»; `docs/sviluppo/refactoring.md`, regola 1.3). Se uno di questi test
 * diventa rosso, il nome non si cambia: si torna indietro.
 */
class SavedNamesTest {

    /** I nomi di oggi restano tutti, nello stesso ordine e all'inizio: i valori nuovi vanno in fondo. */
    private fun assertNewOnlyAtTheEnd(what: String, ofToday: List<String>, now: List<String>) =
        assertEquals("$what: valori rinominati, tolti o spostati", ofToday, now.take(ofToday.size))

    /** I nomi di oggi restano tutti (l'ordine non è salvato). */
    private fun assertAllKept(what: String, ofToday: List<String>, now: List<String>) =
        assertTrue("$what: valori rinominati o tolti: ${ofToday - now.toSet()}", now.containsAll(ofToday))

    private inline fun <reified E : Enum<E>> names() = enumValues<E>().map { it.name }

    @Test fun enumsWhoseNewValuesGoAtTheEnd() {
        // Elenco di CLAUDE.md («Nomi salvati»).
        assertNewOnlyAtTheEnd("SectionType", listOf("WEATHER", "DEADLINES", "MEDICINES", "TASKS", "NEWS", "MOOD", "CYCLE", "SHOPPING", "DIET", "PARCELS", "PRICES"), names<SectionType>())
        assertNewOnlyAtTheEnd(
            "BackupPart",
            listOf("WEATHER", "DEADLINES", "BIRTHDAYS", "TASKS", "MEDICINES", "MOOD", "CYCLE", "MONEY", "NOTES", "NEWS", "THEMES", "SETTINGS", "NEWS_HISTORY", "SHOPPING", "DIETS", "LOYALTY"),
            names<BackupPart>(),
        )
        assertNewOnlyAtTheEnd("AppTab", listOf("TODAY", "CALENDAR", "WEATHER", "DEADLINES", "MEDICINES", "TASKS", "NEWS", "NOTES", "MONEY", "MONTH", "MOOD", "CYCLE"), names<AppTab>())
        assertNewOnlyAtTheEnd(
            "SharedArea",
            listOf("DEADLINES", "TASKS", "MONEY", "NOTES", "MEDICINES", "MOOD", "CYCLE", "SHOPPING", "DIET", "PARCELS", "PRICES", "LOYALTY", "RECIPES"),
            names<SharedArea>(),
        )
        assertNewOnlyAtTheEnd("Meal", listOf("BREAKFAST", "LUNCH", "SNACK", "DINNER"), names<Meal>())
        assertNewOnlyAtTheEnd("HeaderBanner", listOf("NONE", "PRIMARY", "TERTIARY", "DEEP", "VIVID", "PHOTO"), names<HeaderBanner>())
        assertNewOnlyAtTheEnd("AgendaKind", listOf("DEADLINES", "BIRTHDAYS", "TODOS", "MEDICINES", "HABITS", "MOOD", "CYCLE"), names<AgendaKind>())
        // L'ordine è anche quello delle sottoschede sullo schermo (titoli presi per posizione).
        assertNewOnlyAtTheEnd("MoneyPage", listOf("MOVEMENTS", "SHOPPING", "TRACKING"), names<MoneyPage>())
        assertNewOnlyAtTheEnd(
            "DeadlineCategory",
            listOf("CAR_TAX", "CAR_INSPECTION", "INSURANCE", "BILL", "SUBSCRIPTION", "TAXES", "OTHER"),
            names<DeadlineCategory>(),
        )
        assertNewOnlyAtTheEnd("AppIcon", listOf("DEFAULT", "NIGHT", "SUNSET", "FOREST", "PAPER", "CHARCOAL", "LAVENDER", "CARDS", "CARDS_CORAL", "DAY_NIGHT", "NOTEBOOK", "SUNRISE_CARDS", "STRIPES", "SUNRISE_CREAM"), names<AppIcon>())
    }

    /** Voci del menu «+»: i nomi non si cambiano; l'ordine è quello sullo schermo scelto dall'utente (24/11/2026). */
    @Test fun addActionsOfToday() {
        assertEquals(listOf("CYCLE", "MOOD", "MEDICINE", "EXPENSE", "DEADLINE", "TASK", "TODO"), names<AddAction>())
    }

    /** Altri enum letti per nome dalle impostazioni, dal database, dai backup o dalla Condivisione (`enumOrNull`). */
    @Test fun otherEnumsReadByName() {
        assertAllKept("OrderMode", listOf("DYNAMIC", "FIXED_DEFAULT", "MANUAL"), names<OrderMode>())
        assertAllKept("PriceFrequency", listOf("NORMAL", "OFTEN"), names<PriceFrequency>())
        assertAllKept(
            "CycleSymptom",
            listOf(
                "CRAMPS", "ACNE", "ANXIETY", "CONSTIPATION", "BACKACHE", "BODY_ACHE", "TENDER_BREASTS", "BREAST_PAIN", "CHILLS",
                "CONFUSION", "SPASMS", "RESTLESSNESS", "DIARRHEA", "DIZZINESS", "FATIGUE", "BLOATING", "HEADACHE", "INSOMNIA",
                "IRRITABILITY", "ITCHING", "MOOD_SWINGS", "MUSCLE_PAIN", "STIFF_NECK", "TYPICAL", "NAUSEA", "SHOULDER_PAIN",
                "TENSION", "POOR_CONCENTRATION", "PELVIC_PAIN", "LOWER_BACK_PAIN", "MUCUS_DRY", "MUCUS_STICKY", "MUCUS_CREAMY",
                "MUCUS_WATERY", "MUCUS_EGG_WHITE",
            ),
            names<CycleSymptom>(),
        )
        assertAllKept("CycleMood", listOf("ANGRY", "ANXIOUS", "MELANCHOLIC", "DEPRESSED", "EXHAUSTED", "SAD", "IN_LOVE", "HAPPY", "DAZED", "SLEEPY"), names<CycleMood>())
        assertAllKept("MoodFactor", listOf("SLEEP", "WORK", "FAMILY", "FRIENDS", "HEALTH", "SPORT", "WEATHER", "MONEY", "FOOD", "RELAX", "LOVE", "STUDY"), names<MoodFactor>())
        assertAllKept("NewsSourceType", listOf("PAGE", "TOPIC"), names<NewsSourceType>())
        assertAllKept("NoteBackground", listOf("NONE", "LINES", "GRID", "DOTS"), names<NoteBackground>())
        assertAllKept("ThemeFont", listOf("SYSTEM", "SERIF", "MONO", "HAND"), names<ThemeFont>())
        assertAllKept("ParcelStatus", listOf("UNKNOWN", "INFO", "TRANSIT", "PICKUP", "OUT_FOR_DELIVERY", "DELIVERED", "PROBLEM"), names<ParcelStatus>())
        assertAllKept("BackupFrequency", listOf("OFF", "DAILY", "WEEKLY", "MONTHLY"), names<BackupFrequency>())
        assertAllKept("BackupMode", listOf("AUTO", "REMIND"), names<BackupMode>())
        assertAllKept("BackupDestination", listOf("FOLDER", "DRIVE"), names<BackupDestination>())
        assertAllKept("ReadMode", listOf("TEXT", "FULL"), names<ReadMode>())
        assertAllKept("NewsPreview", listOf("NONE", "RIGHT", "TOP", "LEFT", "BOTTOM"), names<NewsPreview>())
        assertAllKept("ThemeMode", listOf("SYSTEM", "LIGHT", "DARK"), names<ThemeMode>())
        assertAllKept("TempUnit", listOf("AUTO", "CELSIUS", "FAHRENHEIT"), names<TempUnit>())
        assertAllKept("ClockFormat", listOf("AUTO", "H24", "H12"), names<ClockFormat>())
        assertAllKept("Pollen", listOf("ALDER", "BIRCH", "GRASS", "MUGWORT", "OLIVE", "RAGWEED"), names<Pollen>())
        assertAllKept("NavStyle", listOf("BOTTOM_BAR", "TOP_TABS", "DRAWER"), names<NavStyle>())
        assertAllKept("CycleDiaryShare", listOf("NONE", "TODAY", "ALL"), names<CycleDiaryShare>())
    }

    /** Id dei corrieri: salvati nel database, nei backup e nella Condivisione. Se ne possono aggiungere, non togliere. */
    @Test fun carrierIdsOfToday() {
        val ids = Carriers.all.map { it.id }
        assertEquals("id doppi", ids.size, ids.toSet().size)
        assertAllKept(
            "Carriers",
            listOf(
                "poste_it", "brt", "sda", "gls", "inpost", "amazon", "ups", "dhl", "fedex", "tnt", "dpd", "usps", "cainiao",
                "yunexpress", "4px", "yanwen", "sunyou", "spring_gds", "hermes", "evri", "royal_mail", "laposte", "correos", "ctt",
                "postnl", "bpost", "swiss_post", "austrian_post", "postnord", "posti", "posten", "poczta_polska", "ceska_posta",
                "an_post", "packeta", "hrvatska_posta", "fan_courier", "sameday", "econt", "venipak", "canada_post", "correios",
                "auspost", "nzpost", "japan_post", "singpost", "hongkong_post",
            ),
            ids,
        )
        // Corrieri trattati a parte dall'app (capitolo 4): costanti di `Carriers`, gli stessi id del catalogo.
        assertEquals("amazon", Carriers.AMAZON)
        assertEquals("cainiao", Carriers.CAINIAO)
    }

    /**
     * Voci naturali della lettura ad alta voce (26/11/2026): la voce scelta si salva come «motore|id»
     * (`SpeechVoices.key`) e i file stanno in una cartella con l'id. Se ne possono aggiungere, non togliere.
     */
    @Test fun neuralVoiceNamesOfToday() {
        assertEquals("daybriefing.neural", NeuralVoices.ENGINE)
        assertAllKept("NeuralVoices", listOf("paola", "riccardo", "alba"), NeuralVoices.ALL.map { it.id })
    }

    /** Canali delle notifiche: Android tiene le scelte dell'utente (suono, silenzio) per id del canale. */
    @Test fun notificationChannelsOfToday() {
        assertEquals(
            listOf("backup", "budget", "deadlines", "medicines", "medicine_watch", "mood", "morning", "notes", "nudges", "parcels", "prices", "rain_soon", "todos", "read_aloud"),
            listOf(
                AutoBackup.CHANNEL_ID, BudgetAlerts.CHANNEL_ID, DeadlineReminders.CHANNEL_ID, MedicineAlarms.CHANNEL_ID,
                MedicineWatchNotifications.CHANNEL_ID, MoodReminder.CHANNEL_ID, MorningBrief.CHANNEL_ID, NoteReminders.CHANNEL_ID,
                NudgeNotifications.CHANNEL_ID, ParcelAlerts.CHANNEL_ID, PriceAlerts.CHANNEL_ID, RainAlert.CHANNEL_ID, TodoAlarms.CHANNEL_ID,
                ReadAloudService.CHANNEL_ID,
            ),
        )
    }

    /**
     * Nomi dei lavori in background: WorkManager li tiene nel suo database. Con un nome nuovo il lavoro vecchio
     * (programmato con KEEP) resterebbe e girerebbe due volte.
     */
    @Test fun uniqueWorkNamesOfToday() {
        assertEquals(
            listOf(
                "auto-backup", "auto-backup-now", "parcels", "prices_now", "prices", "sharing-sync", "sharing-nudges",
                "background-refresh", "deadline-reminders", "deadline-reminders-now", "morning-brief", "morning-brief-now", "rain_alert",
            ),
            listOf(
                AutoBackup.WORK, AutoBackup.NOW, ParcelWorker.WORK, PriceAlarmReceiver.NOW_WORK, PriceWorker.WORK, SharingSync.WORK,
                SharingSync.NUDGE_WORK, BackgroundRefresh.WORK, DeadlineReminders.PERIODIC_WORK, DeadlineReminders.NOW_WORK,
                MorningBrief.WORK, MorningBrief.NOW_WORK, RainAlert.WORK,
            ),
        )
        // Dato dei lavori lanciati con «Esegui ora» (`runForcedNow`): resta nella coda di WorkManager.
        assertEquals("force", KEY_FORCE)
    }

    /**
     * Numeri delle sveglie: Android riconosce una sveglia già programmata da ricevitore, azione **e** numero. Con un
     * numero nuovo quella vecchia non si cancella più e suona lo stesso (MoodReminder e PriceAlarm non hanno azione: il
     * numero è tutto).
     */
    @Test fun alarmRequestCodesOfToday() {
        assertEquals(800_001, MoodReminder.NOTIFICATION_ID)
        assertEquals(7300, PriceAlarm.REQUEST)
        assertEquals(7400, WidgetMidnight.REQUEST)
        assertEquals(800_000, NoteReminders.BASE)
        assertEquals(700_000, TodoAlarms.NOTIFICATION_BASE)
        // Dose: id della medicina × 1440 + minuto del giorno.
        assertEquals(3 * 1440 + 8 * 60 + 30, MedicineAlarms.notificationId(3, LocalTime.of(8, 30)))
    }

    /**
     * Pulsante «Presa» del widget delle medicine: Glance salva nel widget già sulla Home il nome completo della classe
     * e i nomi dei parametri.
     */
    @Test fun medicineWidgetActionOfToday() {
        Class.forName("it.daybriefing.app.widget.TakeDoseAction", false, javaClass.classLoader)
        assertEquals(
            listOf("medicineId", "minute", "epochDay"),
            listOf(TakeDoseAction.MedicineIdKey.name, TakeDoseAction.MinuteKey.name, TakeDoseAction.DayKey.name),
        )
    }

    /** Azioni ed extra delle sveglie e dei pulsanti delle notifiche: AlarmManager e le notifiche già mostrate li tengono. */
    @Test fun alarmActionsAndExtrasOfToday() {
        assertEquals("it.daybriefing.app.MEDICINE_ALARM", MedicineAlarms.ACTION_FIRE)
        assertEquals("it.daybriefing.app.MEDICINE_TAKEN", MedicineAlarms.ACTION_TAKEN)
        assertEquals("it.daybriefing.app.MEDICINE_PRE", MedicineAlarms.ACTION_PRE)
        assertEquals(listOf("medicineId", "minuteOfDay", "epochDay"), listOf(MedicineAlarms.EXTRA_ID, MedicineAlarms.EXTRA_MINUTE, MedicineAlarms.EXTRA_DAY))
        assertEquals("it.daybriefing.app.NOTE_REMINDER", NoteReminders.ACTION_FIRE)
        assertEquals("noteId", NoteReminders.EXTRA_ID)
        assertEquals("it.daybriefing.app.NUDGE_DONE", NudgeNotifications.ACTION_DONE)
        assertEquals(listOf("itemId", "isTodo"), listOf(NudgeNotifications.EXTRA_ID, NudgeNotifications.EXTRA_TODO))
        assertEquals("it.daybriefing.app.TODO_ALARM", TodoAlarms.ACTION_FIRE)
        assertEquals("it.daybriefing.app.TODO_DONE", TodoAlarms.ACTION_DONE)
        assertEquals("todoId", TodoAlarms.EXTRA_ID)
        assertEquals("deadline_id", DeadlineReminders.EXTRA_ID)
        // Pulsanti del lettore della lettura ad alta voce (pausa, riprendi, ferma) e avvio della lettura.
        assertEquals(
            listOf("it.daybriefing.app.READ_ALOUD_PLAY", "it.daybriefing.app.READ_ALOUD_PAUSE", "it.daybriefing.app.READ_ALOUD_RESUME", "it.daybriefing.app.READ_ALOUD_STOP"),
            listOf(ReadAloudService.ACTION_PLAY, ReadAloudService.ACTION_PAUSE, ReadAloudService.ACTION_RESUME, ReadAloudService.ACTION_STOP),
        )
    }

    private fun manifest(): Element {
        val file = File("src/main/AndroidManifest.xml")
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement
    }

    private fun Element.androidName() = getAttributeNS("http://schemas.android.com/apk/res/android", "name")

    private fun componentNames(tag: String): List<String> {
        val nodes = manifest().getElementsByTagName(tag)
        return (0 until nodes.length).map { i ->
            val n = (nodes.item(i) as Element).androidName()
            if (n.startsWith(".")) "it.daybriefing.app$n" else n
        }
    }

    /**
     * Classi del manifest: il nome completo (cartella compresa) è salvato da Android (widget sulla Home, sveglie,
     * pulsanti rapidi, icona scelta). Spostarle di cartella le rompe: restano dove sono (regola 1.3 del consolidamento).
     */
    @Test fun manifestComponentsOfToday() {
        val p = "it.daybriefing.app."
        assertEquals(listOf("${p}DaybriefingApp"), componentNames("application"))
        assertEquals(listOf("${p}MainActivity"), componentNames("activity"))
        assertEquals(
            listOf("${p}widget.DaybriefingWidgetReceiver", "${p}widget.MedicineWidgetReceiver", "${p}widget.MoneyWidgetReceiver", "${p}widget.DeadlinesWidgetReceiver",
                "${p}widget.PinnedNoteWidgetReceiver", "${p}notifications.MedicineAlarmReceiver", "${p}notifications.MoodReminderReceiver",
                "${p}notifications.TodoAlarmReceiver", "${p}notifications.NudgeReceiver", "${p}notifications.NoteReminderReceiver",
                "${p}data.prices.PriceAlarmReceiver", "${p}data.backup.BackupNowReceiver", "${p}notifications.DeadlineDoneReceiver",
                "${p}notifications.BootReceiver", "${p}widget.WidgetMidnightReceiver"),
            componentNames("receiver"),
        )
        assertEquals(
            listOf("${p}widget.NewExpenseTile", "${p}widget.NewNoteTile", "${p}data.money.MoneyListenerService", "${p}news.ReadAloudService"),
            componentNames("service"),
        )
        assertEquals(listOf("androidx.core.content.FileProvider"), componentNames("provider"))
        // Ogni classe nominata esiste davvero con quel nome (senza inizializzarla).
        listOf("application", "activity", "receiver", "service").flatMap(::componentNames).forEach { name ->
            Class.forName(name, false, javaClass.classLoader)
        }
    }

    /** Icone dell'app: un alias per icona, con il nome salvato in `AppIcon.alias` (scelta dell'utente salvata). */
    @Test fun launcherAliasesOfToday() {
        val aliases = componentNames("activity-alias")
        assertEquals(
            listOf(".LauncherDefault", ".LauncherNight", ".LauncherSunset", ".LauncherForest", ".LauncherPaper", ".LauncherCharcoal", ".LauncherLavender", ".LauncherCards",
                ".LauncherCardsCoral", ".LauncherDayNight", ".LauncherNotebook", ".LauncherSunriseCards", ".LauncherStripes", ".LauncherSunriseCream",
                ".LauncherCardsCream", ".LauncherCardsForest", ".LauncherCardsOcean", ".LauncherCardsGold", ".LauncherCardsCharcoal", ".LauncherCardsLavender", 
                ".LauncherCardsCoralCream", ".LauncherCardsCoralForest", ".LauncherCardsCoralOcean", ".LauncherCardsCoralGold", ".LauncherCardsCoralCharcoal", ".LauncherCardsCoralLavender", 
                ".LauncherDayNightCream", ".LauncherDayNightForest", ".LauncherDayNightOcean", ".LauncherDayNightGold", ".LauncherDayNightCharcoal", ".LauncherDayNightLavender", 
                ".LauncherNotebookCream", ".LauncherNotebookForest", ".LauncherNotebookOcean", ".LauncherNotebookGold", ".LauncherNotebookCharcoal", ".LauncherNotebookLavender", 
                ".LauncherSunriseCardsCream", ".LauncherSunriseCardsForest", ".LauncherSunriseCardsOcean", ".LauncherSunriseCardsGold", ".LauncherSunriseCardsCharcoal", ".LauncherSunriseCardsLavender", 
                ".LauncherStripesCream", ".LauncherStripesForest", ".LauncherStripesOcean", ".LauncherStripesGold", ".LauncherStripesCharcoal", ".LauncherStripesLavender", 
                ".LauncherSunriseCreamNight", ".LauncherSunriseCreamForest", ".LauncherSunriseCreamOcean", ".LauncherSunriseCreamGold", ".LauncherSunriseCreamCharcoal", ".LauncherSunriseCreamLavender",
            ).map { "it.daybriefing.app$it" },
            aliases,
        )
        assertEquals(aliases, AppIcon.entries.map { "it.daybriefing.app" + it.alias })
    }

    /**
     * Classi dei lavori in background: WorkManager salva il nome completo della classe di ogni lavoro programmato.
     * Spostarne una di cartella fa fallire i lavori già programmati sui telefoni.
     */
    @Test fun workerClassesOfToday() {
        listOf(
            "data.backup.AutoBackupWorker", "data.parcels.ParcelWorker", "data.prices.PriceWorker", "data.sharing.NudgeWorker",
            "data.sharing.SharingWorker", "notifications.BackgroundRefreshWorker", "notifications.DeadlineReminderWorker",
            "notifications.MorningBriefWorker", "notifications.RainAlertWorker",
        ).forEach { Class.forName("it.daybriefing.app.$it", false, javaClass.classLoader) }
    }
}
