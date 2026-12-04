package it.daybriefing.app.data.news

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import it.daybriefing.app.data.runLogged
import it.daybriefing.app.data.db.NewsDao
import it.daybriefing.app.data.db.NewsHistoryEntity
import it.daybriefing.app.data.db.NewsItemEntity
import it.daybriefing.app.data.db.NewsSourceEntity
import it.daybriefing.app.data.db.SavedArticleEntity
import it.daybriefing.app.data.httpGet
import it.daybriefing.app.data.readUtf8
import it.daybriefing.app.model.NewsItem
import it.daybriefing.app.model.NewsSource
import it.daybriefing.app.model.NewsSourceType
import it.daybriefing.app.model.enumOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.URI
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Collections

/** Articolo salvato per dopo, con le sue fonti per i filtri di categoria. */
data class SavedArticle(val item: NewsItem, val savedAt: Long, val hasText: Boolean, val sources: List<SourceKey> = emptyList())

/** Una fonte com'era quando si è aperta la notizia: basta per ritrovarne la categoria anche se non la si segue più. */
data class SourceKey(val type: NewsSourceType, val feedUrl: String, val query: String?, val title: String) {
    fun encode(): String = listOf(type.name, feedUrl, query.orEmpty(), title).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }

    companion object {
        fun decodeAll(s: String): List<SourceKey> = s.lines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 4) return@mapNotNull null
            val type = enumOrNull<NewsSourceType>(p[0]) ?: return@mapNotNull null
            SourceKey(type, p[1], p[2].ifBlank { null }, p[3])
        }
    }
}

/** Notizia aperta (storico), con le sue fonti per i filtri di categoria. */
data class HistoryArticle(val item: NewsItem, val openedAt: Long, val sources: List<SourceKey>)

