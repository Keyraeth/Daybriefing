package it.daybriefing.app.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import androidx.room.withTransaction
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.AppContainer
import it.daybriefing.app.data.db.BirthdayEntity
import it.daybriefing.app.data.db.BudgetEntity
import it.daybriefing.app.data.db.CycleDayEntity
import it.daybriefing.app.data.db.DeadlineDoneEntity
import it.daybriefing.app.data.db.DeadlineEntity
import it.daybriefing.app.data.db.DietEntity
import it.daybriefing.app.data.db.DietItemEntity
import it.daybriefing.app.data.db.DietRecipeEntity
import it.daybriefing.app.data.db.ExpenseCategoryEntity
import it.daybriefing.app.data.db.ExpenseEntity
import it.daybriefing.app.data.db.FoodEntity
import it.daybriefing.app.data.db.LoyaltyCardEntity
import it.daybriefing.app.data.db.MedicineEntity
import it.daybriefing.app.data.db.MedicineIntakeEntity
import it.daybriefing.app.data.db.MoodEntity
import it.daybriefing.app.data.db.NewsHistoryEntity
import it.daybriefing.app.data.db.NewsSourceEntity
import it.daybriefing.app.data.db.NoteCategoryEntity
import it.daybriefing.app.data.db.NoteEntity
import it.daybriefing.app.data.db.NoteFolderEntity
import it.daybriefing.app.data.db.ParcelEntity
import it.daybriefing.app.data.db.PeriodEntity
import it.daybriefing.app.data.db.PriceItemEntity
import it.daybriefing.app.data.db.PricePointEntity
import it.daybriefing.app.data.db.RecipeEntity
import it.daybriefing.app.data.db.RecipeIngredientEntity
import it.daybriefing.app.data.db.SavedArticleEntity
import it.daybriefing.app.data.db.ShoppingItemEntity
import it.daybriefing.app.data.db.ShoppingListEntity
import it.daybriefing.app.data.db.SubscriptionEntity
import it.daybriefing.app.data.db.TaskCompletionEntity
import it.daybriefing.app.data.db.TaskEntity
import it.daybriefing.app.data.db.TodoEntity
import it.daybriefing.app.data.money.MoneyRule
import it.daybriefing.app.data.prices.PriceFrequency
import it.daybriefing.app.data.settings.BannerPhoto
import it.daybriefing.app.data.theme.AppTheme
import it.daybriefing.app.model.HeaderBanner
import it.daybriefing.app.model.SavedCity
import it.daybriefing.app.model.enumOrNull
import it.daybriefing.app.ordering.OrderMode
import it.daybriefing.app.ordering.OrderSettings
import it.daybriefing.app.ordering.OrderSettingsCodec
import it.daybriefing.app.data.notes.NotesRepository
import it.daybriefing.app.notifications.NoteReminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/**
 * Backup in un file JSON dove vuole l'utente (cartella scelta, Download, Google Drive) con le sole parti scelte
 * ([BackupPart]; elenco e tabelle in `BackupParts.kt`). Le notizie dei feed non si salvano: si riscaricano (vanno nel
 * backup le fonti, gli articoli salvati per dopo e, se scelto, lo storico). I dati restano sotto il controllo
 * dell'utente.
 */
class BackupManager(private val context: Context, private val c: AppContainer) {

    /** Esporta solo le parti scelte dall'utente nel file indicato. */
    suspend fun exportParts(uri: Uri, parts: Set<BackupPart>) = withContext(Dispatchers.IO) {
        val backup = snapshotOf(parts)
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("cannot write")
        out.buffered().use { write(backup, it) }
    }

    /** Il backup delle [parts], ancora da scrivere. */
    private suspend fun snapshotOf(parts: Set<BackupPart>): BackupFile {
        require(parts.isNotEmpty()) { "nothing to export" }
        return snapshot(parts)
    }

    /** Nome del file di backup del giorno. */
    fun fileName(): String = "daybriefing-${LocalDate.now()}.json"

    /**
     * Backup su Google Drive (token già ottenuto). Le parti vanno anche nella descrizione, per l'elenco del ripristino.
     * Il file si scrive prima nella cache e si carica a flusso da lì, poi si cancella.
     */
    suspend fun exportToDrive(token: String, parts: Set<BackupPart>) {
        val tmp = withContext(Dispatchers.IO) { tempFile("backup-") }
        try {
            writeTo(tmp, parts)
            DriveBackup.upload(token, fileName(), tmp, BackupPart.encode(parts))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { tmp.delete() }
        }
    }

    private suspend fun writeTo(target: File, parts: Set<BackupPart>) = withContext(Dispatchers.IO) {
        val backup = snapshotOf(parts)
        target.outputStream().buffered().use { write(backup, it) }
    }

    /**
     * File temporaneo nella cache per Drive. Prima si tolgono quelli rimasti da più di un giorno (app chiusa da
     * Android a metà lavoro): non tutti, perché un backup automatico e un ripristino possono girare insieme.
     */
    private fun tempFile(prefix: String): File {
        val dayAgo = System.currentTimeMillis() - 24 * 3600_000L
        context.cacheDir.listFiles().orEmpty()
            .filter { f -> f.isFile && f.name.endsWith(".json") && (f.name.startsWith("backup-") || f.name.startsWith("restore-")) && f.lastModified() < dayAgo }
            .forEach { f -> runCatching { f.delete() } }
        return File.createTempFile(prefix, ".json", context.cacheDir)
    }

