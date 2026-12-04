package it.daybriefing.app.data.news

import java.util.Locale

/** Un argomento da seguire: come si chiama e cosa si cerca su Google News. */
data class Topic(val title: String, val query: String) {
    /** Forma compatta per salvarlo nello stato della schermata. */
    fun encode() = "$title\u001F$query"

    companion object {
        fun decode(s: String) = s.split('\u001F').let { p -> Topic(p[0], p.getOrElse(1) { p[0] }) }
    }
}

/** Un genere con i suoi sottogeneri (es. Videogiochi → RPG, MMO, Couch co-op...). */
data class TopicCategory(val topic: Topic, val subtopics: List<Topic>)

/**
 * Catalogo degli argomenti proposti nella prima configurazione e quando si segue un topic.
 * Ogni voce: "etichetta italiana|etichetta inglese|ricerca italiana|ricerca inglese" (le ricerche, se mancano,
 * sono uguali all'etichetta). Le ricerche aggiungono il contesto quando l'etichetta da sola è ambigua
 * ("Single player" → "videogiochi single player").
 */
object TopicCatalog {

    private val raw: List<Pair<String, List<String>>> = listOf(
        "Videogiochi|Video games" to listOf(
            "RPG|RPG|videogiochi RPG|RPG video games",
            "MMO|MMO|videogiochi MMO|MMO games",
            "Single player|Single player|videogiochi single player|single player games",
            "Multiplayer|Multiplayer|videogiochi multiplayer|multiplayer games",
            "Couch co-op|Couch co-op|videogiochi cooperativa locale|couch co-op games",
            "Indie|Indie|videogiochi indie|indie games",
            "Strategia|Strategy|videogiochi strategia|strategy games",
            "Sparatutto|Shooters|videogiochi sparatutto|shooter games",
            "Esports|Esports",
            "Nintendo|Nintendo",
            "PlayStation|PlayStation",
            "Xbox|Xbox",
            "PC gaming|PC gaming",
            "Retrogaming|Retro gaming",
            "Giochi per smartphone|Mobile games|giochi per smartphone|mobile games",
            "Avventura|Adventure|videogiochi avventura|adventure games",
            "Open world|Open world|videogiochi open world|open world games",
            "Picchiaduro|Fighting games|videogiochi picchiaduro|fighting games",
            "Horror|Horror|videogiochi horror|horror games",
            "Giochi di guida|Racing games|videogiochi di guida|racing games",
            "Simulazione|Simulation|videogiochi simulazione|simulation games",
            "Soulslike|Soulslike|videogiochi soulslike|soulslike games",
            "Battle royale|Battle royale|videogiochi battle royale|battle royale games",
            "Realtà virtuale|Virtual reality|videogiochi realtà virtuale|VR games",
        ),
        "Tecnologia|Technology" to listOf(
            "Intelligenza artificiale|Artificial intelligence",
            "Smartphone|Smartphones",
            "Android|Android",
            "Apple|Apple",
            "Computer e hardware|Computers and hardware",
            "Sicurezza informatica|Cybersecurity",
            "Startup|Startups",
            "Gadget|Gadgets",
            "Software e app|Software and apps",
            "Linux e open source|Linux and open source",
            "Casa smart|Smart home|casa smart domotica|smart home",
            "Smartwatch e indossabili|Wearables|smartwatch|wearables",
            "Social network|Social media",
            "Robotica|Robotics",
            "TV e audio|TV and audio|televisori audio|TV audio tech",
            "Realtà aumentata e virtuale|AR and VR|realtà virtuale visori|virtual reality headsets",
        ),
        "Scienza|Science" to listOf(
            "Spazio e astronomia|Space and astronomy",
            "Fisica|Physics",
            "Biologia|Biology",
            "Medicina e ricerca|Medical research",
            "Clima e ambiente|Climate and environment",
            "Archeologia|Archaeology",
            "Animali e natura|Wildlife and nature",
            "Chimica|Chemistry",
            "Matematica|Mathematics",
            "Neuroscienze|Neuroscience",
            "Geologia e terremoti|Geology and earthquakes|terremoti vulcani geologia|earthquakes volcanoes",
            "Dinosauri e paleontologia|Dinosaurs and paleontology|dinosauri paleontologia|dinosaurs paleontology",
            "Meteorologia|Meteorology",
        ),
        "Sport|Sports" to listOf(
            "Calcio|Football",
            "Serie A|Serie A",
            "Champions League|Champions League",
            "Formula 1|Formula 1",
            "MotoGP|MotoGP",
            "Tennis|Tennis",
            "Basket|Basketball",
            "NBA|NBA",
            "Ciclismo|Cycling",
            "Pallavolo|Volleyball",
            "Rugby|Rugby",
            "Sport invernali|Winter sports",
            "Calciomercato|Transfer news|calciomercato|football transfer news",
            "Serie B|Serie B|Serie B calcio|Serie B football",
            "Premier League|Premier League",
            "Nazionale italiana|Italy national team|Nazionale italiana calcio|Italy national football team",
            "Atletica|Athletics|atletica leggera|athletics",
            "Nuoto|Swimming",
            "Football americano|American football|NFL football americano|NFL",
            "Boxe e MMA|Boxing and MMA|boxe MMA|boxing MMA",
            "Golf|Golf",
            "Padel|Padel",
            "Vela|Sailing|vela regate|sailing",
            "Olimpiadi|Olympics",
        ),
        "Economia e finanza|Business and finance" to listOf(
            "Borsa e mercati|Stock markets",
            "Criptovalute|Cryptocurrencies",
            "Lavoro|Jobs",
            "Tasse e fisco|Taxes",
            "Casa e mutui|Housing and mortgages",
            "Risparmio|Personal finance",
            "Aziende|Companies",
            "Energia e bollette|Energy bills|bollette luce gas|energy bills",
            "Pensioni|Pensions",
            "Bonus e agevolazioni|Benefits and incentives|bonus agevolazioni|government benefits",
            "Commercio e consumi|Retail and consumers|consumi commercio|retail consumers",
        ),
        "Cinema e TV|Movies and TV" to listOf(
            "Film in uscita|New movies",
            "Serie TV|TV series",
            "Anime|Anime",
            "Netflix|Netflix",
            "Marvel e supereroi|Marvel and superheroes",
            "Documentari|Documentaries",
            "Animazione|Animation",
            "Disney+|Disney+|Disney+ novità|Disney+ new releases",
            "Prime Video|Prime Video|Prime Video novità|Prime Video new releases",
            "Horror|Horror|film horror|horror movies",
            "Fantascienza|Science fiction|film fantascienza|sci-fi movies",
            "Oscar e festival|Awards and festivals|Oscar festival del cinema|film awards festivals",
            "Star Wars|Star Wars",
        ),
        "Musica|Music" to listOf(
            "Pop|Pop|musica pop|pop music",
            "Rock|Rock|musica rock|rock music",
            "Rap e hip hop|Rap and hip hop",
            "Elettronica|Electronic|musica elettronica|electronic music",
            "Musica classica|Classical music",
            "Jazz|Jazz",
            "Concerti e tour|Concerts and tours",
            "Musica italiana|Italian music",
            "Metal|Metal|musica metal|metal music",
            "Indie e alternative|Indie and alternative|musica indie|indie music",
            "Festival di Sanremo|Sanremo festival",
            "K-pop|K-pop",
        ),
        "Libri e fumetti|Books and comics" to listOf(
            "Romanzi|Novels",
            "Gialli e thriller|Crime and thrillers|libri gialli thriller|crime thriller books",
            "Fantasy e fantascienza|Fantasy and sci-fi|libri fantasy fantascienza|fantasy sci-fi books",
            "Fumetti|Comics",
            "Manga|Manga",
            "Saggistica|Non-fiction|libri saggistica|non-fiction books",
            "Libri per ragazzi|Young adult books|libri per ragazzi|young adult books",
            "Premi letterari|Literary prizes",
            "Romance|Romance|libri romance|romance books",
            "Poesia|Poetry",
        ),
        "Salute e benessere|Health and wellness" to listOf(
            "Alimentazione|Nutrition",
            "Fitness|Fitness",
            "Corsa|Running",
            "Yoga|Yoga",
            "Salute mentale|Mental health",
            "Sonno|Sleep|qualità del sonno|sleep health",
            "Prevenzione|Prevention|prevenzione salute|preventive health",
            "Meditazione e mindfulness|Meditation and mindfulness",
            "Diete|Diets",
            "Allergie|Allergies",
            "Gravidanza|Pregnancy",
        ),
        "Cucina|Food" to listOf(
            "Ricette|Recipes",
            "Cucina vegetariana|Vegetarian cooking",
            "Vino|Wine",
            "Ristoranti|Restaurants",
            "Dolci|Desserts|ricette dolci|dessert recipes",
            "Cucina vegana|Vegan cooking",
            "Pizza|Pizza",
            "Birra|Beer|birra artigianale|craft beer",
            "Caffè|Coffee",
            "Cucina regionale italiana|Italian regional cuisine",
            "Street food|Street food",
            "Chef e programmi TV|Chefs and cooking shows|chef programmi cucina|chefs cooking shows",
        ),
        "Viaggi|Travel" to listOf(
            "Offerte voli|Flight deals",
            "Viaggi in Italia|Travel in Italy",
            "Europa|Europe|viaggi Europa|Europe travel",
            "Montagna|Mountains|viaggi montagna|mountain travel",
            "Mare|Beaches|vacanze mare|beach holidays",
            "Treni|Trains|treni viaggi|train travel",
            "Città d'arte|Art cities|città d'arte|city breaks",
            "Crociere|Cruises",
            "Campeggio e van life|Camping and van life|campeggio van life|camping van life",
            "Viaggi low cost|Budget travel|viaggi low cost|budget travel",
            "Asia|Asia|viaggi Asia|Asia travel",
            "America|Americas|viaggi America|Americas travel",
        ),
        "Motori|Cars and motors" to listOf(
            "Auto elettriche|Electric cars",
            "Auto|Cars|auto novità|new cars",
            "Moto|Motorcycles",
            "Prove su strada|Road tests|prova su strada auto|car review",
            "Auto ibride|Hybrid cars",
            "Auto d'epoca|Classic cars",
            "Camper|Campervans|camper|campervans",
            "Bici e e-bike|Bikes and e-bikes|bici e-bike|e-bikes",
            "SUV|SUVs|SUV novità|new SUVs",
            "Rally|Rally",
            "Codice della strada|Traffic laws|codice della strada|traffic laws",
        ),
        "Attualità|News and politics" to listOf(
            "Politica italiana|Italian politics",
            "Esteri|World news",
            "Unione Europea|European Union",
            "Cronaca|Local news|cronaca|local news",
            "Diritti e società|Society|società diritti|society",
            "Giustizia|Justice|giustizia tribunali|courts justice",
            "Scuola e università|Education|scuola università|education",
            "Immigrazione|Immigration",
            "Lavoro e sindacati|Labour and unions|sindacati lavoratori|labour unions",
        ),
        "Notizie dalla tua regione|Italian regions" to listOf(
            "Abruzzo|Abruzzo", "Basilicata|Basilicata", "Calabria|Calabria", "Campania|Campania",
            "Emilia-Romagna|Emilia-Romagna", "Friuli-Venezia Giulia|Friuli-Venezia Giulia", "Lazio|Lazio",
            "Liguria|Liguria", "Lombardia|Lombardy", "Marche|Marche", "Molise|Molise", "Piemonte|Piedmont",
            "Puglia|Apulia", "Sardegna|Sardinia", "Sicilia|Sicily", "Toscana|Tuscany",
            "Trentino-Alto Adige|Trentino-South Tyrol", "Umbria|Umbria", "Valle d'Aosta|Aosta Valley", "Veneto|Veneto",
        ),
        "Arte e cultura|Art and culture" to listOf(
            "Mostre e musei|Exhibitions and museums",
            "Teatro|Theatre",
            "Fotografia|Photography",
            "Architettura|Architecture",
            "Design|Design",
            "Storia|History|storia scoperte|history",
            "Filosofia|Philosophy",
            "Opera e danza|Opera and dance",
        ),
        "Moda e bellezza|Fashion and beauty" to listOf(
            "Moda|Fashion",
            "Bellezza e make-up|Beauty and make-up",
            "Moda uomo|Menswear",
            "Sfilate|Fashion shows|sfilate moda|fashion week",
            "Sneakers|Sneakers",
            "Orologi|Watches",
            "Gioielli|Jewellery",
        ),
        "Spettacolo e gossip|Celebrities and gossip" to listOf(
            "Gossip|Gossip",
            "Programmi TV|TV shows|programmi TV|TV shows",
            "Reality show|Reality TV",
            "Famiglie reali|Royal family|famiglie reali|royal family",
            "Celebrità di Hollywood|Hollywood celebrities",
        ),
        "Giochi e hobby|Games and hobbies" to listOf(
            "Giochi da tavolo|Board games",
            "Giochi di ruolo|Tabletop RPGs|giochi di ruolo Dungeons & Dragons|Dungeons & Dragons",
            "Carte collezionabili|Trading card games|carte collezionabili|trading card games",
            "Scacchi|Chess",
            "LEGO|LEGO",
            "Modellismo|Scale models|modellismo|scale modeling",
            "Enigmistica e puzzle|Puzzles|enigmistica puzzle|puzzles",
        ),
        "Ambiente e sostenibilità|Environment and sustainability" to listOf(
            "Energie rinnovabili|Renewable energy",
            "Mobilità sostenibile|Sustainable mobility",
            "Riciclo e rifiuti|Recycling and waste|riciclo rifiuti|recycling waste",
            "Vita green|Green living|vita sostenibile|sustainable living",
            "Biodiversità|Biodiversity",
        ),
        "Casa e famiglia|Home and family" to listOf(
            "Animali domestici|Pets",
            "Giardinaggio|Gardening",
            "Fai da te|DIY",
            "Arredamento|Home decor",
            "Genitori e figli|Parenting",
            "Cani|Dogs|cani|dogs",
            "Gatti|Cats|gatti|cats",
            "Orto|Vegetable garden|orto|vegetable gardening",
            "Pulizie e organizzazione|Cleaning and organizing|pulizie casa|home cleaning",
            "Matrimoni|Weddings",
        ),
    )