class NewsRepository(
    private val dao: NewsDao,
    private val client: FeedClient = FeedClient(),
    private val store: DataStore<Preferences>? = null,
) {

    val sources: Flow<List<NewsSource>> = dao.observeSources().map { list -> list.map { it.toModel() } }.flowOn(Dispatchers.Default)

    private val hiddenKey = stringSetPreferencesKey("news_hidden_sites")

    /** Siti da cui l'utente non vuole notizie (nome della testata o della pagina). */
    val hiddenSites: Flow<Set<String>> =
        store?.data?.map { it[hiddenKey] ?: emptySet() } ?: flowOf(emptySet())

    suspend fun setHiddenSites(sites: Set<String>) {
        store?.edit { it[hiddenKey] = sites }
    }

    // ---------------- Parole da nascondere ([NewsMute]) ----------------

    private val mutedKey = stringSetPreferencesKey("news_muted_words")

    /** Parole da nascondere scelte dall'utente, in ordine alfabetico. */
    val mutedWords: Flow<List<String>> =
        store?.data?.map { p -> p[mutedKey].orEmpty().sortedBy { it.lowercase() } } ?: flowOf(emptyList())

    suspend fun mutedWordsNow(): Set<String> = store?.data?.first()?.get(mutedKey).orEmpty()

    /**
     * Una cosa alla volta tra «cambia le parole e ricalcola» e «salva le notizie nuove con le parole di adesso»:
     * altrimenti un aggiornamento partito con le parole vecchie poteva salvare dopo il ricalcolo e lasciare una notizia
     * nascosta (o visibile) per sbaglio.
     */
    private val muteLock = Mutex()

    /** Aggiunge una parola (pulita; niente se c'è già, anche scritta diversa: «gta6» e «GTA 6»). */
    suspend fun addMutedWord(word: String) {
        val w = NewsMute.clean(word) ?: return
        editMutedWords { words ->
            if (words.size >= NewsMute.MAX_WORDS || words.any { NewsMute.same(it, w) }) words else words + w
        }
    }

    suspend fun removeMutedWord(word: String) = editMutedWords { it - word }

    /** Sostituisce l'elenco (ripristino del backup). */
    suspend fun setMutedWords(words: Collection<String>) = editMutedWords {
        words.mapNotNull(NewsMute::clean).distinctBy { NewsMute.tokens(it) }.take(NewsMute.MAX_WORDS).toSet()
    }

    private suspend fun editMutedWords(change: (Set<String>) -> Set<String>) {
        val s = store ?: return
        muteLock.withLock {
            var now = emptySet<String>()
            s.edit { p ->
                now = change(p[mutedKey].orEmpty())
                p[mutedKey] = now
            }
            applyMuted(now)
        }
    }

    /**
     * Ricalcola su tutte le notizie salvate quali contengono le parole: togliendo una parola le sue notizie tornano.
     * Si cambiano solo le righe che cambiano, a pezzi (al massimo 999 valori per richiesta fino ad Android 11).
     */
    private suspend fun applyMuted(words: Set<String>) {
        val matcher = NewsMute.Matcher(words)
        val rows = dao.muteRows()
        // Fino a 1000 notizie con il loro testo: fuori dal thread principale (si parte da un tocco su «Aggiungi»).
        val (mute, unmute) = withContext(Dispatchers.Default) {
            rows.partition { r -> matcher.matches(r.title + " " + r.summary) }
                .let { (yes, no) -> yes.filter { !it.muted }.map { it.id } to no.filter { it.muted }.map { it.id } }
        }
        mute.chunked(500).forEach { dao.setMuted(it, true) }
        unmute.chunked(500).forEach { dao.setMuted(it, false) }
    }

    private val knownKey = stringSetPreferencesKey("news_known_sites")

    /**
     * Siti da cui sono arrivate notizie negli ultimi [KNOWN_DAYS] giorni, anche se ora non hanno articoli (letti e
     * cancellati): restano nella lista dei siti, così non sembra che non arrivino più. Salvati come "nome|giorno".
     */
    val knownSites: Flow<Map<String, Long>> = store?.data?.map { p -> decodeKnown(p[knownKey]) } ?: flowOf(emptyMap())

    private fun decodeKnown(saved: Set<String>?): Map<String, Long> = saved.orEmpty().mapNotNull { s ->
        val i = s.lastIndexOf('|')
        if (i <= 0) null else s.substring(0, i) to (s.substring(i + 1).toLongOrNull() ?: 0L)
    }.toMap()

    /** Segna come visti oggi i siti di [names]; dimentica quelli non visti da [KNOWN_DAYS] giorni (tranne gli spenti). */
    suspend fun rememberSites(names: Set<String>, today: Long = LocalDate.now().toEpochDay()) {
        val s = store ?: return
        s.edit { p ->
            val hidden = p[hiddenKey].orEmpty()
            val map = decodeKnown(p[knownKey]).toMutableMap()
            val before = map.toMap()
            names.filter { it.isNotBlank() }.forEach { map[it] = today }
            map.entries.removeAll { (name, day) -> today - day > KNOWN_DAYS && name !in hidden }
            if (map != before) p[knownKey] = map.entries.take(500).map { (n, d) -> "$n|$d" }.toSet()
        }
    }

    /** Tutti gli articoli salvati (fino a 1000), anche dei siti nascosti: servono per l'elenco dei siti. */
    val raw: Flow<List<NewsItem>> = combine(dao.observeSources(), dao.observeRecent(1000)) { srcs, items ->
        val byId = srcs.associateBy { it.id }
        items.mapNotNull { e ->
            val s = byId[e.sourceId] ?: return@mapNotNull null
            NewsItem(
                id = e.id,
                source = s.title,
                isTopic = s.type == NewsSourceType.TOPIC.name,
                title = e.title,
                link = e.link,
                publisher = e.publisher,
                published = Instant.ofEpochMilli(e.publishedAt),
                isNew = !e.read,
                sourceId = s.id,
                imageUrl = e.imageUrl,
                muted = e.muted,
            )
        }
    }.flowOn(Dispatchers.Default)

    // ---------------- Immagini di anteprima ----------------

    private val imageSearches = Semaphore(3)
    private val searchingImages = Collections.synchronizedSet(mutableSetOf<Long>())

    /**
     * Per le notizie arrivate senza immagine nel feed: la si cerca nella pagina dell'articolo (og:image), una volta
     * sola e solo quando la notizia si vede. I link di Google News non portano all'articolo: niente anteprima.
     * Se la pagina non si raggiunge (niente rete, errore) non si salva nulla e si riprova la prossima volta che la
     * notizia si vede: prima l'errore diventava «nessuna immagine» per sempre (revisione del 17/11/2026).
     */
    suspend fun ensureImage(item: NewsItem) {
        if (item.id == 0L || item.imageUrl != null || !searchingImages.add(item.id)) return
        try {
            val found = if (item.link.contains("news.google.com") || !item.link.startsWith("http")) {
                ""
            } else {
                val result = imageSearches.withPermit { runCatching { ArticleImages.find(item.link) } }
                // Riga uscita dallo schermo: l'annullamento non è un «non trovata».
                currentCoroutineContext().ensureActive()
                if (result.isFailure) return
                result.getOrNull().orEmpty()
            }
            dao.setImage(item.id, found.take(2000))
        } finally {
            searchingImages.remove(item.id)
        }
    }

    /**
     * Articoli da mostrare: prima i nuovi, poi per data, senza i siti nascosti, senza quelli con le parole da
     * nascondere e senza doppioni (lo stesso articolo arrivato da più fonti, es. dal sito seguito e da una ricerca di
     * Google News, si mostra una volta sola). Da qui passano scheda Notizie, 'Oggi', numero delle nuove e widget.
     */
    val all: Flow<List<NewsItem>> = combine(raw, hiddenSites) { list, hidden ->
        // Prima i doppioni, poi le parole: una notizia è nascosta se lo è una delle sue copie.
        NewsText.withoutDuplicates(if (hidden.isEmpty()) list else list.filterNot { it.site in hidden }).filterNot { it.muted }
    }.flowOn(Dispatchers.Default)

    /**
     * Tutte le notizie (con i doppioni e i siti spenti, come [raw]) tranne quelle nascoste dalle parole, anche nelle
     * loro copie: per la ricerca generale.
     */
    suspend fun rawWithoutMuted(): List<NewsItem> = withContext(Dispatchers.Default) {
        val list = raw.first()
        val muted = list.filter { it.muted }.mapTo(HashSet()) { NewsText.duplicateKey(it) }
        if (muted.isEmpty()) list else list.filterNot { NewsText.duplicateKey(it) in muted }
    }

    /** Quante notizie nascondono adesso le parole (i doppioni contano una volta). */
    val mutedCount: Flow<Int> = raw.map { list -> NewsText.withoutDuplicates(list).count { it.muted } }
        .flowOn(Dispatchers.Default)

    /** I più recenti per 'Oggi' (l'elenco completo è nella scheda Notizie). */
    val items: Flow<List<NewsItem>> = all.map { it.take(60) }

    /** Aggiunge una pagina: trova il feed partendo dall'indirizzo e scarica subito gli articoli. Se la segue già, non fa nulla. */
    suspend fun addPage(input: String): NewsSource {
        val (feedUrl, parsed) = client.discover(input)
        dao.sources().firstOrNull { SiteCatalog.feedKey(it.feedUrl) == SiteCatalog.feedKey(feedUrl) }?.let { return it.toModel() }
        val title = parsed.title?.ifBlank { null } ?: URI(feedUrl).host.removePrefix("www.")
        val id = dao.insertSource(NewsSourceEntity(type = NewsSourceType.PAGE.name, title = title, feedUrl = feedUrl, lastFetchedAt = System.currentTimeMillis()))
        store(id, parsed.items, firstTime = true)
        return NewsSource(id, NewsSourceType.PAGE, title, null)
    }

    /** Segue un sito consigliato: il feed è già noto, non serve cercarlo. Se lo segue già, non fa nulla. */
    suspend fun addSuggested(site: SuggestedSite): NewsSource {
        dao.sources().firstOrNull { SiteCatalog.feedKey(it.feedUrl) == SiteCatalog.feedKey(site.feedUrl) }?.let { return it.toModel() }
        val parsed = FeedParser.parse(client.get(site.feedUrl))
        val id = dao.insertSource(NewsSourceEntity(type = NewsSourceType.PAGE.name, title = site.name, feedUrl = site.feedUrl, lastFetchedAt = System.currentTimeMillis()))
        store(id, parsed.items, firstTime = true)
        return NewsSource(id, NewsSourceType.PAGE, site.name, null, feedUrl = site.feedUrl)
    }

    /**
     * Segue un argomento (ricerca su Google News nella lingua del telefono): [title] è il nome mostrato ("RPG"),
     * [query] cosa si cerca ("videogiochi RPG").
     */
    suspend fun addTopic(query: String, title: String = query): NewsSource {
        val q = query.trim()
        val name = title.trim().ifBlank { q }
        dao.sources().firstOrNull { it.type == NewsSourceType.TOPIC.name && it.query?.trim().equals(q, ignoreCase = true) }
            ?.let { return it.toModel() }
        val url = FeedClient.googleNewsUrl(q)
        val parsed = FeedParser.parse(client.get(url))
        val id = dao.insertSource(NewsSourceEntity(type = NewsSourceType.TOPIC.name, title = name, feedUrl = url, query = q, lastFetchedAt = System.currentTimeMillis()))
        store(id, parsed.items, firstTime = true)
        return NewsSource(id, NewsSourceType.TOPIC, name, q)
    }

    suspend fun removeSource(id: Long) {
        dao.deleteItemsOf(id)
        dao.deleteSource(id)
    }

    /** Aggiorna tutte le fonti in parallelo. Restituisce quante non hanno risposto. */
    suspend fun refreshAll(): Int = coroutineScope {
        val results = dao.sources().map { s ->
            async {
                runCatching {
                    val parsed = FeedParser.parse(client.get(s.feedUrl))
                    // «Prima volta» solo se la fonte non è mai stata scaricata: una fonte lenta svuotata dalla pulizia
                    // non lo è (prima lo diventava e le sue notizie vecchie ritornavano nuove).
                    store(s.id, parsed.items, firstTime = s.lastFetchedAt == null && dao.countItems(s.id) == 0)
                    dao.updateSource(s.copy(lastFetchedAt = System.currentTimeMillis(), lastError = null))
                }.onFailure {
                    dao.updateSource(s.copy(lastError = it.message ?: it.javaClass.simpleName))
                }.isSuccess
            }
        }.awaitAll()
        // Prima della pulizia: i siti degli articoli presenti restano ricordati anche quando i loro articoli spariscono.
        runLogged("Siti delle notizie non ricordati") { rememberSites(raw.first().map { it.site }.toSet()) }
        // Pulizia: articoli già letti (o ignorati) di più di 7 giorni fa.
        dao.pruneRead(readKeptSince(Instant.now()))
        results.count { !it }
    }

    companion object {
        const val FIRST_TIME_NEW = 5
        /** Giorni per cui si tengono le notizie lette o ignorate: le più vecchie la pulizia le cancella. */
        private const val KEEP_READ_DAYS = 7L

        /** Data di pubblicazione sotto cui la pulizia cancella le notizie lette o ignorate. */
        fun readKeptSince(now: Instant): Long = now.minus(KEEP_READ_DAYS, ChronoUnit.DAYS).toEpochMilli()

        /**
         * Notizie del feed da salvare. Dopo il primo scaricamento non si prendono quelle più vecchie della pulizia:
         * se non sono già nel database è perché la pulizia le ha cancellate da lette, ignorate o salvate, e
         * reinserite tornavano «NUOVE» (revisione del 17/11/2026). Restano scoperte le notizie senza data, con data non
         * leggibile o nel futuro: prendono l'ora dello scaricamento.
         */
        fun toStore(entities: List<NewsItemEntity>, firstTime: Boolean, now: Instant): List<NewsItemEntity> {
            if (firstTime) return entities
            val since = readKeptSince(now)
            return entities.filter { it.publishedAt >= since }
        }

        /** Le notizie si riscaricano da sole (avvio, ritorno nell'app) solo se l'ultimo scaricamento è più vecchio. */
        private const val REFRESH_AFTER_MS = 30 * 60_000L

        /**
         * Vero se l'ultimo scaricamento ([last], null = mai) è più vecchio di 30 minuti, o «nel futuro» perché
         * l'orologio è tornato indietro. Prima ogni avvio dell'app riscaricava tutto (revisione del 17/11/2026).
         */
        fun needsRefresh(last: Long?, now: Long): Boolean = last == null || last > now || now - last > REFRESH_AFTER_MS

        /** Un sito senza notizie da più di 60 giorni sparisce dalla lista (se non è spento). */
        const val KNOWN_DAYS = 60L
    }

    // ---------------- Salvati per dopo (anche senza internet) ----------------

    private val savedJson = Json { ignoreUnknownKeys = true }

    /** Articoli salvati, dal più recente: non si cancellano mai da soli. [hasText] = il testo è già sul telefono. */
    val saved: Flow<List<SavedArticle>> = dao.observeSaved().map { list ->
        list.map { e ->
            SavedArticle(e.toItem(), e.savedAt, hasText = e.content.isNotEmpty(), sources = SourceKey.decodeAll(e.sources))
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Salva l'articolo; il testo si salva subito se c'è già ([article], quello che si sta leggendo), altrimenti si
     * prova a scaricarlo (non sempre riesce: i link di Google News si aprono solo nella pagina).
     */
    suspend fun saveForLater(item: NewsItem, article: ReaderArticle?) {
        dao.putSaved(
            SavedArticleEntity(
                link = item.link, title = item.title, source = item.source, publisher = item.publisher,
                publishedAt = item.published.toEpochMilli(),
                content = article?.let { a -> savedJson.encodeToString(ReaderArticle.serializer(), a) }.orEmpty(),
                sources = sourceKeysOf(item),
            ),
        )
        if (article == null && !item.link.contains("news.google.com")) {
            runCatching { ArticleReader.read(item.link) }.getOrNull()?.takeIf { it.readable }?.let { a ->
                dao.setSavedContent(item.link, savedJson.encodeToString(ReaderArticle.serializer(), a))
            }
        }
    }

    suspend fun unsave(link: String) = dao.deleteSaved(link)

    // ---------------- Storico delle notizie aperte ----------------

    /** Notizie aperte, dalla più recente. "Segna come lette" non le aggiunge. */
    val history: Flow<List<HistoryArticle>> = dao.observeHistory().map { list ->
        list.map { e ->
            HistoryArticle(storedItem(e.source, e.title, e.link, e.publisher, e.publishedAt), e.openedAt, SourceKey.decodeAll(e.sources))
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Ricorda che l'articolo è stato aperto (riaprirlo lo riporta in cima). Le fonti si prendono dall'articolo;
     * se non si trovano (es. aperto dai salvati) restano quelle già ricordate.
     */
    suspend fun rememberOpened(item: NewsItem, at: Long = System.currentTimeMillis()) {
        val sources = sourceKeysOf(item).ifEmpty { dao.savedOne(item.link)?.sources.orEmpty() }
        dao.putHistory(
            NewsHistoryEntity(
                link = item.link, title = item.title, source = item.source, publisher = item.publisher,
                publishedAt = item.published.toEpochMilli(), openedAt = at, sources = sources,
            ),
        )
    }

    /**
     * Fonti dell'articolo (codificate, una per riga). Se non si trovano (es. aperto dallo storico o dai salvati)
     * restano quelle già ricordate nello storico.
     */
    private suspend fun sourceKeysOf(item: NewsItem): String {
        val ids = (listOf(item.sourceId) + item.alsoIn).toSet()
        val keys = dao.sources().filter { it.id in ids }.map { s -> SourceKey(sourceType(s.type), s.feedUrl, s.query, s.title).encode() }
        return keys.joinToString("\n").ifEmpty { dao.historyOne(item.link)?.sources.orEmpty() }
    }

    suspend fun clearHistory() = dao.clearHistory()

    /**
     * Notizia dal suo link, per riaprirla dal lettore nella tendina (giro 14, test 8.6): ogni notizia aperta entra
     * nello storico; se lo storico è stato svuotato intanto, dai salvati. Null se non c'è più.
     */
    suspend fun openedArticle(link: String): NewsItem? =
        dao.historyOne(link)?.let { storedItem(it.source, it.title, it.link, it.publisher, it.publishedAt) }
            ?: dao.savedOne(link)?.toItem()

    /** Testo salvato di un articolo (null se non salvato o senza testo). */
    suspend fun savedText(link: String): ReaderArticle? = dao.savedOne(link)?.content?.takeIf { it.isNotEmpty() }?.let {
        runCatching { savedJson.decodeFromString(ReaderArticle.serializer(), it) }.getOrNull()
    }

    private fun SavedArticleEntity.toItem() = storedItem(source, title, link, publisher, publishedAt)

    /** Notizia salvata o dello storico: non è più tra quelle scaricate, quindi senza id né fonte. */
    private fun storedItem(source: String, title: String, link: String, publisher: String?, publishedAt: Long) = NewsItem(
        id = 0, source = source, isTopic = false, title = title, link = link, publisher = publisher,
        published = Instant.ofEpochMilli(publishedAt), isNew = false,
    )

    /** Nuove notizie (esclusi i siti nascosti): per il widget e il riepilogo del mattino. */
    suspend fun unreadCount(): Int = all.first().count { it.isNew }
    val unreadCountFlow: Flow<Int> = all.map { list -> list.count { it.isNew } }

    /** Segna letto l'articolo e i suoi doppioni nascosti (altrimenti ricomparirebbero come nuovi). */
    suspend fun markRead(id: Long) = markRead(listOf(id))

    suspend fun markRead(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val wanted = ids.toSet()
        val dupes = all.first().filter { it.id in wanted }.flatMap { it.sameAs }
        // A pezzi: fino ad Android 11 una richiesta accetta al massimo 999 valori («segna tutte come lette» con
        // 1000 notizie nuove chiudeva l'app).
        (wanted + dupes).chunked(500).forEach { dao.markReadIds(it) }
    }

    /**
     * Notizia ignorata con una passata: sparisce dagli elenchi insieme ai suoi doppioni (altrimenti al suo posto
     * comparirebbe la copia di un'altra fonte). Restituisce gli id toccati, per «Annulla» ([unhide]).
     */
    suspend fun hide(item: NewsItem): List<Long> {
        val ids = (listOf(item.id) + item.sameAs).filter { it != 0L }
        if (ids.isNotEmpty()) dao.setHidden(ids, true)
        return ids
    }

    suspend fun unhide(ids: List<Long>) { if (ids.isNotEmpty()) dao.setHidden(ids, false) }

    suspend fun hasSources(): Boolean = dao.sources().isNotEmpty()

    /** Ora dell'ultimo scaricamento riuscito di una fonte qualsiasi (anche in background); null = mai. */
    suspend fun lastFetchedAt(): Long? = dao.sources().mapNotNull { it.lastFetchedAt }.maxOrNull()
    suspend fun markAllRead() = dao.markAllRead()

    /**
     * Salva gli articoli nuovi (quelli già visti vengono ignorati).
     * La prima volta che si segue una fonte, consideriamo "nuovi" solo i 5 articoli più recenti,
     * così la sezione non si riempie di decine di articoli (alcune testate ne pubblicano 100 al giorno).
     */
    private suspend fun store(sourceId: Long, items: List<FeedItem>, firstTime: Boolean) = muteLock.withLock {
        val now = Instant.now()
        // Le parole da nascondere si controllano all'arrivo; cambiandole si ricalcola tutto (applyMuted).
        val matcher = NewsMute.Matcher(mutedWordsNow())
        val entities = withContext(Dispatchers.Default) {
            items.take(50).map { f ->
                val title = NewsText.titleWithoutPublisher(f.title, f.publisher)
                // Google News mette nel testo solo il titolo e la testata (o i titoli di altri giornali): una parola
                // come «post» avrebbe nascosto tutto «Il Post». Per loro basta il titolo.
                val text = if (f.link.contains("news.google.com")) "" else f.text
                NewsItemEntity(
                    sourceId = sourceId,
                    guid = f.guid.take(500),
                    title = title,
                    link = f.link,
                    publisher = f.publisher,
                    publishedAt = (f.published ?: now).coerceAtMost(now).toEpochMilli(),
                    imageUrl = f.image?.take(2000),
                    summary = text,
                    muted = matcher.matches("$title $text"),
                )
            }
        }
        dao.insertItems(toStore(entities, firstTime, now))
        if (firstTime) dao.keepOnlyLatestNew(sourceId, FIRST_TIME_NEW)
    }
}

/** L'immagine che un articolo dichiara per le anteprime (og:image / twitter:image), dalla prima parte della pagina. */
object ArticleImages {
    private val META = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val KEY = Regex("""(?:property|name)\s*=\s*["'](og:image(?::secure_url|:url)?|twitter:image(?::src)?)["']""", RegexOption.IGNORE_CASE)
    private val CONTENT = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    /** Dall'HTML: la prima immagine di anteprima dichiarata, in indirizzo completo. */
    fun fromHtml(html: String, base: String): String? = META.findAll(html).mapNotNull { m ->
        val tag = m.value
        if (!KEY.containsMatchIn(tag)) return@mapNotNull null
        CONTENT.find(tag)?.groupValues?.get(1)?.replace("&amp;", "&")
    }.firstNotNullOfOrNull { FeedParser.absoluteImage(it, base) }

    /**
     * Scarica solo l'inizio della pagina (le meta stanno nell'intestazione): al massimo 128 KB.
     * Errore se la pagina non risponde.
     */
    suspend fun find(url: String): String? = httpGet(
        url,
        readTimeout = 8_000,
        connectTimeout = 6_000,
        headers = mapOf("User-Agent" to FeedClient.USER_AGENT, "Accept" to "text/html"),
    ) { conn ->
        val head = conn.inputStream.use { input ->
            // Fine dell'intestazione: le meta sono già arrivate.
            input.readUtf8(limit = 128 * 1024, bufferSize = 8 * 1024) { out -> out.toString(Charsets.UTF_8.name()).contains("</head>", ignoreCase = true) }
        }
        fromHtml(head, conn.url.toString())
    }
}

object NewsText {
    private val MARKS = Regex("\\p{M}+")
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

    /** Google News scrive "Titolo - Testata": la testata la mostriamo a parte. */
    fun titleWithoutPublisher(title: String, publisher: String?): String {
        if (publisher.isNullOrBlank()) return title
        val suffix = " - $publisher"
        return if (title.endsWith(suffix)) title.removeSuffix(suffix).trim() else title
    }

    /** Chiave per riconoscere lo stesso articolo da fonti diverse: il titolo senza maiuscole, accenti e punteggiatura. */
    fun duplicateKey(n: NewsItem): String {
        val t = Normalizer.normalize(n.title.lowercase(), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .replace(SEPARATORS, " ")
            .trim()
        // Titoli molto corti ("Recensione", "Le notizie del giorno") non bastano: devono venire anche dallo stesso sito.
        return if (t.length < 25) t + "|" + n.site.lowercase() else t
    }

    /**
     * Toglie i doppioni mantenendo l'ordine. Del gruppo resta, se c'è, l'articolo preso dal sito (il lettore interno
     * funziona meglio che con i link di Google News); è "nuovo" solo se nessuna copia è già stata letta.
     */
    fun withoutDuplicates(list: List<NewsItem>): List<NewsItem> {
        if (list.size < 2) return list
        val groups = LinkedHashMap<String, MutableList<NewsItem>>()
        list.forEach { n -> groups.getOrPut(duplicateKey(n)) { mutableListOf() }.add(n) }
        if (groups.size == list.size) return list
        return groups.values.map { g ->
            if (g.size == 1) g[0]
            else {
                val keep = g.firstOrNull { !it.isTopic } ?: g[0]
                val others = g.filter { it !== keep }
                keep.copy(
                    isNew = g.all { it.isNew },
                    alsoIn = others.map { it.sourceId }.distinct().filter { it != keep.sourceId },
                    sameAs = others.map { it.id },
                    // Nascosta dalle parole se lo è una copia qualsiasi: la parola può stare solo nel testo del sito,
                    // non nella copia di Google News, che altrimenti restava visibile.
                    muted = g.any { it.muted },
                    // Se l'immagine ce l'ha solo un doppione, la si prende da lì.
                    imageUrl = keep.imageUrl?.takeIf { it.isNotEmpty() }
                        ?: others.firstNotNullOfOrNull { it.imageUrl?.takeIf { u -> u.isNotEmpty() } } ?: keep.imageUrl,
                )
            }
        }
    }
}

/** Tipo salvato di una fonte ("PAGE" o "TOPIC"); se non si riconosce, una pagina. */
private fun sourceType(name: String) = enumOrNull<NewsSourceType>(name) ?: NewsSourceType.PAGE

private fun NewsSourceEntity.toModel() = NewsSource(
    id = id,
    type = sourceType(type),
    title = title,
    query = query,
    lastError = lastError,
    feedUrl = feedUrl,
)