    /**
     * Backup automatico nella cartella scelta: un file per data ("daybriefing-2026-11-11.json"); i vecchi si
     * cancellano secondo [BackupRetention]. Usa solo DocumentsContract (nessuna libreria in più).
     */
    suspend fun exportToFolder(treeUri: Uri, parts: Set<BackupPart>) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val treeDoc = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val name = fileName()
        val existing = listBackups(treeUri)
        // Stesso giorno: si sovrascrive invece di creare "(1)".
        val target = existing.firstOrNull { it.second == name }?.first
            ?: DocumentsContract.createDocument(resolver, treeDoc, "application/json", name)
            ?: error("cannot create")
        exportParts(target, parts)
        BackupRetention.toDelete(listBackups(treeUri)) { it.second }.forEach { (uri, _) ->
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
        }
    }

    /** I nostri file di backup nella cartella: (uri, nome). */
    private fun listBackups(treeUri: Uri): List<Pair<Uri, String>> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val out = mutableListOf<Pair<Uri, String>>()
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { cur ->
            while (cur.moveToNext()) {
                val name = cur.getString(1) ?: continue
                if (name.startsWith("daybriefing-") && name.endsWith(".json")) {
                    out += DocumentsContract.buildDocumentUriUsingTree(treeUri, cur.getString(0)) to name
                }
            }
        }
        return out
    }

    /** Un file (nota vocale, foto) dentro il backup, codificato in testo. */
    private fun File.toBackup() = BAudio(name, Base64.encodeToString(readBytes(), Base64.NO_WRAP))

    private fun BAudio.bytes(): ByteArray = backupFileBytes(data)

    /** Nome di una foto salvata nel file: solo il nome, niente percorsi. */
    private fun onlyName(path: String?): String? = path?.let { File(it).name }

    /**
     * Le note vocali (file audio) dentro il backup: solo quelle citate dalle note ([audioColumns]). Prima andavano
     * tutti i file della cartella, anche quelli di note sostituite da un ripristino. Se una nota non si legge, tutti:
     * meglio un file in più che uno perso.
     */
    private fun noteAudioFiles(audioColumns: List<String>): List<BAudio> {
        val dir = c.notes.audioDir ?: return emptyList()
        val used = NotesRepository.audioNames(audioColumns)
        return dir.listFiles().orEmpty().filter { it.isFile && (used == null || it.name in used) }.map { it.toBackup() }
    }

    /** Foto della spesa o degli alimenti (nomi in [names]). */
    private fun shoppingPhotoFiles(names: Set<String>): List<BAudio> =
        names.map { c.shopping.photoFile(it) }.filter { it.isFile }.map { it.toBackup() }

    /** Foto dello sfondo del saluto (null = nessuna foto). */
    private fun bannerPhotoFile(name: String?): BAudio? =
        name?.let { BannerPhoto.file(context, it) }?.takeIf { it.isFile }?.toBackup()

    private suspend fun snapshot(p: Set<BackupPart>): BackupFile {
        val db = c.database
        val order = c.settings.order.first()
        val reminders = c.settings.current()
        val morning = c.settings.morningNow()
        val themes = c.themes.state.first()
        val look = c.settings.appearanceNow()
        val health = c.health.prefsNow()
        val meds = BackupPart.MEDICINES in p
        val money = BackupPart.MONEY in p
        val notes = BackupPart.NOTES in p
        val tasks = BackupPart.TASKS in p
        val deadlines = BackupPart.DEADLINES in p
        val news = BackupPart.NEWS in p
        val shopping = BackupPart.SHOPPING in p
        val diets = BackupPart.DIETS in p
        val loyalty = BackupPart.LOYALTY in p
        val noteRows = if (notes) db.notes().notes() else emptyList()
        // Le impostazioni di spese, prodotti seguiti e spedizioni solo con la parte Spese.
        val moneyPrefs = if (money) c.money.prefs.first() else null
        val pricePrefs = if (money) c.prices.prefs.first() else null
        val parcelPrefs = if (money) c.parcels.prefs.first() else null
        return BackupFile(
            version = 1,
            createdAt = System.currentTimeMillis(),
            parts = p.map { it.name },
            cities = if (BackupPart.WEATHER in p) c.cities.cities.first() else emptyList(),
            useGps = c.cities.useGps.first(),
            settings = BackupSettings(
                orderMode = order.mode.name,
                manualOrder = OrderSettingsCodec.encodeOrder(order.manualOrder),
                weights = OrderSettingsCodec.encodeWeights(order.weights),
                weatherOnTop = order.weatherOnTop,
                remindersEnabled = reminders.enabled,
                remindersMinute = reminders.minuteOfDay,
                morningEnabled = morning.enabled,
                morningMinute = morning.minuteOfDay,
                birthdaysEnabled = c.birthdays.enabled.first(),
                headerBanner = look.banner.name,
                headerBannerPhoto = if (BackupPart.SETTINGS !in p) null else bannerPhotoFile(look.bannerPhoto),
                reviewInviteDone = c.settings.invites.first().reviewDone,
            ),
            deadlines = if (!deadlines) emptyList() else db.deadlines().all().map { BDeadline(it.id, it.title, it.dueEpochDay, it.notifyDaysBefore, it.repeatMonths, it.category, it.createdAt, it.completedAt, it.repeatDays, it.monthDay) },
            includesMedicines = meds,
            medicines = if (!meds) emptyList() else db.medicines().allWithDeleted().map { BMedicine(it.id, it.name, it.dose, it.times, it.weekdaysMask, it.pillsLeft, it.pillsPerDose, it.remind, it.createdAt, it.startEpochDay, it.endEpochDay, it.everyDays, it.intervalHours, it.asNeeded, it.deleted, it.endedAt, it.stockAlerted) },
            intakes = if (!meds) emptyList() else db.medicines().allIntakes().map { BIntake(it.medicineId, it.epochDay, it.minuteOfDay, it.takenAt) },
            tasks = if (!tasks) emptyList() else db.tasks().allTasks().map { BTask(it.id, it.title, it.weekdaysMask, it.position, it.createdEpochDay, it.deletedEpochDay) },
            completions = if (!tasks) emptyList() else db.tasks().allCompletions().map { BCompletion(it.taskId, it.epochDay, it.doneAt) },
            newsSources = if (!news) emptyList() else db.news().sources().map { BSource(it.type, it.title, it.feedUrl, it.query) },
            deadlineArchive = if (!deadlines) emptyList() else db.deadlines().allDone().map { BDone(it.deadlineId, it.title, it.category, it.dueEpochDay, it.doneAt) },
            birthdays = if (BackupPart.BIRTHDAYS !in p) emptyList() else db.birthdays().all().map { BBirthday(it.name, it.month, it.day, it.year, it.source) },
            expenses = if (!money) emptyList() else db.money().all().map { BExpense(it.id, it.amountCents, it.currency, it.income, it.categoryId, it.note, it.sourceApp, it.at, it.epochDay, it.auto) },
            expenseCategories = if (!money) emptyList() else db.money().categories().map { BExpenseCategory(it.id, it.name, it.emoji, it.color, it.position, it.deleted) },
            moneyApps = moneyPrefs?.apps?.toList().orEmpty(),
            moneySymbols = moneyPrefs?.symbols.orEmpty(),
            moneyRules = moneyPrefs?.rules.orEmpty(),
            moods = if (BackupPart.MOOD !in p) emptyList() else db.health().moods().map { BMood(it.epochDay, it.level, it.note, it.factors, it.at) },
            periods = if (BackupPart.CYCLE !in p) emptyList() else db.health().periods().map { BPeriod(it.startEpochDay, it.endEpochDay) },
            cycleDays = if (BackupPart.CYCLE !in p) null else db.health().cycleDays().map {
                BCycleDay(it.epochDay, it.flow, it.symptoms, it.moods, it.temperature, it.sex, it.protectedSex, it.orgasm, it.masturbation, it.note, it.at)
            },
            moodEnabled = health.mood,
            cycleEnabled = health.cycle,
            // Promemoria serale dell'umore, con la parte Umore (revisione, punto 63: prima non entrava nel backup e su un
            // telefono nuovo restava spento).
            moodReminder = if (BackupPart.MOOD in p) health.moodReminder else null,
            moodReminderMinute = if (BackupPart.MOOD in p) health.moodMinute else null,
            notes = noteRows.map { BNote(it.id, it.title, it.description, it.html, it.plain, it.drawing, it.folderId, it.categoryId, it.tags, it.color, it.background, it.pinned, it.createdAt, it.updatedAt, it.checklist, it.remindAt, it.audio, it.font) },
            noteAudio = if (!notes) emptyList() else noteAudioFiles(noteRows.map { it.audio }),
            noteFolders = if (!notes) emptyList() else db.notes().folders().map { BNoteFolder(it.id, it.name, it.color, it.createdAt) },
            noteCategories = if (!notes) emptyList() else db.notes().categories().map { BNoteCategory(it.id, it.name, it.color) },
            todos = if (!tasks) emptyList() else db.todos().all().map { BTodo(it.id, it.title, it.epochDay, it.minuteOfDay, it.remind, it.doneEpochDay, it.doneAt, it.createdAt, it.undated) },
            budgets = if (!money) emptyList() else db.money().budgets().map { BBudget(it.categoryId, it.cents, it.currency) },
            subscriptions = if (!money) emptyList() else db.money().subscriptions().map { BSubscription(it.id, it.name, it.cents, it.currency, it.categoryId, it.everyMonths, it.deadlineId, it.autoRecord, it.createdAt, it.deletedAt, it.endEpochDay, it.interestBp) },
            priceItems = if (!money) emptyList() else db.prices().items().map { BPriceItem(it.id, it.url, it.title, it.imageUrl, it.currency, it.cents, it.targetCents, it.available, it.checkedAt, it.createdAt, it.priority, it.notifiedCents) },
            priceFrequency = pricePrefs?.frequency?.name,
            priceAllFast = pricePrefs?.allFast == true,
            priceFastMinutes = pricePrefs?.fastMinutes,
            pricePoints = if (!money) emptyList() else db.prices().points().map { BPricePoint(it.itemId, it.at, it.cents) },
            parcels = if (!money) emptyList() else db.parcels().all().map { BParcel(it.number, it.carrier, it.url, it.title, it.status, it.events, it.checkedAt, it.createdAt, it.deliveredAt, it.priority) },
            parcelFrequency = parcelPrefs?.frequency?.name,
            parcelAllFast = parcelPrefs?.allFast == true,
            parcelFastMinutes = parcelPrefs?.fastMinutes,
            shoppingLists = if (!shopping) emptyList() else db.shopping().lists().map { BShoppingList(it.id, it.name, it.plannedEpochDay, it.completedAt, it.createdAt, it.receiptPhoto, it.store) },
            shoppingItems = if (!shopping) emptyList() else db.shopping().items().map { BShoppingItem(it.listId, it.name, it.photo, it.priceCents, it.bought, it.position, it.createdAt) },
            shoppingPhotos = if (!shopping) emptyList() else shoppingPhotoFiles(c.shopping.listPhotos()),
            diets = if (!diets) emptyList() else db.diets().diets().map { BDiet(it.id, it.name, it.byWeekday, it.createdAt, it.showToday) },
            foodPhotos = if (!diets) emptyList() else shoppingPhotoFiles(c.shopping.foodPhotos() + c.shopping.recipePhotos()),
            recipes = if (!diets) emptyList() else db.diets().recipes().map { BRecipe(it.id, it.name, it.servings, it.steps, it.photo, it.createdAt) },
            recipeIngredients = if (!diets) emptyList() else db.diets().ingredients().map { BRecipeIngredient(it.recipeId, it.name, it.quantity, it.photo, it.position) },
            dietRecipes = if (!diets) emptyList() else db.diets().dietRecipes().map { BDietRecipe(it.dietId, it.recipeId, it.meal, it.weekday, it.position, it.createdAt) },
            loyaltyCards = if (!loyalty) emptyList() else db.shopping().cards().map { BLoyaltyCard(it.store, it.number, it.format, it.frontPhoto, it.backPhoto, it.note, it.createdAt) },
            loyaltyPhotos = if (!loyalty) emptyList() else shoppingPhotoFiles(c.shopping.cardPhotos()),
            dietItems = if (!diets) emptyList() else db.diets().items().map { BDietItem(it.dietId, it.foodId, it.meal, it.weekday, it.grams, it.position, it.createdAt) },
            foods = if (!diets) emptyList() else db.diets().foods().map {
                BFood(
                    it.id, it.name, it.brand, it.barcode, it.imageUrl, it.quantity, it.servingSize, it.ingredients, it.allergens, it.nutriScore,
                    it.nova, it.kcal, it.fat, it.saturatedFat, it.carbs, it.sugars, it.fiber, it.proteins, it.salt, it.createdAt, it.photo,
                )
            },
            savedArticles = if (!news) emptyList() else db.news().saved().map { BSaved(it.link, it.title, it.source, it.publisher, it.publishedAt, it.savedAt, it.content, it.sources) },
            newsMutedWords = if (!news) null else c.news.mutedWordsNow().sorted(),
            newsHistory = if (BackupPart.NEWS_HISTORY !in p) emptyList() else db.news().history().map { BHistory(it.link, it.title, it.source, it.publisher, it.publishedAt, it.openedAt, it.sources) },
            // Temi creati o modificati dall'utente e quelli scelti per il chiaro e lo scuro.
            themes = if (BackupPart.THEMES !in p) emptyList() else themes.all.filter { !themes.isBuiltIn(it.id) || it.id in themes.edited },
            themeLightId = if (BackupPart.THEMES in p) themes.lightId else null,
            themeDarkId = if (BackupPart.THEMES in p) themes.darkId else null,
        )
    }

    /** Legge un file di backup scelto dall'utente (senza ripristinare niente). */
    suspend fun read(uri: Uri): BackupFile = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: error("cannot read")
        input.buffered().use { decode(it) }
    }

    /** Scarica e legge un backup da Google Drive (senza ripristinare niente), passando da un file nella cache. */
    suspend fun readFromDrive(token: String, id: String): BackupFile {
        val tmp = withContext(Dispatchers.IO) { tempFile("restore-") }
        try {
            DriveBackup.download(token, id, tmp)
            return withContext(Dispatchers.IO) { tmp.inputStream().buffered().use { decode(it) } }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { tmp.delete() }
        }
    }


    /**
     * Ripristina dal [file] solo le parti [chosen] (tra quelle che contiene): i loro dati sul telefono si sostituiscono
     * con quelli del file, il resto non si tocca. Il messaggio per l'utente lo fa chi chiama, dalle parti scelte
     * (`restoredMessage`) e dai file che non si sono potuti scrivere ([RestoreReport]).
     */
    suspend fun restore(file: BackupFile, chosen: Set<BackupPart>): RestoreReport = withContext(Dispatchers.IO) {
        val db = c.database
        val p = file.includedParts() intersect chosen
        require(p.isNotEmpty()) { "nothing to restore" }
        // Note con un promemoria che il ripristino sostituisce: le loro sveglie restavano (revisione, punto 58). Se il
        // backup aveva una nota con lo stesso numero e un promemoria, all'ora vecchia poteva suonare quello, in anticipo.
        var replacedReminders = emptyList<Long>()
        try { db.withTransaction {
            if (BackupPart.NOTES in p) replacedReminders = db.notes().withReminder().map { it.id }
            val sql = db.openHelper.writableDatabase
            p.flatMap { BackupPart.tables(it) }.forEach { table -> sql.execSQL("DELETE FROM `$table`") }
            if (BackupPart.MOOD in p) file.moods.forEach { b -> db.health().putMood(MoodEntity(b.epochDay, b.level, b.note, b.factors, b.at)) }
            if (BackupPart.CYCLE in p) file.periods.forEach { b -> db.health().putPeriod(PeriodEntity(startEpochDay = b.startEpochDay, endEpochDay = b.endEpochDay)) }
            // Diario del ciclo: solo se il file lo contiene (un backup di prima del 23/11/2026 non lo svuota).
            if (BackupPart.CYCLE in p) file.cycleDays?.let { days ->
                db.health().deleteAllCycleDays()
                days.forEach { b ->
                    db.health().putCycleDay(
                        CycleDayEntity(b.epochDay, b.flow, b.symptoms, b.moods, b.temperature, b.sex, b.protectedSex, b.orgasm, b.masturbation, b.note, b.at),
                    )
                }
            }
            if (BackupPart.DEADLINES in p) {
                file.deadlines.forEach { db.deadlines().insert(DeadlineEntity(it.id, it.title, it.dueEpochDay, it.notifyDaysBefore, it.repeatMonths, it.category, it.createdAt, it.completedAt, repeatDays = it.repeatDays, monthDay = it.monthDay)) }
                file.deadlineArchive.forEach { db.deadlines().insertDone(DeadlineDoneEntity(deadlineId = it.deadlineId, title = it.title, category = it.category, dueEpochDay = it.dueEpochDay, doneAt = it.doneAt)) }
            }
            if (BackupPart.MEDICINES in p) {
                file.medicines.forEach { db.medicines().insert(MedicineEntity(it.id, it.name, it.dose, it.times, it.weekdaysMask, it.pillsLeft, it.pillsPerDose, it.remind, it.createdAt, it.startEpochDay, it.endEpochDay, it.everyDays, it.intervalHours, it.asNeeded, deleted = it.deleted, endedAt = it.endedAt, stockAlerted = it.stockAlerted)) }
                file.intakes.forEach { db.medicines().insertIntake(MedicineIntakeEntity(medicineId = it.medicineId, epochDay = it.epochDay, minuteOfDay = it.minuteOfDay, takenAt = it.takenAt)) }
            }
            if (BackupPart.TASKS in p) {
                file.tasks.forEach { db.tasks().insert(TaskEntity(it.id, it.title, it.weekdaysMask, it.position, it.createdEpochDay, it.deletedEpochDay)) }
                file.completions.forEach { db.tasks().insertCompletion(TaskCompletionEntity(taskId = it.taskId, epochDay = it.epochDay, doneAt = it.doneAt)) }
                file.todos.forEach { db.todos().insert(TodoEntity(it.id, it.title, it.epochDay, it.minuteOfDay, it.remind, it.doneEpochDay, it.doneAt, it.createdAt, it.undated)) }
            }
            if (BackupPart.NEWS in p) {
                file.newsSources.forEach { db.news().insertSource(NewsSourceEntity(type = it.type, title = it.title, feedUrl = it.feedUrl, query = it.query)) }
                file.savedArticles.forEach { b -> db.news().putSaved(SavedArticleEntity(b.link, b.title, b.source, b.publisher, b.publishedAt, b.savedAt, b.content, b.sources)) }
            }
            if (BackupPart.NEWS_HISTORY in p) {
                file.newsHistory.forEach { b -> db.news().putHistory(NewsHistoryEntity(b.link, b.title, b.source, b.publisher, b.publishedAt, b.openedAt, b.sources)) }
            }
            if (BackupPart.BIRTHDAYS in p) {
                db.birthdays().insertAll(file.birthdays.map { b -> BirthdayEntity(name = b.name, month = b.month, day = b.day, year = b.year, source = b.source) })
            }
            if (BackupPart.NOTES in p) {
                file.noteFolders.forEach { b -> db.notes().insertFolder(NoteFolderEntity(b.id, b.name, b.color, b.createdAt)) }
                file.noteCategories.forEach { b -> db.notes().insertCategory(NoteCategoryEntity(b.id, b.name, b.color)) }
                file.notes.forEach { b -> db.notes().insert(NoteEntity(b.id, b.title, b.description, b.html, b.plain, b.drawing, b.folderId, b.categoryId, b.tags, b.color, b.background, b.pinned, b.createdAt, b.updatedAt, b.checklist, b.remindAt, b.audio, b.font)) }
            }
            if (BackupPart.MONEY in p) restoreMoney(file)
            if (BackupPart.SHOPPING in p) restoreShopping(file)
            if (BackupPart.LOYALTY in p) {
                file.loyaltyCards.forEach { b ->
                    db.shopping().insertCard(
                        LoyaltyCardEntity(
                            store = b.store, number = b.number, format = b.format, frontPhoto = onlyName(b.frontPhoto),
                            backPhoto = onlyName(b.backPhoto), note = b.note, createdAt = b.createdAt,
                        ),
                    )
                }
            }
            if (BackupPart.DIETS in p) restoreDiets(file)
            // Abbonamenti e loro scadenze possono arrivare da backup diversi: si ricollegano.
            if (BackupPart.MONEY in p || BackupPart.DEADLINES in p) {
                relinkSubscriptions(
                    db.money().subscriptions(), db.deadlines().all(),
                    sameBackup = BackupPart.MONEY in p && BackupPart.DEADLINES in p,
                ).forEach { s -> db.money().updateSubscription(s) }
            }
            // Da qui un editor aperto prima non salva più sopra le note ripristinate (revisione, punto 48).
            if (BackupPart.NOTES in p) c.notes.markRestored()
        } } finally {
            // Anche se la transazione non si chiude: gli editor ripartono dal database invece di non salvare più.
            if (BackupPart.NOTES in p) c.notes.publishRestored()
        }
        // Solo a ripristino riuscito (altrimenti le note restano quelle di prima, con le loro sveglie). I promemoria delle
        // note ripristinate li riprogramma poi `BackupViewModel.afterRestore`.
        replacedReminders.forEach { NoteReminders.cancelAlarm(context, it) }
        // File delle note vocali. Quelli non scritti si contano: prima il ripristino diceva «riuscito» e basta
        // (revisione, punto 85).
        var missingVoiceNotes = 0
        if (BackupPart.NOTES in p) c.notes.audioDir?.let { dir ->
            dir.mkdirs()
            missingVoiceNotes = writeEach(file.noteAudio, "Nota vocale del backup non scritta") { a ->
                File(dir, File(a.name).name).writeBytes(a.bytes()) // solo il nome, niente percorsi
            }
            // Via i file che nessuna nota cita più (quelli delle note appena sostituite): prima restavano per sempre e
            // finivano in ogni backup. Se una nota non si legge non si cancella niente.
            NotesRepository.audioNames(db.notes().notes().map { it.audio })?.let { used ->
                dir.listFiles().orEmpty().filter { it.isFile && it.name !in used }.forEach { runCatching { it.delete() } }
            }
        }
        // Foto della spesa, degli alimenti e delle carte fedeltà: quelle del file, poi via quelle che nessuno usa più.
        var missingPhotos = 0
        if (BackupPart.SHOPPING in p || BackupPart.DIETS in p || BackupPart.LOYALTY in p) {
            c.shopping.photoDir.mkdirs()
            val photos = (if (BackupPart.SHOPPING in p) file.shoppingPhotos else emptyList()) +
                (if (BackupPart.DIETS in p) file.foodPhotos else emptyList()) +
                (if (BackupPart.LOYALTY in p) file.loyaltyPhotos else emptyList())
            missingPhotos = writeEach(photos, "Foto del backup non scritta") { a -> c.shopping.photoFile(a.name).writeBytes(a.bytes()) }
            c.shopping.cleanPhotos()
        }
        // La foto dello sfondo del saluto conta tra le foto (scelta dell'utente del 25/11/2026).
        if (!restorePrefs(file, p)) missingPhotos++
        RestoreReport(missingPhotos = missingPhotos, missingVoiceNotes = missingVoiceNotes)
    }

    private suspend fun restoreMoney(file: BackupFile) {
        val db = c.database
        file.expenseCategories.forEach { db.money().insertCategory(ExpenseCategoryEntity(it.id, it.name, it.emoji, it.color, it.position, it.deleted)) }
        file.expenses.forEach { db.money().insert(ExpenseEntity(it.id, it.amountCents, it.currency, it.income, it.categoryId, it.note, it.sourceApp, it.at, it.epochDay, it.auto)) }
        file.budgets.forEach { db.money().putBudget(BudgetEntity(it.categoryId, it.cents, it.currency)) }
        file.subscriptions.forEach { b -> db.money().insertSubscription(SubscriptionEntity(b.id, b.name, b.cents, b.currency, b.categoryId, b.everyMonths, b.deadlineId, b.autoRecord, b.createdAt, b.deletedAt, b.endEpochDay, b.interestBp)) }
        file.priceItems.forEach { b ->
            db.prices().insert(
                PriceItemEntity(
                    id = b.id, url = b.url, title = b.title, imageUrl = b.imageUrl, currency = b.currency, cents = b.cents,
                    targetCents = b.targetCents, available = b.available, checkedAt = b.checkedAt, createdAt = b.createdAt,
                    priority = b.priority, notifiedCents = b.notifiedCents,
                ),
            )
        }
        file.pricePoints.forEach { b -> db.prices().insertPoint(PricePointEntity(itemId = b.itemId, at = b.at, cents = b.cents)) }
        file.parcels.forEach { b ->
            db.parcels().insert(
                ParcelEntity(
                    number = b.number, carrier = b.carrier, url = b.url, title = b.title, status = b.status, events = b.events,
                    checkedAt = b.checkedAt, createdAt = b.createdAt, deliveredAt = b.deliveredAt, priority = b.priority,
                ),
            )
        }
    }

    private suspend fun restoreShopping(file: BackupFile) {
        val db = c.database
        file.shoppingLists.forEach { b ->
            db.shopping().insertList(ShoppingListEntity(b.id, b.name, b.plannedEpochDay, b.completedAt, b.createdAt, onlyName(b.receiptPhoto), b.store))
        }
        db.shopping().insertItems(
            file.shoppingItems.map { b ->
                ShoppingItemEntity(
                    listId = b.listId, name = b.name, photo = onlyName(b.photo), priceCents = b.priceCents,
                    bought = b.bought, position = b.position, createdAt = b.createdAt,
                )
            },
        )
    }

    private suspend fun restoreDiets(file: BackupFile) {
        val db = c.database
        file.foods.forEach { b ->
            db.diets().insertFood(
                FoodEntity(
                    b.id, b.name, b.brand, b.barcode, b.imageUrl, b.quantity, b.servingSize, b.ingredients, b.allergens, b.nutriScore,
                    b.nova, b.kcal, b.fat, b.saturatedFat, b.carbs, b.sugars, b.fiber, b.proteins, b.salt, b.createdAt, b.photo,
                ),
            )
        }
        file.diets.forEach { b -> db.diets().insertDiet(DietEntity(b.id, b.name, b.byWeekday, b.createdAt, b.showToday)) }
        db.diets().insertItems(
            file.dietItems.map { b ->
                DietItemEntity(
                    dietId = b.dietId, foodId = b.foodId, meal = b.meal, weekday = b.weekday, grams = b.grams, position = b.position, createdAt = b.createdAt,
                )
            },
        )
        // Ricette (dal 01/12/2026) con gli id del file: ingredienti e pasti delle diete le ritrovano.
        file.recipes.forEach { b ->
            db.diets().insertRecipe(RecipeEntity(b.id, b.name, b.servings, b.steps, onlyName(b.photo), b.createdAt))
        }
        db.diets().insertIngredients(
            file.recipeIngredients.map { b -> RecipeIngredientEntity(recipeId = b.recipeId, name = b.name, quantity = b.quantity, photo = onlyName(b.photo), position = b.position) },
        )
        db.diets().insertDietRecipes(
            file.dietRecipes.map { b -> DietRecipeEntity(dietId = b.dietId, recipeId = b.recipeId, meal = b.meal, weekday = b.weekday, position = b.position, createdAt = b.createdAt) },
        )
    }

    /**
     * Impostazioni, città, temi e preferenze delle parti [p] (fuori dal database). Restituisce `false` se la foto dello
     * sfondo del saluto c'era nel file ma non si è potuta scrivere.
     */
    private suspend fun restorePrefs(file: BackupFile, p: Set<BackupPart>): Boolean {
        var bannerPhotoWritten = true
        if (BackupPart.WEATHER in p) c.cities.replaceAll(file.cities, file.useGps)
        if (BackupPart.SETTINGS in p) {
            val s = file.settings
            c.settings.saveOrder(
                OrderSettings(
                    mode = enumOrNull<OrderMode>(s.orderMode) ?: OrderMode.DYNAMIC,
                    manualOrder = OrderSettingsCodec.decodeOrder(s.manualOrder),
                    weights = OrderSettingsCodec.decodeWeights(s.weights),
                    weatherOnTop = s.weatherOnTop,
                ),
            )
            c.settings.setRemindersEnabled(s.remindersEnabled)
            c.settings.setReminderTime(s.remindersMinute)
            c.settings.setMorningEnabled(s.morningEnabled)
            c.settings.setMorningTime(s.morningMinute)
            c.birthdays.setEnabled(s.birthdaysEnabled)
            // L'invito alla recensione non torna su un telefono nuovo (scelta dell'utente del 02/12/2026: dopo una
            // risposta «non compare mai più»). Si accende soltanto: un file di prima non lo rimette in vista.
            if (s.reviewInviteDone) c.settings.setReviewInviteDone()
            enumOrNull<HeaderBanner>(s.headerBanner)?.let { banner ->
                // Testo della foto rovinato: una foto mancante come le altre, non un ripristino fermato a metà (con il
                // database già sostituito e il messaggio «nessun dato è stato cambiato»).
                val photo = s.headerBannerPhoto?.let { a ->
                    runLogged("Foto dello sfondo del saluto non ripristinata") { a.bytes() }.getOrNull()?.let { BannerPhoto.restore(context, it) }
                }
                if (s.headerBannerPhoto != null && photo == null) bannerPhotoWritten = false
                // Foto attiva ma non nel file: meglio nessuno sfondo che un riquadro vuoto.
                val shown = if (banner == HeaderBanner.PHOTO && photo == null && c.settings.appearanceNow().bannerPhoto == null) HeaderBanner.NONE else banner
                c.settings.setHeaderBanner(shown, photo)
            }
        }
        if (BackupPart.MONEY in p) {
            if (file.moneySymbols.isNotEmpty()) c.money.setSymbols(file.moneySymbols)
            c.money.setApps(file.moneyApps.toSet())
            c.money.setRules(file.moneyRules)
            enumOrNull<PriceFrequency>(file.priceFrequency)?.let { f -> c.prices.setFrequency(f) }
            c.prices.setAllFast(file.priceAllFast)
            file.priceFastMinutes?.let { m -> c.prices.setFastMinutes(m) }
            enumOrNull<PriceFrequency>(file.parcelFrequency)?.let { f -> c.parcels.setFrequency(f) }
            c.parcels.setAllFast(file.parcelAllFast)
            file.parcelFastMinutes?.let { m -> c.parcels.setFastMinutes(m) }
        }
        if (BackupPart.MOOD in p) {
            c.health.setMoodEnabled(file.moodEnabled)
            // Un backup di prima non ha il promemoria: si lascia com'è sul telefono.
            file.moodReminder?.let { on -> c.health.setMoodReminder(on, file.moodReminderMinute ?: c.health.prefsNow().moodMinute) }
        }
        if (BackupPart.CYCLE in p) c.health.setCycleEnabled(file.cycleEnabled)
        // Un backup di prima non ha le parole: restano quelle del telefono.
        if (BackupPart.NEWS in p) file.newsMutedWords?.let { words -> c.news.setMutedWords(words) }
        if (BackupPart.THEMES in p) c.themes.restore(file.themes, file.themeLightId, file.themeDarkId)
        return bannerPhotoWritten
    }

    companion object {
        /** Formato dei file di backup: lo stesso per scrivere e per leggere (anche i file vecchi). */
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

        /**
         * Scrive il backup a flusso. Prima si creava tutto il testo in memoria e poi i suoi byte: con molte foto o
         * note vocali servivano 4-6 volte la loro dimensione e il backup non riusciva (revisione del 17/11/2026,
         * punto 14). Il testo scritto è lo stesso di prima (test `BackupFormatTest`).
         */
        @OptIn(ExperimentalSerializationApi::class)
        internal fun write(backup: BackupFile, out: OutputStream) = json.encodeToStream(BackupFile.serializer(), backup, out)

        /**
         * Letto a flusso: prima il file diventava byte, poi testo e solo dopo backup, tre copie in memoria insieme.
         * Un file senza l'elenco delle parti si rifiuta ([BackupWithoutPartsException]).
         */
        @OptIn(ExperimentalSerializationApi::class)
        internal fun decode(input: InputStream): BackupFile =
            json.decodeFromStream(BackupFile.serializer(), input).also { file ->
                require(file.version == 1) { "unsupported version" }
                if (file.parts == null) throw BackupWithoutPartsException()
            }
    }
}

