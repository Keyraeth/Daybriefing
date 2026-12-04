package it.daybriefing.app.data.theme

import kotlinx.serialization.Serializable

/** Carattere del testo dell'app. */
enum class ThemeFont { SYSTEM, SERIF, MONO, HAND }

/**
 * Un tema dell'app: colori, forma degli angoli e carattere. Ogni tema è chiaro oppure scuro:
 * l'utente sceglie un tema chiaro e uno scuro, e l'app usa quello giusto (come il telefono o a scelta).
 * I colori sono ARGB.
 */
@Serializable
data class AppTheme(
    val id: String,
    val name: String,
    val dark: Boolean,
    /** Colore principale (pulsanti, elementi attivi). */
    val primary: Int,
    /** Colore di supporto (chip, elementi secondari). */
    val secondary: Int,
    /** Terzo colore (accenti). */
    val tertiary: Int,
    /** Sfondo delle pagine. */
    val background: Int,
    /** Colore delle schede (card). */
    val surface: Int,
    /** Colore del testo. */
    val text: Int,
    /** Raggio degli angoli delle schede (dp). */
    val corners: Int = 20,
    val font: ThemeFont = ThemeFont.SYSTEM,
)

/** Temi pronti, divisi in chiari e scuri. Sono modificabili: le modifiche si salvano sopra, con "Ripristina". */
object ThemeCatalog {
    private fun c(v: Long) = v.toInt()

    val builtIn: List<AppTheme> = listOf(
        // Chiari
        AppTheme("blue", "Blu", false, c(0xFF3557D6), c(0xFF5B6478), c(0xFF8A4FB8), c(0xFFF6F7FC), c(0xFFFFFFFF), c(0xFF1B1B1F)),
        AppTheme("purple", "Viola", false, c(0xFF7A4CC9), c(0xFF6B5E7E), c(0xFFB0306A), c(0xFFF8F5FC), c(0xFFFFFFFF), c(0xFF1D1A22)),
        AppTheme("forest", "Bosco", false, c(0xFF2E7D4F), c(0xFF5C6B5F), c(0xFF00727F), c(0xFFF4F8F4), c(0xFFFFFFFF), c(0xFF19201B)),
        AppTheme("ocean", "Oceano", false, c(0xFF00727F), c(0xFF4F6467), c(0xFF3557D6), c(0xFFF2F8F9), c(0xFFFFFFFF), c(0xFF161D1E)),
        AppTheme("sunset", "Tramonto", false, c(0xFFB4501A), c(0xFF77574A), c(0xFFB0306A), c(0xFFFCF6F2), c(0xFFFFFFFF), c(0xFF221A16)),
        AppTheme("pink", "Rosa", false, c(0xFFB0306A), c(0xFF75565F), c(0xFF7A4CC9), c(0xFFFCF4F7), c(0xFFFFFFFF), c(0xFF221A1D)),
        AppTheme("graphite", "Grafite", false, c(0xFF4A5560), c(0xFF5F6368), c(0xFF3557D6), c(0xFFF5F6F7), c(0xFFFFFFFF), c(0xFF1A1C1E), corners = 12),
        AppTheme("paper", "Carta", false, c(0xFF8A5A2B), c(0xFF6F6150), c(0xFF4E7A3A), c(0xFFF7F1E6), c(0xFFFFFBF3), c(0xFF2A2219), corners = 14, font = ThemeFont.SERIF),
        // Scuri
        AppTheme("night", "Notte", true, c(0xFFB4C4FF), c(0xFFC1C6DD), c(0xFFE1B8FF), c(0xFF111318), c(0xFF1C1F27), c(0xFFE3E2E6)),
        AppTheme("midnight", "Mezzanotte", true, c(0xFFD6BAFF), c(0xFFCDC2DB), c(0xFFFFB0CC), c(0xFF141218), c(0xFF211E28), c(0xFFE6E0E9)),
        AppTheme("forest_night", "Bosco di notte", true, c(0xFF8FD9A8), c(0xFFBCCBBE), c(0xFF7FD3DF), c(0xFF101411), c(0xFF1A221D), c(0xFFDFE4DD)),
        AppTheme("abyss", "Abisso", true, c(0xFF7FD3DF), c(0xFFB1CBCE), c(0xFFB4C4FF), c(0xFF0E1415), c(0xFF172022), c(0xFFDDE4E5)),
        AppTheme("ember", "Brace", true, c(0xFFFFB68F), c(0xFFE7BDAD), c(0xFFFFB0CC), c(0xFF19120E), c(0xFF261C17), c(0xFFEDE0DA)),
        AppTheme("amoled", "Nero puro", true, c(0xFFB4C4FF), c(0xFFC1C6DD), c(0xFFE1B8FF), c(0xFF000000), c(0xFF111214), c(0xFFE8E8EA)),
        AppTheme("graphite_dark", "Grafite scura", true, c(0xFFC0C8D0), c(0xFFB9C0C7), c(0xFFB4C4FF), c(0xFF151719), c(0xFF202326), c(0xFFE2E2E5), corners = 12),
        // Ex Premium, di tutti dal 02/12/2026 (id con "p_": in fondo, mai rinominati)
        AppTheme("p_gold", "Oro", false, c(0xFF8C6D1F), c(0xFF6E6352), c(0xFF4A6B8A), c(0xFFFBF8EF), c(0xFFFFFFFF), c(0xFF231E14), corners = 24),
        AppTheme("p_sakura", "Ciliegio", false, c(0xFFC2477A), c(0xFF7D5A66), c(0xFF5E7FBF), c(0xFFFFF5F8), c(0xFFFFFFFF), c(0xFF261A1F), corners = 28),
        AppTheme("p_aurora", "Aurora", true, c(0xFF7EE8C9), c(0xFFB3C9E8), c(0xFFC9A8FF), c(0xFF0B1220), c(0xFF16203A), c(0xFFE4EAF5), corners = 24),
        AppTheme("p_velvet", "Velluto", true, c(0xFFFFB3C1), c(0xFFD9BFC6), c(0xFFFFD08A), c(0xFF1A0F14), c(0xFF2A1A21), c(0xFFF2E3E8), corners = 18, font = ThemeFont.SERIF),
    )