    /** Etichette (nella lingua del telefono) di un genere e sottogenere indicati con il loro nome italiano. */
    fun labelsOf(genreIt: String, subIt: String?, locale: Locale = Locale.getDefault()): Pair<String, String?>? {
        val gi = raw.indexOfFirst { it.first.substringBefore('|') == genreIt }
        if (gi < 0) return null
        val si = subIt?.let { s -> raw[gi].second.indexOfFirst { it.substringBefore('|') == s } } ?: -1
        val cat = categories(locale)[gi]
        return cat.topic.title to (if (si >= 0) cat.subtopics[si].title else null)
    }

    /** Nome italiano (chiave stabile) di genere e sottogenere di un argomento del catalogo. */
    fun keyOf(t: Topic): Pair<String, String?>? {
        listOf(Locale.ITALIAN, Locale.ENGLISH).forEach { l ->
            categories(l).forEachIndexed { gi, cat ->
                val g = raw[gi].first.substringBefore('|')
                if (cat.topic == t || cat.topic.query.equals(t.query, true)) return g to null
                cat.subtopics.forEachIndexed { si, sub ->
                    if (sub == t || sub.query.equals(t.query, true)) return g to raw[gi].second[si].substringBefore('|')
                }
            }
        }
        return null
    }

    /**
     * Genere (e sottogenere) di un topic seguito, riconosciuto dalla sua ricerca in italiano o in inglese.
     * Restituisce le etichette nella lingua del telefono; null se il topic non è nel catalogo.
     */
    fun genreOf(query: String?, locale: Locale = Locale.getDefault()): Pair<String, String?>? {
        val q = query?.trim()?.lowercase() ?: return null
        val shown = categories(locale)
        listOf(Locale.ITALIAN, Locale.ENGLISH).forEach { l ->
            categories(l).forEachIndexed { gi, cat ->
                if (cat.topic.query.lowercase() == q) return shown[gi].topic.title to null
                cat.subtopics.forEachIndexed { si, sub -> if (sub.query.lowercase() == q) return shown[gi].topic.title to shown[gi].subtopics[si].title }
            }
        }
        return null
    }

    /** Il catalogo in italiano o in inglese, letto una volta sola per lingua. */
    fun categories(locale: Locale = Locale.getDefault()): List<TopicCategory> =
        if (locale.language == "it") italianCategories else englishCategories

    private val italianCategories by lazy { build(italian = true) }
    private val englishCategories by lazy { build(italian = false) }

    private fun build(italian: Boolean): List<TopicCategory> {
        fun parse(s: String): Topic {
            val p = s.split('|')
            val label = if (italian) p[0] else p.getOrElse(1) { p[0] }
            val query = if (italian) p.getOrElse(2) { label } else p.getOrElse(3) { label }
            return Topic(label, query)
        }
        return raw.map { (cat, subs) -> TopicCategory(parse(cat), subs.map(::parse)) }
    }
}