/**
 * Backup senza l'elenco delle parti: erano i file delle versioni di prova, fatti prima che si scegliessero le parti
 * (16/11/2026). Scelta dell'utente del 24/11/2026: non si leggono più (prima valevano «tutto tranne i temi»). Si
 * rifiutano con il messaggio di file non valido, dal selettore dei file e da Google Drive, e sul telefono non cambia
 * niente.
 */
class BackupWithoutPartsException : IllegalArgumentException("backup without parts")

@Serializable
data class BackupFile(
    val version: Int,
    val createdAt: Long,
    /**
     * Parti contenute (nomi di [BackupPart]), sempre scritte. Null = file delle versioni di prova, rifiutato in lettura
     * ([BackupWithoutPartsException]): il valore predefinito serve a riconoscerlo invece di un errore qualsiasi.
     */
    val parts: List<String>? = null,
    val cities: List<SavedCity>,
    val useGps: Boolean,
    val settings: BackupSettings,
    /**
     * Se il file contiene i dati di salute. Si scrive ancora (il formato del file non cambia) ma non si legge più: le
     * parti di salute contenute stanno in [parts].
     */
    val includesMedicines: Boolean = true,
    val deadlines: List<BDeadline>,
    val medicines: List<BMedicine>,
    val intakes: List<BIntake>,
    val tasks: List<BTask>,
    val completions: List<BCompletion>,
    val newsSources: List<BSource>,
    val deadlineArchive: List<BDone> = emptyList(),
    val birthdays: List<BBirthday> = emptyList(),
    val todos: List<BTodo> = emptyList(),
    val expenses: List<BExpense> = emptyList(),
    val expenseCategories: List<BExpenseCategory> = emptyList(),
    val moneyApps: List<String> = emptyList(),
    val moneySymbols: List<String> = emptyList(),
    val moods: List<BMood> = emptyList(),
    val periods: List<BPeriod> = emptyList(),
    val notes: List<BNote> = emptyList(),
    val noteFolders: List<BNoteFolder> = emptyList(),
    val noteCategories: List<BNoteCategory> = emptyList(),
    val moodEnabled: Boolean = false,
    val cycleEnabled: Boolean = false,
    /** Promemoria serale dell'umore e il suo orario (minuti dalla mezzanotte); null = non nel file (backup di prima). */
    val moodReminder: Boolean? = null,
    val moodReminderMinute: Int? = null,
    val budgets: List<BBudget> = emptyList(),
    val subscriptions: List<BSubscription> = emptyList(),
    val savedArticles: List<BSaved> = emptyList(),
    /** Storico delle notizie aperte (solo se l'utente l'ha scelto). */
    val newsHistory: List<BHistory> = emptyList(),
    val noteAudio: List<BAudio> = emptyList(),
    val themes: List<AppTheme> = emptyList(),
    val themeLightId: String? = null,
    val themeDarkId: String? = null,
    /** Regole automatiche delle categorie delle spese. */
    val moneyRules: List<MoneyRule> = emptyList(),
    /** Prodotti seguiti e lo storico dei loro prezzi (parte Spese). */
    val priceItems: List<BPriceItem> = emptyList(),
    val pricePoints: List<BPricePoint> = emptyList(),
    /** Frequenza dei controlli dei prezzi ([it.daybriefing.app.data.prices.PriceFrequency]); null = non nel file. */
    val priceFrequency: String? = null,
    val priceAllFast: Boolean = false,
    /** Minuti tra i controlli dei prodotti prioritari (5 o 10); null = non nel file. */
    val priceFastMinutes: Int? = null,
    /** Spedizioni seguite (parte Spese). */
    val parcels: List<BParcel> = emptyList(),
    /** Frequenza dei controlli delle spedizioni non prioritarie; null = non nel file. */
    val parcelFrequency: String? = null,
    val parcelAllFast: Boolean = false,
    /** Minuti tra i controlli delle spedizioni prioritarie (15 o 30); null = non nel file. */
    val parcelFastMinutes: Int? = null,
    /** Liste della spesa, i loro articoli e le foto (parte [BackupPart.SHOPPING]). */
    val shoppingLists: List<BShoppingList> = emptyList(),
    val shoppingItems: List<BShoppingItem> = emptyList(),
    val shoppingPhotos: List<BAudio> = emptyList(),
    /** Diete e alimenti salvati (parte [BackupPart.DIETS]). */
    val diets: List<BDiet> = emptyList(),
    val dietItems: List<BDietItem> = emptyList(),
    val foods: List<BFood> = emptyList(),
    /** Foto scelte per gli alimenti, le ricette e i loro ingredienti (parte [BackupPart.DIETS]). */
    val foodPhotos: List<BAudio> = emptyList(),
    /** Ricette, i loro ingredienti e le ricette nei pasti delle diete (parte [BackupPart.DIETS], dal 01/12/2026). */
    val recipes: List<BRecipe> = emptyList(),
    val recipeIngredients: List<BRecipeIngredient> = emptyList(),
    val dietRecipes: List<BDietRecipe> = emptyList(),
    /** Carte fedeltà e le loro foto (parte [BackupPart.LOYALTY]). */
    val loyaltyCards: List<BLoyaltyCard> = emptyList(),
    val loyaltyPhotos: List<BAudio> = emptyList(),
    /** Parole da nascondere nelle notizie (parte [BackupPart.NEWS]); null = non nel file (backup di prima del 23/11/2026). */
    val newsMutedWords: List<String>? = null,
    /**
     * Diario del ciclo (parte [BackupPart.CYCLE]); null = non nel file (backup di prima del 23/11/2026): al ripristino
     * il diario sul telefono non si tocca, così un backup vecchio non lo svuota.
     */
    val cycleDays: List<BCycleDay>? = null,
)