    val builtInIds: Set<String> = builtIn.map { it.id }.toSet()

    fun builtIn(id: String) = builtIn.firstOrNull { it.id == id }

    /**
     * Nome libero per un tema importato: «Blu», poi «Blu (2)», «Blu (3)»… Prima si aggiungeva « (2)» una volta sola e
     * importando due volte lo stesso file si avevano due «Blu (2)» (collaudo giro 10, visto durante 17.14).
     */
    fun uniqueName(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val base = name.replace(NUMBER_SUFFIX, "")
        return generateSequence(2) { it + 1 }.map { "$base ($it)" }.first { it !in taken }
    }
    private val NUMBER_SUFFIX = Regex("""\s\(\d+\)$""")

    const val DEFAULT_LIGHT = "blue"
    const val DEFAULT_DARK = "night"
}

/** Tutti i temi (pronti, modificati e creati dall'utente) e quelli scelti per il chiaro e lo scuro. */
data class ThemesState(
    val all: List<AppTheme> = ThemeCatalog.builtIn,
    /** Id dei temi pronti che l'utente ha modificato (si possono ripristinare). */
    val edited: Set<String> = emptySet(),
    val lightId: String = ThemeCatalog.DEFAULT_LIGHT,
    val darkId: String = ThemeCatalog.DEFAULT_DARK,
) {
    val light: AppTheme get() = all.firstOrNull { it.id == lightId && !it.dark } ?: ThemeCatalog.builtIn(ThemeCatalog.DEFAULT_LIGHT)!!
    val dark: AppTheme get() = all.firstOrNull { it.id == darkId && it.dark } ?: ThemeCatalog.builtIn(ThemeCatalog.DEFAULT_DARK)!!
    fun isBuiltIn(id: String) = id in ThemeCatalog.builtInIds
}

/** File dei temi da esportare/importare. */
@Serializable
data class ThemeFile(val format: String = FORMAT, val version: Int = 1, val themes: List<AppTheme>) {
    companion object { const val FORMAT = "daybriefing-themes" }
}