@Serializable data class BCycleDay(
    val epochDay: Long, val flow: Int = 0, val symptoms: String = "", val moods: String = "", val temperature: Double? = null,
    val sex: Int = 0, val protectedSex: Boolean? = null, val orgasm: Boolean? = null, val masturbation: Boolean = false,
    val note: String = "", val at: Long = 0,
)

@Serializable data class BShoppingList(
    val id: Long, val name: String = "", val plannedEpochDay: Long? = null, val completedAt: Long? = null, val createdAt: Long,
    val receiptPhoto: String? = null,
    val store: String = "",
)
@Serializable data class BLoyaltyCard(
    val store: String, val number: String = "", val format: String? = null, val frontPhoto: String? = null, val backPhoto: String? = null,
    val note: String = "", val createdAt: Long = 0,
)
@Serializable data class BShoppingItem(
    val listId: Long, val name: String, val photo: String? = null, val priceCents: Long? = null, val bought: Boolean = false,
    val position: Int = 0, val createdAt: Long,
)
@Serializable data class BDiet(val id: Long, val name: String, val byWeekday: Boolean = false, val createdAt: Long, val showToday: Boolean = true)
@Serializable data class BDietItem(
    val dietId: Long, val foodId: Long, val meal: String, val weekday: Int = 0, val grams: Double? = null, val position: Int = 0, val createdAt: Long,
)
@Serializable data class BRecipe(
    val id: Long, val name: String, val servings: Int? = null, val steps: String = "", val photo: String? = null, val createdAt: Long = 0,
)
@Serializable data class BRecipeIngredient(val recipeId: Long, val name: String, val quantity: String = "", val photo: String? = null, val position: Int = 0)
@Serializable data class BDietRecipe(
    val dietId: Long, val recipeId: Long, val meal: String, val weekday: Int = 0, val position: Int = 0, val createdAt: Long = 0,
)
@Serializable data class BFood(
    val id: Long, val name: String, val brand: String = "", val barcode: String = "", val imageUrl: String? = null, val quantity: String = "",
    val servingSize: String = "", val ingredients: String = "", val allergens: String = "", val nutriScore: String = "", val nova: Int? = null,
    val kcal: Double? = null, val fat: Double? = null, val saturatedFat: Double? = null, val carbs: Double? = null, val sugars: Double? = null,
    val fiber: Double? = null, val proteins: Double? = null, val salt: Double? = null, val createdAt: Long,
    val photo: String? = null,
)

@Serializable data class BPriceItem(
    val id: Long, val url: String, val title: String, val imageUrl: String? = null, val currency: String, val cents: Long? = null,
    val targetCents: Long? = null, val available: Boolean = true, val checkedAt: Long? = null, val createdAt: Long,
    val priority: Boolean = false,
    /** Prezzo dell'ultimo avviso: senza, dopo un ripristino lo stesso avviso ripartiva (revisione, punto 54). */
    val notifiedCents: Long? = null,
)
@Serializable data class BPricePoint(val itemId: Long, val at: Long, val cents: Long)
@Serializable data class BParcel(
    val number: String, val carrier: String? = null, val url: String? = null, val title: String = "", val status: String = "UNKNOWN",
    val events: String = "[]", val checkedAt: Long? = null, val createdAt: Long, val deliveredAt: Long? = null,
    val priority: Boolean = false,
)

/** File dentro il backup (note vocali, foto della spesa): nome e contenuto in Base64. */
@Serializable data class BAudio(val name: String, val data: String)

/**
 * Esito di un ripristino riuscito: quante foto e note vocali del file non si sono potute scrivere (disco pieno, file
 * rovinato). Il messaggio all'utente dice quante mancano (revisione, punto 85; scelta dell'utente del 25/11/2026).
 */
data class RestoreReport(val missingPhotos: Int = 0, val missingVoiceNotes: Int = 0)

/**
 * Contenuto di un file del backup dal suo testo. Decodifica severa: un carattere non valido, o caratteri mancanti
 * quando i conti non tornano, sono un errore (`IllegalArgumentException`), così il file conta come non rimesso ([writeEach]) e non si scrive niente. Prima
 * `android.util.Base64` saltava i caratteri non validi e poteva scrivere senza errori una nota vocale che poi non si
 * ascoltava (revisione, punto 118). Legge lo stesso testo che scrive il backup (alfabeto normale, con «=», senza a capo).
 */
internal fun backupFileBytes(data: String): ByteArray = java.util.Base64.getDecoder().decode(data)

/** Scrive i [files] uno per uno con [write]; uno che non riesce va nel registro e non ferma gli altri. Restituisce quanti non sono stati scritti. */
internal fun writeEach(files: List<BAudio>, what: String, write: (BAudio) -> Unit): Int =
    files.count { a -> runLogged(what) { write(a) }.isFailure }

@Serializable data class BSaved(
    val link: String, val title: String, val source: String, val publisher: String?, val publishedAt: Long, val savedAt: Long, val content: String,
    val sources: String = "",
)

@Serializable data class BHistory(
    val link: String, val title: String, val source: String, val publisher: String?, val publishedAt: Long, val openedAt: Long, val sources: String = "",
)

@Serializable data class BBudget(val categoryId: Long, val cents: Long, val currency: String)
@Serializable data class BSubscription(
    val id: Long, val name: String, val cents: Long, val currency: String, val categoryId: Long?, val everyMonths: Int,
    val deadlineId: Long?, val autoRecord: Boolean, val createdAt: Long, val deletedAt: Long? = null,
    val endEpochDay: Long? = null, val interestBp: Int = 0,
)

@Serializable
data class BackupSettings(
    val orderMode: String,
    val manualOrder: String,
    val weights: String,
    val remindersEnabled: Boolean,
    val remindersMinute: Int,
    val morningEnabled: Boolean,
    val morningMinute: Int,
    val birthdaysEnabled: Boolean,
    /** Sfondo del saluto ([it.daybriefing.app.model.HeaderBanner]); null = file di prima, non si tocca. */
    val headerBanner: String? = null,
    /** La foto dello sfondo, se l'utente ne ha scelta una. */
    val headerBannerPhoto: BAudio? = null,
    /** «Meteo sempre in cima» (30/11/2026); i file di prima non l'hanno: acceso, come all'inizio. */
    val weatherOnTop: Boolean = true,
    /** Invito alla recensione già risposto (versione Play, 02/12/2026); i file di prima non l'hanno. */
    val reviewInviteDone: Boolean = false,
)

@Serializable data class BDeadline(val id: Long, val title: String, val dueEpochDay: Long, val notifyDaysBefore: Int, val repeatMonths: Int, val category: String, val createdAt: Long, val completedAt: Long?, val repeatDays: Int = 0, val monthDay: Int = 0)
@Serializable data class BNote(
    val id: Long, val title: String, val description: String, val html: String, val plain: String, val drawing: String, val folderId: Long?,
    val categoryId: Long?, val tags: String, val color: Int, val background: String, val pinned: Boolean, val createdAt: Long, val updatedAt: Long,
    val checklist: String = "", val remindAt: Long? = null, val audio: String = "",
    /** Carattere di tutta la nota; vuoto = quello dell'app. */
    val font: String = "",
)
@Serializable data class BNoteFolder(val id: Long, val name: String, val color: Int, val createdAt: Long)
@Serializable data class BNoteCategory(val id: Long, val name: String, val color: Int)
@Serializable data class BMood(val epochDay: Long, val level: Int, val note: String, val factors: String, val at: Long)
@Serializable data class BPeriod(val startEpochDay: Long, val endEpochDay: Long?)
@Serializable data class BExpense(val id: Long, val amountCents: Long, val currency: String, val income: Boolean, val categoryId: Long?, val note: String, val sourceApp: String?, val at: Long, val epochDay: Long, val auto: Boolean)
@Serializable data class BExpenseCategory(val id: Long, val name: String, val emoji: String, val color: Int, val position: Int, val deleted: Boolean = false)
@Serializable data class BTodo(val id: Long, val title: String, val epochDay: Long, val minuteOfDay: Int?, val remind: Boolean, val doneEpochDay: Long?, val doneAt: Long?, val createdAt: Long, val undated: Boolean = false)
@Serializable data class BBirthday(val name: String, val month: Int, val day: Int, val year: Int?, val source: String)
@Serializable data class BDone(val deadlineId: Long, val title: String, val category: String, val dueEpochDay: Long, val doneAt: Long)
@Serializable data class BMedicine(
    val id: Long, val name: String, val dose: String, val times: String, val weekdaysMask: Int, val pillsLeft: Int?, val pillsPerDose: Int,
    val remind: Boolean, val createdAt: Long,
    val startEpochDay: Long? = null, val endEpochDay: Long? = null, val everyDays: Int = 1, val intervalHours: Int = 0, val asNeeded: Boolean = false,
    /** Eliminata ma tenuta per lo storico delle dosi. */
    val deleted: Boolean = false,
    /** Periodo chiuso da un cambio di piano (millisecondi); null = no. */
    val endedAt: Long? = null,
    /** Avviso di scorta bassa già mandato: senza, dopo un ripristino ripartiva (revisione, punto 54). */
    val stockAlerted: Boolean = false,
)
@Serializable data class BIntake(val medicineId: Long, val epochDay: Long, val minuteOfDay: Int, val takenAt: Long)
@Serializable data class BTask(val id: Long, val title: String, val weekdaysMask: Int, val position: Int, val createdEpochDay: Long, val deletedEpochDay: Long? = null)
@Serializable data class BCompletion(val taskId: Long, val epochDay: Long, val doneAt: Long)
@Serializable data class BSource(val type: String, val title: String, val feedUrl: String, val query: String?)
